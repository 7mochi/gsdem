package io.github.nanamochi.gsdem.export

import io.github.nanamochi.gsdem.VideoExportCancelled
import io.github.nanamochi.gsdem.export.ffmpeg.EncodingPreset
import io.github.nanamochi.gsdem.export.ffmpeg.FFmpegWriter
import io.github.nanamochi.gsdem.simulation.Simulation
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicReference
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL30

private val DONE = Any()

internal class ExportRunner(
    private val simulation: Simulation,
    request: ExportRequest,
    private val size: Pair<Int, Int>,
    private val renderFrame: (time: Double, delta: Float) -> Unit,
    private val onProgress: ((done: Int, total: Int) -> Unit)? = null,
) : AutoCloseable {
    private val destination = request.path.toAbsolutePath().normalize()
    private val preset =
        EncodingPreset.forPath(destination)
            ?: throw IllegalArgumentException(
                "unsupported video extension for $destination; use " +
                    EncodingPreset.entries.joinToString(", ") { it.fileExtension }
            )
    private val parent =
        destination.parent ?: throw IllegalArgumentException("no folder for $destination")
    private val range = ExportPlan.resolve(request, simulation.duration)
    private val from = range.first
    private val to = range.second
    private val fps = request.fps
    val total: Int = ExportPlan.frameCount(from, to, fps)
    private val tempVideo: Path
    private val writer: FFmpegWriter
    private val writerThread: Thread
    private val pending = LinkedBlockingQueue<Any>()
    private val writerFailure = AtomicReference<Throwable?>(null)
    private val target: Nv12ExportTarget
    private var frameIndex = 0
    private var finished = false
    private var closed = false
    private var cancelled = false

    init {
        require(Files.isDirectory(parent)) { "output folder does not exist: $parent" }
        require(!Files.exists(destination)) { "output already exists: $destination" }
        ExportPlan.requireEvenSize(size)

        simulation.advanceTo(from)
        simulation.stopped?.let { throw IllegalStateException("playback failed: ${it.message}") }

        target = Nv12ExportTarget(size.first, size.second)
        tempVideo =
            try {
                Files.createTempFile(parent, ".gsdem-export-", ".mp4")
            } catch (failure: Throwable) {
                target.close()

                throw failure
            }
        writer =
            try {
                FFmpegWriter(
                    output = tempVideo,
                    preset = preset,
                    width = size.first,
                    height = size.second,
                    fps = fps,
                )
            } catch (failure: Throwable) {
                target.close()
                Files.deleteIfExists(tempVideo)

                throw failure
            }
        println(
            "export: $total frames at $fps fps, " +
                "${size.first}x${size.second}, " +
                "${"%.3f".format(Locale.ROOT, to - from)} s"
        )
        writerThread =
            try {
                Thread(
                        {
                            var failure: Throwable? = null
                            try {
                                while (true) {
                                    val item = pending.take()
                                    if (item === DONE) break
                                    val frame = item as Nv12ExportTarget.MappedFrame
                                    try {
                                        if (failure == null) {
                                            writer.write(frame.view)
                                        }
                                    } catch (writeError: Throwable) {
                                        failure = writeError
                                        writerFailure.set(writeError)
                                    } finally {
                                        target.release(frame.slot)
                                    }
                                }
                            } catch (_: InterruptedException) {
                                // cancelled
                            } finally {
                                writer.closeInput()
                            }
                        },
                        "video writer",
                    )
                    .apply {
                        isDaemon = true
                        start()
                    }
            } catch (failure: Throwable) {
                writer.abort()
                target.close()
                Files.deleteIfExists(tempVideo)

                throw failure
            }
    }

    /** Renders the next frame; returns true once the video is finalized. */
    fun step(): Boolean {
        check(!closed) { "export is closed" }

        if (cancelled) throw VideoExportCancelled()
        if (finished) return true

        checkBackground()

        val time = from + frameIndex / fps
        simulation.advanceTo(time)
        simulation.stopped?.let { throw IllegalStateException("playback failed: ${it.message}") }

        val previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING)
        try {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.framebuffer)
            GL11.glViewport(0, 0, size.first, size.second)
            renderFrame(time, 1f / fps.toFloat())
            target.encode { frame -> pending.put(frame) }
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo)
        }

        frameIndex++
        onProgress?.invoke(frameIndex, total)
        if (frameIndex >= total) {
            finish()
            return true
        }

        return false
    }

    fun cancel() {
        cancelled = true
    }

    override fun close() {
        if (closed) return
        closed = true
        if (!finished) abort()
    }

    private fun finish() {
        if (finished) return

        try {
            target.finish { frame -> pending.put(frame) }
            pending.put(DONE)
            writerThread.join()

            checkBackground()

            val exit = writer.waitFor()
            if (exit != 0) {
                throw IllegalStateException("ffmpeg video failed: ${writer.reason(exit)}")
            }

            writer.close()
            Files.move(tempVideo, destination)
            finished = true
            target.close()

            println("export: wrote $destination")
        } catch (failure: Throwable) {
            abort()
            throw failure
        }
    }

    private fun abort() {
        pending.offer(DONE)
        writer.abort()
        writerThread.interrupt()
        try {
            writerThread.join(1_000)
        } catch (_: InterruptedException) {}
        writer.awaitLog(500)
        try {
            Files.deleteIfExists(tempVideo)
        } catch (_: IOException) {}
        target.close()
    }

    private fun checkBackground() {
        writerFailure.get()?.let {
            throw IllegalStateException("writing video failed: ${it.message ?: it}")
        }
    }
}
