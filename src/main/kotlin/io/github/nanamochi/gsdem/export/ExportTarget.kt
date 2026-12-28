package io.github.nanamochi.gsdem.export

internal interface ExportTarget : AutoCloseable {
    val framebuffer: Int

    fun submitFrame()

    fun finish()
}
