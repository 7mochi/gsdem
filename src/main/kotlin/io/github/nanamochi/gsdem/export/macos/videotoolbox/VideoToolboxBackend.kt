package io.github.nanamochi.gsdem.export.macos.videotoolbox

import io.github.nanamochi.gsdem.export.ffmpeg.FfmpegVideoEncoder
import io.github.nanamochi.gsdem.export.ffmpeg.ffmpegSupports

internal object VideoToolboxBackend {
    val videoEncoder =
        FfmpegVideoEncoder(
            ffmpegName = "h264_videotoolbox",
            videoArgs =
                listOf(
                    "-c:v",
                    "h264_videotoolbox",
                    "-profile:v",
                    "high",
                    "-b:v",
                    "12M",
                ),
        )

    fun isAvailable(): Boolean =
        System.getProperty("os.name").startsWith("Mac", ignoreCase = true) &&
            ffmpegSupports("ffmpeg", videoEncoder)
}
