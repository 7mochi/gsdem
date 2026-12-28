package io.github.nanamochi.gsdem.export.cpu

import io.github.nanamochi.gsdem.export.ffmpeg.FfmpegVideoEncoder

internal object CpuBackend {
    val videoEncoder =
        FfmpegVideoEncoder(
            ffmpegName = "libx264",
            videoArgs =
                listOf(
                    "-c:v",
                    "libx264",
                    "-preset",
                    "medium",
                    "-crf",
                    "20",
                    "-profile:v",
                    "high",
                    "-pix_fmt",
                    "yuv420p",
                ),
        )

    fun isAvailable(): Boolean = true
}
