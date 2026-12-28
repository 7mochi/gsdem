package io.github.nanamochi.gsdem.export.linux.vaapi

import java.nio.file.Path
import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOContext
import org.bytedeco.ffmpeg.avformat.AVOutputFormat
import org.bytedeco.ffmpeg.avutil.AVBufferRef
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVHWFramesContext
import org.bytedeco.ffmpeg.avutil.AVRational
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_FLAG_GLOBAL_HEADER
import org.bytedeco.ffmpeg.global.avcodec.AV_PROFILE_H264_HIGH
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_find_encoder_by_name
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_from_context
import org.bytedeco.ffmpeg.global.avformat.AVFMT_NOFILE
import org.bytedeco.ffmpeg.global.avformat.AVIO_FLAG_WRITE
import org.bytedeco.ffmpeg.global.avformat.avformat_alloc_output_context2
import org.bytedeco.ffmpeg.global.avformat.avformat_free_context
import org.bytedeco.ffmpeg.global.avformat.avformat_new_stream
import org.bytedeco.ffmpeg.global.avformat.avformat_write_header
import org.bytedeco.ffmpeg.global.avformat.avio_close
import org.bytedeco.ffmpeg.global.avformat.avio_open
import org.bytedeco.ffmpeg.global.avutil.AVCOL_PRI_BT709
import org.bytedeco.ffmpeg.global.avutil.AVCOL_RANGE_MPEG
import org.bytedeco.ffmpeg.global.avutil.AVCOL_SPC_BT709
import org.bytedeco.ffmpeg.global.avutil.AVCOL_TRC_BT709
import org.bytedeco.ffmpeg.global.avutil.AV_HWDEVICE_TYPE_VAAPI
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_NV12
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_VAAPI
import org.bytedeco.ffmpeg.global.avutil.av_buffer_ref
import org.bytedeco.ffmpeg.global.avutil.av_buffer_unref
import org.bytedeco.ffmpeg.global.avutil.av_hwdevice_ctx_create
import org.bytedeco.ffmpeg.global.avutil.av_hwframe_ctx_alloc
import org.bytedeco.ffmpeg.global.avutil.av_hwframe_ctx_init
import org.bytedeco.ffmpeg.global.avutil.av_strerror
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.Pointer
import org.bytedeco.javacpp.PointerPointer
import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL10

internal object VaapiBackend {
    @Volatile
    var lastFailure: String? = null
        private set

    private val isLinux = System.getProperty("os.name").startsWith("Linux", ignoreCase = true)
    @Volatile private var available = false
    @Volatile private var eglReady: Boolean? = null
    @Volatile private var systemVaapiLoaded = false
    private val stateLock = Any()

    fun isAvailable(): Boolean {
        if (!isLinux) {
            lastFailure = "VAAPI is only available on Linux"
            return false
        }

        if (available) return true

        val result = runCatching { probeAvailable() }.getOrDefault(false)
        if (result) available = true

        return result
    }

    fun openEncoder(
        width: Int,
        height: Int,
        fps: Int,
        output: Path,
        quality: Int = 16,
    ): VaapiEncoder? {
        lastFailure = null
        if (!isLinux) {
            lastFailure = "VAAPI is only available on Linux"
            return null
        }

        loadSystemVaapi()
        try {
            currentEglDisplay()
        } catch (failure: IllegalStateException) {
            lastFailure = failure.message
            return null
        }

        var hwDevice: AVBufferRef? = null
        var hwFrames: AVBufferRef? = null
        var codecCtx: AVCodecContext? = null
        var formatCtx: AVFormatContext? = null

        return try {
            hwDevice = createHwDevice()
            hwFrames =
                av_hwframe_ctx_alloc(hwDevice)
                    ?: throw IllegalStateException("av_hwframe_ctx_alloc failed")

            val frames = AVHWFramesContext(hwFrames.data())
            frames.format(AV_PIX_FMT_VAAPI)
            frames.sw_format(AV_PIX_FMT_NV12)
            frames.width(width)
            frames.height(height)
            frames.initial_pool_size(30)
            checkStatus(av_hwframe_ctx_init(hwFrames), "av_hwframe_ctx_init")

            val codec =
                avcodec_find_encoder_by_name("h264_vaapi")
                    ?: throw IllegalStateException("h264_vaapi encoder not found")
            codecCtx =
                avcodec_alloc_context3(codec)
                    ?: throw IllegalStateException("avcodec_alloc_context3 failed")
            configureCodec(codecCtx, codec, hwFrames, width, height, fps, quality)

            val formatOut = PointerPointer<Pointer>(1L)
            checkStatus(
                avformat_alloc_output_context2(
                    formatOut,
                    null as AVOutputFormat?,
                    null as BytePointer?,
                    BytePointer(output.toString()),
                ),
                "avformat_alloc_output_context2",
            )

            formatCtx = AVFormatContext(formatOut.get(0))
            val format = formatCtx
            if ((format.oformat().flags() and AVFMT_NOFILE) == 0) {
                val ioOut = PointerPointer<Pointer>(1L)
                checkStatus(
                    avio_open(ioOut, BytePointer(output.toString()), AVIO_FLAG_WRITE),
                    "avio_open",
                )
                format.pb(AVIOContext(ioOut.get(0)))
            }

            val stream =
                avformat_new_stream(format, codec)
                    ?: throw IllegalStateException("avformat_new_stream failed")
            val timeBase = AVRational().num(1).den(fps)
            codecCtx.time_base(timeBase)
            stream.time_base(timeBase)
            checkStatus(
                avcodec_parameters_from_context(stream.codecpar(), codecCtx),
                "avcodec_parameters_from_context",
            )
            checkStatus(
                avformat_write_header(format, null as AVDictionary?),
                "avformat_write_header",
            )

            VaapiEncoder(
                width = width,
                height = height,
                hwDevice = hwDevice,
                hwFrames = hwFrames,
                codecCtx = codecCtx,
                formatCtx = format,
                videoStream = stream,
            )
        } catch (failure: Throwable) {
            lastFailure = failure.message ?: failure.toString()
            formatCtx?.let { format ->
                val pb = format.pb()
                if (pb != null && !pb.isNull) avio_close(pb)
                avformat_free_context(format)
            }
            codecCtx?.let { avcodec_free_context(it) }
            hwFrames?.let { av_buffer_unref(it) }
            hwDevice?.let { av_buffer_unref(it) }
            null
        }
    }

