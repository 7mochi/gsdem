package io.github.nanamochi.gsdem.export.ffmpeg

import io.github.nanamochi.gsdem.export.ExportTarget
import io.github.nanamochi.gsdem.export.Nv12Converter
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicReference
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL21
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL32

private val DONE = Any()

internal class FfmpegPipeExportTarget(
    private val width: Int,
    private val height: Int,
    private val encoder: FfmpegPipeEncoder,
    buffers: Int = 10,
) : ExportTarget {
    override val framebuffer: Int
        get() = converter.framebuffer

    private val converter = Nv12Converter(width, height)
    private val yTexture = createColorTexture(width, height, GL30.GL_R8, GL30.GL_RED)
    private val uvTexture = createColorTexture(width / 2, height / 2, GL30.GL_RG8, GL30.GL_RG)
    private val frameBytes: Int = width * height * 3 / 2

    private val slots = ArrayList<Slot>(buffers)
    private val free = ArrayDeque<Slot>(buffers)
    private val inFlight = ArrayDeque<Slot>(buffers)
    private val released = ConcurrentLinkedQueue<Slot>()
    private val pending = LinkedBlockingQueue<Any>()
    private val encoderFailure = AtomicReference<Throwable?>(null)
    private val encoderThread: Thread

    private var finished = false
    private var closed = false

    init {
        require(width > 0 && height > 0) { "invalid YUV target size ${width}x$height" }
        require(width % 2 == 0 && height % 2 == 0) { "NV12 target size must be even" }

        repeat(buffers) {
            val pbo = GL15.glGenBuffers()

            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo)
            GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, frameBytes.toLong(), GL15.GL_STREAM_READ)
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)

            val slot = Slot(pbo)
            slots.add(slot)
            free.add(slot)
        }

        encoderThread =
            Thread(::writerLoop, "ffmpeg encoder").apply {
                isDaemon = true
                start()
            }
    }

    override fun submitFrame() {
        check(!closed) { "FFmpeg pipe export target is closed" }

        checkEncoder()
        drainReleased()
        drainSignaled()

        while (free.isEmpty()) {
            drainReleased()
            if (free.isNotEmpty()) break

            if (inFlight.isNotEmpty()) {
                val slot = inFlight.removeFirst()
                waitFence(slot)
                map(slot)
            } else {
                Thread.sleep(1)
                drainReleased()
            }
        }

        val slot = free.removeFirst()
        converter.convert(yTexture, uvTexture)
        readInto(slot)
        inFlight.addLast(slot)
        checkEncoder()
    }

    override fun finish() {
        check(!closed) { "FFmpeg pipe export target is closed" }

        while (inFlight.isNotEmpty()) {
            val slot = inFlight.removeFirst()
            waitFence(slot)
            map(slot)
        }

        pending.put(DONE)
        encoderThread.join()
        checkEncoder()

        val exit = encoder.waitFor()
        if (exit != 0) {
            throw IllegalStateException("FFmpeg encoder failed: exit $exit")
        }

        encoder.close()
        finished = true
    }

    override fun close() {
        if (closed) return
        closed = true

        if (!finished) {
            pending.offer(DONE)
            encoder.abort()
            encoderThread.interrupt()
            try {
                encoderThread.join(1_000)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        drainReleased()
        for (slot in slots) {
            if (slot.mapped != null) unmap(slot)
            if (slot.fence != 0L) {
                GL32.glDeleteSync(slot.fence)
                slot.fence = 0L
            }
            GL15.glDeleteBuffers(slot.pbo)
        }
        GL11.glDeleteTextures(yTexture)
        GL11.glDeleteTextures(uvTexture)
        converter.close()
    }

    private fun writerLoop() {
        var failure: Throwable? = null

        try {
            while (true) {
                val item = pending.take()
                if (item === DONE) break
                val slot = item as Slot
                try {
                    if (failure == null) {
                        val view =
                            slot.view ?: throw IllegalStateException("mapped frame is missing")
                        encoder.write(view)
                    }
                } catch (writeError: Throwable) {
                    failure = writeError
                    encoderFailure.set(writeError)
                } finally {
                    release(slot)
                }
            }
        } catch (_: InterruptedException) {} finally {
            encoder.closeInput()
        }
    }

    private fun checkEncoder() {
        encoderFailure.get()?.let {
            throw IllegalStateException("writing video failed: ${it.message ?: it}")
        }
    }

    private fun release(slot: Slot) {
        released.add(slot)
    }

    private fun drainReleased() {
        while (true) {
            val slot = released.poll() ?: return

            unmap(slot)
            free.add(slot)
        }
    }

    private fun drainSignaled() {
        while (inFlight.isNotEmpty()) {
            val slot = inFlight.peekFirst()
            if (!fenceSignaled(slot, wait = false)) return

            inFlight.removeFirst()
            map(slot)
        }
    }

    private fun fenceSignaled(
        slot: Slot,
        wait: Boolean,
    ): Boolean {
        if (!wait) {
            val result = GL32.glClientWaitSync(slot.fence, 0, 0L)
            return result == GL32.GL_ALREADY_SIGNALED || result == GL32.GL_CONDITION_SATISFIED
        }

        while (true) {
            val result =
                GL32.glClientWaitSync(slot.fence, GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 10_000_000L)
            when (result) {
                GL32.GL_ALREADY_SIGNALED,
                GL32.GL_CONDITION_SATISFIED -> return true
                GL32.GL_WAIT_FAILED ->
                    throw IllegalStateException("OpenGL fence wait failed while exporting video")
                else -> {}
            }
        }
    }

    private fun waitFence(slot: Slot) {
        fenceSignaled(slot, wait = true)
        GL32.glDeleteSync(slot.fence)
        slot.fence = 0L
    }

    private fun map(slot: Slot) {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.pbo)
        val mapped =
            GL30.glMapBufferRange(
                GL21.GL_PIXEL_PACK_BUFFER,
                0,
                frameBytes.toLong(),
                GL30.GL_MAP_READ_BIT,
            ) ?: throw IllegalStateException("OpenGL could not map a video frame buffer")
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)

        val view = mapped.duplicate()
        view.position(0)
        view.limit(frameBytes)

        slot.mapped = mapped
        slot.view = view
        pending.put(slot)
    }

    private fun unmap(slot: Slot) {
        if (slot.mapped == null) return

        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.pbo)
        GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER)
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)

        slot.mapped = null
        slot.view = null
    }

    private fun readInto(slot: Slot) {
        val previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING)
        val previousPack = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT)

        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.pbo)
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, converter.fullFbo)
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0)
            GL11.glReadPixels(0, 0, width, height, GL30.GL_RED, GL11.GL_UNSIGNED_BYTE, 0L)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, converter.uvFbo)
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0)
            GL11.glReadPixels(
                0,
                0,
                width / 2,
                height / 2,
                GL30.GL_RG,
                GL11.GL_UNSIGNED_BYTE,
                (width * height).toLong(),
            )
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, previousPack)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo)
        }
        slot.fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        GL11.glFlush()
    }

    private fun createColorTexture(
        width: Int,
        height: Int,
        internalFormat: Int,
        format: Int,
    ): Int {
        val texture = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexImage2D(
            GL11.GL_TEXTURE_2D,
            0,
            internalFormat,
            width,
            height,
            0,
            format,
            GL11.GL_UNSIGNED_BYTE,
            null as ByteBuffer?,
        )
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)

        return texture
    }

    private class Slot(val pbo: Int) {
        var fence: Long = 0L
        var mapped: ByteBuffer? = null
        var view: ByteBuffer? = null
    }
}
