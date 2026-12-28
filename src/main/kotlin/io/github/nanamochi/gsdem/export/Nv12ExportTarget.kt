package io.github.nanamochi.gsdem.export

import com.badlogic.gdx.Gdx
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentLinkedQueue
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL21
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL32

/** Render target that converts frames to NV12 and reads them back through PBOs. */
internal class Nv12ExportTarget(
    val width: Int,
    val height: Int,
    buffers: Int = 10,
) : AutoCloseable {
    class MappedFrame(val view: ByteBuffer, val slot: Slot)

    class Slot(val pbo: Int) {
        var fence: Long = 0L
        var mapped: ByteBuffer? = null
    }

    val frameBytes: Int = width * height * 3 / 2
    val framebuffer: Int

    private val slots = ArrayList<Slot>(buffers)
    private val free = ArrayDeque<Slot>(buffers)
    private val inFlight = ArrayDeque<Slot>(buffers)
    private val released = ConcurrentLinkedQueue<Slot>()

    private val screenTexture: Int
    private val depthBuffer: Int
    private val fullFbo: Int
    private val yTexture: Int
    private val uTexture: Int
    private val vTexture: Int
    private val uvFbo: Int
    private val uvTexture: Int
    private val convertProgram: Int
    private val downsampleProgram: Int
    private val vao: Int
    private val vbo: Int
    private var closed = false

    init {
        require(width > 0 && height > 0) { "invalid YUV target size ${width}x$height" }
        require(width % 2 == 0 && height % 2 == 0) { "NV12 target size must be even" }

        screenTexture = createTexture(width, height, GL30.GL_RGBA8, GL11.GL_RGBA, GL11.GL_LINEAR)
        depthBuffer = createDepthRenderbuffer(width, height)
        framebuffer = createFramebuffer(listOf(screenTexture), depthBuffer)

        yTexture = createTexture(width, height, GL30.GL_R8, GL30.GL_RED, GL11.GL_NEAREST)
        uTexture = createTexture(width, height, GL30.GL_R8, GL30.GL_RED, GL11.GL_LINEAR)
        vTexture = createTexture(width, height, GL30.GL_R8, GL30.GL_RED, GL11.GL_LINEAR)
        fullFbo = createFramebuffer(listOf(yTexture, uTexture, vTexture))

        uvTexture = createTexture(width / 2, height / 2, GL30.GL_RG8, GL30.GL_RG, GL11.GL_LINEAR)
        uvFbo = createFramebuffer(listOf(uvTexture))

        convertProgram = linkProgram("shaders/yuv.frag")
        downsampleProgram = linkProgram("shaders/yuv-downsample.frag")
        GL20.glUseProgram(convertProgram)
        GL20.glUniform1i(GL20.glGetUniformLocation(convertProgram, "tex"), 0)
        GL20.glUseProgram(downsampleProgram)
        GL20.glUniform1i(GL20.glGetUniformLocation(downsampleProgram, "texU"), 1)
        GL20.glUniform1i(GL20.glGetUniformLocation(downsampleProgram, "texV"), 2)
        GL20.glUseProgram(0)

        vao = GL30.glGenVertexArrays()
        vbo = GL15.glGenBuffers()
        GL30.glBindVertexArray(vao)
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo)
        val vertices =
            floatArrayOf(
                -1f,
                -1f,
                0f,
                0f,
                0f,
                1f,
                -1f,
                0f,
                1f,
                0f,
                -1f,
                1f,
                0f,
                0f,
                1f,
                1f,
                -1f,
                0f,
                1f,
                0f,
                1f,
                1f,
                0f,
                1f,
                1f,
                -1f,
                1f,
                0f,
                0f,
                1f,
            )
        val data = BufferUtils.createFloatBuffer(vertices.size)
        data.put(vertices).flip()
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, data, GL15.GL_STATIC_DRAW)
        GL20.glEnableVertexAttribArray(0)
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 20, 0L)
        GL20.glEnableVertexAttribArray(1)
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, 20, 12L)
        GL30.glBindVertexArray(0)
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0)

        repeat(buffers) {
            val pbo = GL15.glGenBuffers()
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo)
            GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, frameBytes.toLong(), GL15.GL_STREAM_READ)
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
            val slot = Slot(pbo)
            slots.add(slot)
            free.add(slot)
        }
    }

    /** Convert the finished color target to NV12 and start an asynchronous readback. */
    fun encode(sink: (MappedFrame) -> Unit) {
        check(!closed) { "YUV target is closed" }
        drainReleased()
        drainSignaled(sink)
        while (free.isEmpty()) {
            drainReleased()
            if (free.isNotEmpty()) break
            if (inFlight.isNotEmpty()) {
                val slot = inFlight.removeFirst()
                waitFence(slot)
                map(slot, sink)
            } else {
                Thread.sleep(1)
                drainReleased()
            }
        }
        val slot = free.removeFirst()
        renderYuv()
        readInto(slot)
        inFlight.addLast(slot)
    }

    /** Wait for and map every remaining in-flight frame, handing it to [sink]. */
    fun finish(sink: (MappedFrame) -> Unit) {
        check(!closed) { "YUV target is closed" }
        while (inFlight.isNotEmpty()) {
            val slot = inFlight.removeFirst()
            waitFence(slot)
            map(slot, sink)
        }
    }

    /** Called by the writer thread after it has written a mapped frame's bytes. */
    fun release(slot: Slot) {
        released.add(slot)
    }

    private fun drainReleased() {
        while (true) {
            val slot = released.poll() ?: return
            unmap(slot)
            free.add(slot)
        }
    }

    private fun drainSignaled(sink: (MappedFrame) -> Unit) {
        while (inFlight.isNotEmpty()) {
            val slot = inFlight.peekFirst()
            if (!fenceSignaled(slot, wait = false)) return
            inFlight.removeFirst()
            map(slot, sink)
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

    private fun map(
        slot: Slot,
        sink: (MappedFrame) -> Unit,
    ) {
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
        sink(MappedFrame(view, slot))
    }

    private fun unmap(slot: Slot) {
        if (slot.mapped == null) return
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.pbo)
        GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER)
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
        slot.mapped = null
    }

    private fun renderYuv() {
        val previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING)
        val previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        val previousVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)
        val previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        val previousDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val previousCull = GL11.glIsEnabled(GL11.GL_CULL_FACE)
        val previousBlend = GL11.glIsEnabled(GL11.GL_BLEND)
        val previousScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)
        val previousViewport = IntArray(4)
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, previousViewport)
        try {
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDisable(GL11.GL_CULL_FACE)
            GL11.glDisable(GL11.GL_BLEND)
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GL30.glBindVertexArray(vao)

            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fullFbo)
            drawBuffers(
                intArrayOf(
                    GL30.GL_COLOR_ATTACHMENT0,
                    GL30.GL_COLOR_ATTACHMENT1,
                    GL30.GL_COLOR_ATTACHMENT2,
                )
            )
            GL11.glViewport(0, 0, width, height)
            GL20.glUseProgram(convertProgram)
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, screenTexture)
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6)

            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, uvFbo)
            drawBuffers(intArrayOf(GL30.GL_COLOR_ATTACHMENT0))
            GL11.glViewport(0, 0, width / 2, height / 2)
            GL20.glUseProgram(downsampleProgram)
            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, uTexture)
            GL13.glActiveTexture(GL13.GL_TEXTURE2)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, vTexture)
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6)
        } finally {
            GL20.glUseProgram(previousProgram)
            GL30.glBindVertexArray(previousVao)
            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
            GL13.glActiveTexture(GL13.GL_TEXTURE2)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
            GL13.glActiveTexture(previousActive)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo)
            GL11.glViewport(
                previousViewport[0],
                previousViewport[1],
                previousViewport[2],
                previousViewport[3],
            )
            if (previousDepth) GL11.glEnable(GL11.GL_DEPTH_TEST)
            else GL11.glDisable(GL11.GL_DEPTH_TEST)
            if (previousCull) GL11.glEnable(GL11.GL_CULL_FACE)
            else GL11.glDisable(GL11.GL_CULL_FACE)
            if (previousBlend) GL11.glEnable(GL11.GL_BLEND) else GL11.glDisable(GL11.GL_BLEND)
            if (previousScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST)
            else GL11.glDisable(GL11.GL_SCISSOR_TEST)
        }
    }

    private fun readInto(slot: Slot) {
        val previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING)
        val previousPack = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT)
        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.pbo)
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fullFbo)
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0)
            GL11.glReadPixels(0, 0, width, height, GL30.GL_RED, GL11.GL_UNSIGNED_BYTE, 0L)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, uvFbo)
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

    override fun close() {
        if (closed) return
        closed = true
        try {
            drainReleased()
            for (slot in slots) {
                if (slot.mapped != null) unmap(slot)
                if (slot.fence != 0L) {
                    GL32.glDeleteSync(slot.fence)
                    slot.fence = 0L
                }
                GL15.glDeleteBuffers(slot.pbo)
            }
            GL30.glDeleteVertexArrays(vao)
            GL15.glDeleteBuffers(vbo)
            GL20.glDeleteProgram(convertProgram)
            GL20.glDeleteProgram(downsampleProgram)
            GL30.glDeleteFramebuffers(fullFbo)
            GL30.glDeleteFramebuffers(uvFbo)
            GL30.glDeleteFramebuffers(framebuffer)
            GL30.glDeleteRenderbuffers(depthBuffer)
            for (texture in listOf(screenTexture, yTexture, uTexture, vTexture, uvTexture)) {
                GL11.glDeleteTextures(texture)
            }
        } catch (_: Throwable) {}
    }

    private fun createTexture(
        width: Int,
        height: Int,
        internalFormat: Int,
        format: Int,
        filter: Int,
    ): Int {
        val texture = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter)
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

    private fun createDepthRenderbuffer(
        width: Int,
        height: Int,
    ): Int {
        val renderbuffer = GL30.glGenRenderbuffers()
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer)
        GL30.glRenderbufferStorage(
            GL30.GL_RENDERBUFFER,
            GL30.GL_DEPTH_COMPONENT24,
            width,
            height,
        )
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0)
        return renderbuffer
    }

    private fun createFramebuffer(
        attachments: List<Int>,
        depth: Int? = null,
    ): Int {
        val fbo = GL30.glGenFramebuffers()
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo)
        attachments.forEachIndexed { index, texture ->
            GL30.glFramebufferTexture2D(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_COLOR_ATTACHMENT0 + index,
                GL11.GL_TEXTURE_2D,
                texture,
                0,
            )
        }
        if (depth != null) {
            GL30.glFramebufferRenderbuffer(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_RENDERBUFFER,
                depth,
            )
        }
        drawBuffers(IntArray(attachments.size) { index -> GL30.GL_COLOR_ATTACHMENT0 + index })
        val status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER)
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0)
        check(status == GL30.GL_FRAMEBUFFER_COMPLETE) {
            "export framebuffer is incomplete: 0x${Integer.toHexString(status)}"
        }
        return fbo
    }

    private fun drawBuffers(attachments: IntArray) {
        val buffer = BufferUtils.createIntBuffer(attachments.size)
        for (attachment in attachments) buffer.put(attachment)
        buffer.flip()
        GL20.glDrawBuffers(buffer)
    }

    private fun linkProgram(fragmentPath: String): Int {
        val vertex =
            compileShader(
                GL20.GL_VERTEX_SHADER,
                Gdx.files.internal("shaders/yuv.vert").readString(),
            )
        val fragment =
            compileShader(
                GL20.GL_FRAGMENT_SHADER,
                Gdx.files.internal(fragmentPath).readString(),
            )
        val program = GL20.glCreateProgram()
        try {
            GL20.glAttachShader(program, vertex)
            GL20.glAttachShader(program, fragment)
            GL20.glLinkProgram(program)
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
                throw IllegalStateException(
                    "export shader link failed: ${GL20.glGetProgramInfoLog(program)}"
                )
            }
        } finally {
            GL20.glDeleteShader(vertex)
            GL20.glDeleteShader(fragment)
        }
        return program
    }

    private fun compileShader(
        type: Int,
        source: String,
    ): Int {
        val shader = GL20.glCreateShader(type)
        GL20.glShaderSource(shader, source)
        GL20.glCompileShader(shader)
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            val log = GL20.glGetShaderInfoLog(shader)
            GL20.glDeleteShader(shader)
            throw IllegalStateException("export shader compile failed: $log")
        }
        return shader
    }
}
