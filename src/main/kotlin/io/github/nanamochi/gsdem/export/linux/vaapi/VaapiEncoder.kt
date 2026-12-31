package io.github.nanamochi.gsdem.export.linux.vaapi

import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOContext
import org.bytedeco.ffmpeg.avformat.AVStream
import org.bytedeco.ffmpeg.avutil.AVBufferRef
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_rescale_ts
import org.bytedeco.ffmpeg.global.avcodec.av_packet_unref
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_packet
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_frame
import org.bytedeco.ffmpeg.global.avformat.av_interleaved_write_frame
import org.bytedeco.ffmpeg.global.avformat.av_write_trailer
import org.bytedeco.ffmpeg.global.avformat.avformat_free_context
import org.bytedeco.ffmpeg.global.avformat.avio_close
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AV_HWFRAME_MAP_WRITE
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_DRM_PRIME
import org.bytedeco.ffmpeg.global.avutil.av_buffer_unref
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.ffmpeg.global.avutil.av_hwframe_get_buffer
import org.bytedeco.ffmpeg.global.avutil.av_hwframe_map
import org.bytedeco.javacpp.BytePointer
import org.lwjgl.BufferUtils
import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL10
import org.lwjgl.egl.EGL15
import org.lwjgl.egl.EXTImageDMABufImport
import org.lwjgl.egl.EXTImageDMABufImportModifiers
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11
import org.lwjgl.system.JNI

private const val AV_ERROR_EAGAIN = -11