    fun checkStatus(
        status: Int,
        operation: String,
    ) {
        if (status < 0) throw IllegalStateException("$operation: ${errorText(status)}")
    }

    fun currentEglDisplay(): Long {
        val ready =
            eglReady
                ?: runCatching { EGL.getCapabilities() }
                    .isSuccess
                    .also {
                        eglReady = it
                    }
        if (!ready) {
            throw IllegalStateException("EGL library is unavailable")
        }

        val display = EGL10.eglGetCurrentDisplay()
        if (display == 0L) throw IllegalStateException("no current EGL display")

        return display
    }

    private fun probeAvailable(): Boolean {
        loadSystemVaapi()
        if (avcodec_find_encoder_by_name("h264_vaapi") == null) {
            lastFailure = "h264_vaapi encoder not found"
            return false
        }

        val device = createHwDevice() ?: return false

        av_buffer_unref(device)

        return true
    }

    private fun configureCodec(
        context: AVCodecContext,
        codec: AVCodec,
        frames: AVBufferRef,
        width: Int,
        height: Int,
        fps: Int,
        quality: Int,
    ) {
        context.hw_frames_ctx(av_buffer_ref(frames))
        context.pix_fmt(AV_PIX_FMT_VAAPI)
        context.width(width)
        context.height(height)
        val timeBase = AVRational().num(1).den(fps)
        context.time_base(timeBase)
        context.framerate(AVRational().num(fps).den(1))
        context.gop_size(4 * fps)
        context.max_b_frames(0)
        context.global_quality(quality)
        context.compression_level(0)
        context.profile(AV_PROFILE_H264_HIGH)
        context.color_range(AVCOL_RANGE_MPEG)
        context.colorspace(AVCOL_SPC_BT709)
        context.color_primaries(AVCOL_PRI_BT709)
        context.color_trc(AVCOL_TRC_BT709)
        context.flags(context.flags() or AV_CODEC_FLAG_GLOBAL_HEADER)

        checkStatus(avcodec_open2(context, codec, null as AVDictionary?), "avcodec_open2")
    }

    private fun createHwDevice(): AVBufferRef? {
        for (index in 128..137) {
            val devicePath = "/dev/dri/renderD$index"
            val out = PointerPointer<Pointer>(1L)
            val status =
                av_hwdevice_ctx_create(
                    out,
                    AV_HWDEVICE_TYPE_VAAPI,
                    BytePointer(devicePath),
                    null,
                    0,
                )
            if (status < 0) {
                lastFailure = "$devicePath: ${errorText(status)}"
                continue
            }
            val pointer = out.get(0)
            if (pointer != null && !pointer.isNull) return AVBufferRef(pointer)
        }
        return null
    }

    private fun errorText(status: Int): String {
        val buffer = BytePointer(256)
        av_strerror(status, buffer, 256)
        val text = buffer.string

        return if (text.isNullOrBlank()) "error $status" else text
    }

    private fun loadSystemVaapi() {
        if (systemVaapiLoaded) return
        synchronized(stateLock) {
            if (systemVaapiLoaded) return
            for (library in listOf("drm", "va", "va-drm")) {
                try {
                    System.loadLibrary(library)
                } catch (_: UnsatisfiedLinkError) {}
            }
            systemVaapiLoaded = true
        }
    }
}
