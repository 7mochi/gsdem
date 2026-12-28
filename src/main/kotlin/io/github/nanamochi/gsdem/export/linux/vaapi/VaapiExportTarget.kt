package io.github.nanamochi.gsdem.export.linux.vaapi

import io.github.nanamochi.gsdem.export.ExportTarget
import io.github.nanamochi.gsdem.export.Nv12Converter
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL32

internal class VaapiExportTarget(
    width: Int,
    height: Int,
    private val encoder: VaapiEncoder,
) : ExportTarget {
    override val framebuffer: Int
        get() = converter.framebuffer

    private val converter = Nv12Converter(width, height)
    private val slots = Array(2) { Slot(createTargetTexture(), createTargetTexture()) }
    private var pendingSlot: Slot? = null
    private var closed = false

    override fun submitFrame() {
        check(!closed) { "VAAPI export target is closed" }

        val previous = pendingSlot
        val slot =
            slots.firstOrNull { it !== previous && it.frameId < 0 }
                ?: throw IllegalStateException("no free VAAPI target slot")
        val frame = encoder.acquireFrame()
        encoder.bindImage(slot.yTexture, frame.yImage)
        encoder.bindImage(slot.uvTexture, frame.uvImage)
        slot.frameId = frame.id
        converter.convert(slot.yTexture, slot.uvTexture)
        slot.fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        GL11.glFlush()
        pendingSlot = slot

        if (previous == null) return

        waitFence(previous)
        encoder.encodeFrame(previous.frameId)
        previous.frameId = -1
    }

    override fun finish() {
        check(!closed) { "VAAPI export target is closed" }

        val pending = pendingSlot
        if (pending != null) {
            waitFence(pending)
            encoder.encodeFrame(pending.frameId)
            pending.frameId = -1
            pendingSlot = null
        }
        encoder.flush()
    }

    override fun close() {
        if (closed) return
        closed = true

        pendingSlot = null
        for (slot in slots) {
            if (slot.fence != 0L) {
                GL32.glDeleteSync(slot.fence)
                slot.fence = 0L
            }
        }
        encoder.close()
        converter.close()
        for (slot in slots) {
            GL11.glDeleteTextures(slot.yTexture)
            GL11.glDeleteTextures(slot.uvTexture)
        }
    }

    private fun waitFence(slot: Slot) {
        if (slot.fence == 0L) return
        while (true) {
            val result =
                GL32.glClientWaitSync(slot.fence, GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 10_000_000L)
            when (result) {
                GL32.GL_ALREADY_SIGNALED,
                GL32.GL_CONDITION_SATISFIED -> break
                GL32.GL_WAIT_FAILED ->
                    throw IllegalStateException("OpenGL fence wait failed while exporting video")
                else -> {}
            }
        }
        GL32.glDeleteSync(slot.fence)
        slot.fence = 0L
    }

    private fun createTargetTexture(): Int {
        val texture = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)

        return texture
    }

    private class Slot(val yTexture: Int, val uvTexture: Int) {
        var frameId: Int = -1
        var fence: Long = 0L
    }
}
