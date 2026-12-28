package io.github.nanamochi.gsdem.export.ffmpeg

import io.github.nanamochi.gsdem.NoFFmpegException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.WritableByteChannel
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.math.floor

private const val EXIT_TIMEOUT_SECONDS = 30L

internal class FFmpegWriter(
    output: Path,
    preset: EncodingPreset,
    private val width: Int,
    private val height: Int,
    fps: Double,
    executable: String = "ffmpeg",
) : AutoCloseable {
    private val process: Process
    private val outputStream: OutputStream
    private val channel: WritableByteChannel
    private val log = SynchronizedLog()
    private val stdoutPipe: Thread
    private val stderrPipe: Thread
    @Volatile private var aborted = false
    private var inputClosed = false

    init {
        val command = buildList {
            add(executable)
            addAll(listOf("-hide_banner", "-loglevel", "error", "-y"))
            addAll(listOf("-f", "rawvideo", "-pix_fmt", "nv12"))
            addAll(listOf("-s", "${width}x$height", "-r", fpsText(fps)))
            addAll(
                listOf(
                    "-color_range",
                    "tv",
                    "-colorspace",
                    "bt709",
                    "-color_primaries",
                    "bt709",
                    "-color_trc",
                    "bt709",
                    "-i",
                    "-",
                )
            )
            addAll(preset.videoArgs)
            add(output.toString())
        }

        process =
            try {
                ProcessBuilder(command).directory(output.parent.toFile()).start()
            } catch (failure: IOException) {
                throw NoFFmpegException(failure)
            }

        stdoutPipe = startPipe("ffmpeg stdout", process.inputStream)
        stderrPipe = startPipe("ffmpeg stderr", process.errorStream)

        outputStream = process.outputStream
        channel = Channels.newChannel(outputStream)
    }

    fun write(buffer: ByteBuffer) {
        if (aborted) return

        val expected = width * height * 3 / 2
        require(buffer.remaining() == expected) {
            "frame has ${buffer.remaining()} bytes, expected $expected"
        }

        try {
            while (buffer.hasRemaining()) {
                channel.write(buffer)
            }
        } catch (failure: Throwable) {
            if (!aborted) throw failure
        }
    }

    fun closeInput() {
        if (inputClosed) return

        inputClosed = true
        try {
            channel.close()
        } catch (_: Throwable) {}
    }

    fun waitFor(): Int {
        val startTime = System.nanoTime()
        var remaining = TimeUnit.SECONDS.toNanos(EXIT_TIMEOUT_SECONDS)

        while (true) {
            try {
                return process.exitValue()
            } catch (_: IllegalThreadStateException) {}
            if (remaining <= 0) break

            try {
                Thread.sleep(minOf(TimeUnit.NANOSECONDS.toMillis(remaining) + 1, 100))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }

            remaining =
                TimeUnit.SECONDS.toNanos(EXIT_TIMEOUT_SECONDS) - (System.nanoTime() - startTime)
        }
        process.destroy()

        throw IllegalStateException("ffmpeg did not exit: ${log.text().trim()}")
    }

    fun reason(exitCode: Int): String {
        awaitLog(1_000)
        return log.text().trim().ifEmpty { "exit $exitCode" }
    }

    fun awaitLog(millis: Long) {
        try {
            stdoutPipe.join(millis)
        } catch (_: InterruptedException) {}
        try {
            stderrPipe.join(millis)
        } catch (_: InterruptedException) {}
    }

    fun abort() {
        aborted = true
        closeInput()
        process.destroy()
    }

    override fun close() {
        closeInput()
        try {
            waitFor()
        } catch (_: Throwable) {}
        process.destroy()
        awaitLog(1_000)
    }

    private fun startPipe(
        name: String,
        input: InputStream,
    ): Thread =
        Thread(
                {
                    try {
                        input.copyTo(log)
                    } catch (_: IOException) {}
                },
                name,
            )
            .apply { start() }

    private class SynchronizedLog : OutputStream() {
        private val bytes = ByteArrayOutputStream(4096)

        override fun write(b: Int) {
            synchronized(this) { bytes.write(b) }
        }

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            synchronized(this) { bytes.write(b, off, len) }
        }

        fun text(): String = synchronized(this) { bytes.toString(Charsets.UTF_8) }
    }
}

private fun fpsText(fps: Double): String =
    if (fps == floor(fps)) fps.toLong().toString() else fps.toString()