internal class VaapiEncoder(
    private val width: Int,
    private val height: Int,
    private var hwDevice: AVBufferRef?,
    private var hwFrames: AVBufferRef?,
    private var codecCtx: AVCodecContext?,
    private var formatCtx: AVFormatContext?,
    private var videoStream: AVStream?,
) : AutoCloseable {
    private val pending = HashMap<Int, PendingFrame>()
    private val packet: AVPacket =
        av_packet_alloc().also { check(it != null && !it.isNull) { "av_packet_alloc failed" } }
    private var nextFrameId = 1
    private var frameCount = 0
    private var flushed = false
    private var closed = false

    fun acquireFrame(): Frame {
        check(!closed) { "VAAPI encoder is closed" }

        val display = VaapiBackend.currentEglDisplay()
        val source = av_frame_alloc()
        val mapped = av_frame_alloc()

        try {
            val frames = hwFrames ?: throw IllegalStateException("VAAPI frames context is missing")

            val status = av_hwframe_get_buffer(frames, source, 0)
            VaapiBackend.checkStatus(status, "av_hwframe_get_buffer")

            mapped.format(AV_PIX_FMT_DRM_PRIME)
            val mapStatus = av_hwframe_map(mapped, source, AV_HWFRAME_MAP_WRITE)
            VaapiBackend.checkStatus(mapStatus, "av_hwframe_map")

            val descriptor = mapped.data(0)
            check(descriptor != null && !descriptor.isNull) {
                "DRM_PRIME frame has no descriptor"
            }

            val images = createEglImages(display, descriptor)
            val id = nextFrameId++
            pending[id] = PendingFrame(source, mapped, images)

            return Frame(id, images.yImage, images.uvImage)
        } catch (failure: Throwable) {
            av_frame_free(mapped)
            av_frame_free(source)

            throw failure
        }
    }

    fun bindImage(
        texture: Int,
        image: Long,
    ) {
        check(!closed) { "VAAPI encoder is closed" }

        val functionAddress =
            GL.getFunctionProvider()?.getFunctionAddress("glEGLImageTargetTexture2DOES") ?: 0L

        check(functionAddress != 0L) { "glEGLImageTargetTexture2DOES is unavailable" }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
        JNI.callPV(GL11.GL_TEXTURE_2D, image, functionAddress)

        val error = GL11.glGetError()
        if (error != GL11.GL_NO_ERROR) {
            throw IllegalStateException(
                "glEGLImageTargetTexture2DOES failed: 0x${Integer.toHexString(error)}",
            )
        }
    }

    fun encodeFrame(frameId: Int) {
        check(!closed) { "VAAPI encoder is closed" }

        val frame =
            pending.remove(frameId)
                ?: throw IllegalStateException("no pending VAAPI frame $frameId")

        val context = codecCtx ?: throw IllegalStateException("VAAPI codec context is missing")

        val source = frame.source
        try {
            source.pts(frameCount.toLong())
            frameCount++

            var status = avcodec_send_frame(context, source)
            while (status == AV_ERROR_EAGAIN) {
                writePackets()
                status = avcodec_send_frame(context, source)
            }

            VaapiBackend.checkStatus(status, "avcodec_send_frame")
        } finally {
            destroyEglImages(frame.images)
            av_frame_free(frame.mapped)
            av_frame_free(source)
        }

        writePackets()
    }

    fun flush() {
        check(!closed) { "VAAPI encoder is closed" }
        check(pending.isEmpty()) { "pending VAAPI frames remain before flush" }

        if (flushed) return
        flushed = true

        val context = codecCtx ?: throw IllegalStateException("VAAPI codec context is missing")
        val format = formatCtx ?: throw IllegalStateException("VAAPI output context is missing")
        val status = avcodec_send_frame(context, null)
        if (status < 0 && status != AVERROR_EOF) {
            VaapiBackend.checkStatus(status, "avcodec_send_frame(flush)")
        }

        writePackets()

        VaapiBackend.checkStatus(av_write_trailer(format), "av_write_trailer")

        val pb = format.pb()
        if (pb != null && !pb.isNull) {
            VaapiBackend.checkStatus(avio_close(pb), "avio_close")
            format.pb(null as AVIOContext?)
        }

        avformat_free_context(format)
        formatCtx = null
        videoStream = null
    }

    override fun close() {
        if (closed) return
        closed = true

        for (frame in pending.values) {
            destroyEglImages(frame.images)
            av_frame_free(frame.mapped)
            av_frame_free(frame.source)
        }
        pending.clear()

        if (!flushed) {
            formatCtx?.let { format ->
                val pb = format.pb()
                if (pb != null && !pb.isNull) avio_close(pb)
                avformat_free_context(format)
            }
            formatCtx = null
            videoStream = null
        }

        av_packet_free(packet)
        codecCtx?.let { avcodec_free_context(it) }
        codecCtx = null

        hwFrames?.let { av_buffer_unref(it) }
        hwFrames = null

        hwDevice?.let { av_buffer_unref(it) }
        hwDevice = null
    }

    private fun writePackets() {
        val context = codecCtx ?: throw IllegalStateException("VAAPI codec context is missing")
        val format = formatCtx ?: throw IllegalStateException("VAAPI output context is missing")
        val avPacket = packet

        while (true) {
            val status = avcodec_receive_packet(context, avPacket)
            if (status == AV_ERROR_EAGAIN || status == AVERROR_EOF) return

            VaapiBackend.checkStatus(status, "avcodec_receive_packet")

            avPacket.stream_index(0)
            if (avPacket.duration() <= 0) avPacket.duration(1)

            val streamTimeBase = videoStream?.time_base()
            if (streamTimeBase != null) {
                av_packet_rescale_ts(avPacket, context.time_base(), streamTimeBase)
            }

            VaapiBackend.checkStatus(
                av_interleaved_write_frame(format, avPacket),
                "av_interleaved_write_frame",
            )

            av_packet_unref(avPacket)
        }
    }

    private fun createEglImages(
        display: Long,
        descriptor: BytePointer,
    ): EglImages {
        val nbObjects = descriptor.getInt(0)
        val nbLayers = descriptor.getInt(104L)

        check(nbObjects > 0 && nbLayers == 2) {
            "expected 2 NV12 VAAPI layers, got objects=$nbObjects layers=$nbLayers"
        }

        val yImage = createEglImage(display, descriptor, 0, width, height)
        val uvImage =
            try {
                createEglImage(display, descriptor, 1, width / 2, height / 2)
            } catch (failure: Throwable) {
                EGL15.eglDestroyImage(display, yImage)
                throw failure
            }

        return EglImages(display, yImage, uvImage)
    }

    private fun createEglImage(
        display: Long,
        descriptor: BytePointer,
        layerIndex: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): Long {
        val layerBase = 112L + layerIndex * 104L
        val format = descriptor.getInt(layerBase)
        val nbPlanes = descriptor.getInt(layerBase + 4)

        check(nbPlanes == 1) { "expected 1 plane per VAAPI layer, got $nbPlanes" }

        val planeBase = layerBase + 8
        val objectIndex = descriptor.getInt(planeBase)
        val offset = descriptor.getLong(planeBase + 8)
        val pitch = descriptor.getLong(planeBase + 16)
        val objectBase = 8L + objectIndex * 24L
        val fd = descriptor.getInt(objectBase)
        val modifier = descriptor.getLong(objectBase + 16)

        val attributes = BufferUtils.createPointerBuffer(32)
        attributes.put(EGL10.EGL_WIDTH.toLong()).put(imageWidth.toLong())
        attributes.put(EGL10.EGL_HEIGHT.toLong()).put(imageHeight.toLong())
        attributes.put(EXTImageDMABufImport.EGL_LINUX_DRM_FOURCC_EXT.toLong())
        attributes.put(format.toLong() and 0xFFFFFFFFL)
        attributes.put(EXTImageDMABufImport.EGL_DMA_BUF_PLANE0_FD_EXT.toLong()).put(fd.toLong())
        attributes.put(EXTImageDMABufImport.EGL_DMA_BUF_PLANE0_OFFSET_EXT.toLong()).put(offset)
        attributes.put(EXTImageDMABufImport.EGL_DMA_BUF_PLANE0_PITCH_EXT.toLong()).put(pitch)
        if (modifier != 0x00ffffffffffffffL) {
            attributes.put(
                EXTImageDMABufImportModifiers.EGL_DMA_BUF_PLANE0_MODIFIER_LO_EXT.toLong(),
            )
            attributes.put(modifier and 0xFFFFFFFFL)
            attributes.put(
                EXTImageDMABufImportModifiers.EGL_DMA_BUF_PLANE0_MODIFIER_HI_EXT.toLong(),
            )
            attributes.put(modifier ushr 32)
        }
        attributes.put(EGL10.EGL_NONE.toLong())
        attributes.flip()

        val createImage = EGL.getCapabilities().eglCreateImage
        check(createImage != 0L) { "eglCreateImage is unavailable" }

        val image =
            JNI.callPPPPP(
                display,
                0L,
                EXTImageDMABufImport.EGL_LINUX_DMA_BUF_EXT,
                0L,
                attributes.address(),
                createImage,
            )
        if (image == 0L) {
            throw IllegalStateException(
                "eglCreateImage failed: 0x${Integer.toHexString(EGL10.eglGetError())}",
            )
        }

        return image
    }

    private fun destroyEglImages(images: EglImages) {
        if (images.display != 0L) {
            if (images.yImage != 0L) EGL15.eglDestroyImage(images.display, images.yImage)
            if (images.uvImage != 0L) EGL15.eglDestroyImage(images.display, images.uvImage)
        }
    }

    class Frame(
        val id: Int,
        val yImage: Long,
        val uvImage: Long,
    )

    private class EglImages(
        val display: Long,
        val yImage: Long,
        val uvImage: Long,
    )

    private class PendingFrame(
        val source: AVFrame,
        val mapped: AVFrame,
        val images: EglImages,
    )
}
