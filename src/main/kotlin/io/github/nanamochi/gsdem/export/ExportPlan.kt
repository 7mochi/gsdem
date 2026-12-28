package io.github.nanamochi.gsdem.export

import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.ceil

const val DEFAULT_FPS: Double = 60.0
val DEFAULT_SIZE: Pair<Int, Int> = 1280 to 720

object ExportPlan {
    fun frameCount(
        from: Double,
        to: Double,
        fps: Double,
    ): Int {
        require(to > from) { "to must be after from" }
        require(fps.isFinite() && fps > 0.0) { "fps must be positive" }

        return ceil((to - from) * fps - 1e-9).toInt().coerceAtLeast(1)
    }

    fun resolve(
        request: ExportRequest,
        demoEnd: Double,
    ): Pair<Double, Double> {
        require(demoEnd > 0.0) { "the demo has no playable duration" }

        val from = request.from ?: 0.0
        val to = request.to ?: demoEnd

        require(from < demoEnd) { "start $from is not before the demo end $demoEnd" }
        require(to > from) { "end $to must be after start $from" }
        require(to <= demoEnd) { "end $to is past the demo end $demoEnd" }

        return from to to
    }

    fun defaultPath(demo: Path): Path {
        val folder = demo.toAbsolutePath().normalize().parent ?: Path.of("").toAbsolutePath()
        val base = demo.fileName?.toString()?.substringBeforeLast(".") ?: "demo"
        var candidate = folder.resolve("$base.mp4")
        var index = 1
        while (Files.exists(candidate)) {
            val suffix = if (index == 1) "-render" else "-render-$index"
            candidate = folder.resolve("$base$suffix.mp4")
            index++
        }

        return candidate
    }

    fun requireEvenSize(size: Pair<Int, Int>) {
        val [width, height] = size

        require(width > 0 && height > 0) { "video size must be positive, got ${width}x$height" }
        require(width % 2 == 0 && height % 2 == 0) {
            "video size must be even for yuv420p, got ${width}x$height"
        }
    }
}

data class ExportRequest(
    val path: Path,
    val from: Double? = null,
    val to: Double? = null,
    val fps: Double = DEFAULT_FPS,
    val backend: ExportBackend? = null,
) {
    init {
        require(fps.isFinite() && fps > 0.0) { "fps must be positive" }
        require(from == null || (from.isFinite() && from >= 0.0)) {
            "from must be a non-negative number"
        }
        require(to == null || (to.isFinite() && to >= 0.0)) {
            "to must be a non-negative number"
        }
    }
}
