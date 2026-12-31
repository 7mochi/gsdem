package io.github.nanamochi.gsdem.export

import io.github.nanamochi.gsdem.VideoExportCancelled
import io.github.nanamochi.gsdem.export.ffmpeg.EncodingPreset
import io.github.nanamochi.gsdem.export.ffmpeg.FfmpegPipeEncoder
import io.github.nanamochi.gsdem.export.ffmpeg.FfmpegPipeExportTarget
import io.github.nanamochi.gsdem.export.ffmpeg.FfmpegVideoEncoder
import io.github.nanamochi.gsdem.export.linux.vaapi.VaapiBackend
import io.github.nanamochi.gsdem.export.linux.vaapi.VaapiExportTarget
import io.github.nanamochi.gsdem.simulation.Simulation
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.math.floor
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL30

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
                    EncodingPreset.entries.joinToString(", ") { it.fileExtension },
            )
    private val parent =
        destination.parent ?: throw IllegalArgumentException("no folder for $destination")
    private val range = ExportPlan.resolve(request, simulation.duration)
    private val from = range.first
    private val to = range.second
    private val fps = request.fps
    val total: Int = ExportPlan.frameCount(from, to, fps)
    private val tempVideo: Path
    private var target: ExportTarget? = null
    private var selectedBackend: ExportBackend = ExportBackend.CPU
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

        tempVideo = Files.createTempFile(parent, ".gsdem-export-", ".mp4")

        try {
            val requested = request.backend
            selectedBackend = requested ?: chooseAutomaticBackend()
            var reportedFailure = false
            try {
                target = createTarget(selectedBackend)
            } catch (failure: Throwable) {
                if (requested != null || selectedBackend == ExportBackend.CPU) throw failure

                reportedFailure = true
                println(
                    "export: ${selectedBackend.name} unavailable: ${failure.message ?: failure}",
                )

                selectedBackend = ExportBackend.CPU
                target = createTarget(selectedBackend)
            }

            if (
                !reportedFailure &&
                    requested == null &&
                    selectedBackend != ExportBackend.VAAPI &&
                    System.getProperty("os.name").startsWith("Linux", ignoreCase = true)
            ) {
                VaapiBackend.lastFailure?.let { println("export: VAAPI unavailable: $it") }
            }

            println(
                "export: $total frames at $fps fps, " +
                    "${size.first}x${size.second}, " +
                    "${"%.3f".format(Locale.ROOT, to - from)} s, " +
                    selectedBackend.name,
            )
        } catch (failure: Throwable) {
            closeTargets()
            Files.deleteIfExists(tempVideo)
            throw failure
        }
    }

    fun step(): Boolean {
        check(!closed) { "export is closed" }

        if (cancelled) throw VideoExportCancelled()
        if (finished) return true

        val activeTarget = target ?: throw IllegalStateException("export target is missing")
        val time = from + frameIndex / fps
        simulation.advanceTo(time)
        simulation.stopped?.let { throw IllegalStateException("playback failed: ${it.message}") }

        val previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING)
        try {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, activeTarget.framebuffer)
            GL11.glViewport(0, 0, size.first, size.second)
            renderFrame(time, 1f / fps.toFloat())
            activeTarget.submitFrame()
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

    private fun chooseAutomaticBackend(): ExportBackend =
        ExportBackend.entries.firstOrNull { backend ->
            backend != ExportBackend.CPU &&
                ExportAvailability.cached(backend) == true &&
                (backend != ExportBackend.VAAPI ||
                    (1.0 <= fps && fps <= Int.MAX_VALUE && fps == floor(fps)))
        } ?: ExportBackend.CPU

    private fun createTarget(backend: ExportBackend): ExportTarget =
        when (backend) {
            ExportBackend.VAAPI -> createVaapiTarget()
            ExportBackend.CPU,
            ExportBackend.AMF,
            ExportBackend.VIDEOTOOLBOX -> createFfmpegPipeTarget(backend)
        }

    private fun createVaapiTarget(): VaapiExportTarget {
        if (fps < 1.0 || fps > Int.MAX_VALUE || fps != floor(fps)) {
            throw IllegalStateException("VAAPI export requires a whole-number FPS")
        }

        val encoder =
            VaapiBackend.openEncoder(size.first, size.second, fps.toInt(), tempVideo)
                ?: throw IllegalStateException(
                    "VAAPI unavailable: ${VaapiBackend.lastFailure ?: "unknown error"}",
                )

        return try {
            VaapiExportTarget(size.first, size.second, encoder)
        } catch (failure: Throwable) {
            encoder.close()

            throw failure
        }
    }

    private fun createFfmpegPipeTarget(backend: ExportBackend): FfmpegPipeExportTarget {
        if (ExportAvailability.cached(backend) != true) {
            throw IllegalStateException("${backend.name} encoder is unavailable")
        }

        val videoEncoder =
            backend.videoEncoder()
                ?: throw IllegalStateException("${backend.name} encoder is missing")
        return createFfmpegPipeTarget(videoEncoder)
    }

    private fun createFfmpegPipeTarget(videoEncoder: FfmpegVideoEncoder): FfmpegPipeExportTarget {
        val encoder =
            FfmpegPipeEncoder(
                output = tempVideo,
                preset = preset,
                videoEncoder = videoEncoder,
                width = size.first,
                height = size.second,
                fps = fps,
            )

        return try {
            FfmpegPipeExportTarget(size.first, size.second, encoder)
        } catch (failure: Throwable) {
            encoder.abort()
            encoder.close()

            throw failure
        }
    }

    private fun finish() {
        if (finished) return
        try {
            val activeTarget = target ?: throw IllegalStateException("export target is missing")

            activeTarget.finish()
            Files.move(tempVideo, destination)
            finished = true
            closeTargets()

            println("export: wrote $destination")
        } catch (failure: Throwable) {
            abort()

            throw failure
        }
    }

    private fun abort() {
        closeTargets()
        try {
            Files.deleteIfExists(tempVideo)
        } catch (_: IOException) {}
    }

    private fun closeTargets() {
        try {
            target?.close()
        } catch (_: Throwable) {}
        target = null
    }
}
