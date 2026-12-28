package io.github.nanamochi.gsdem.export.windows.amf

import io.github.nanamochi.gsdem.export.ffmpeg.FfmpegVideoEncoder
import io.github.nanamochi.gsdem.export.ffmpeg.ffmpegSupports

internal object AmfBackend {
    val videoEncoder =
        FfmpegVideoEncoder(
            ffmpegName = "h264_amf",
            videoArgs =
                listOf(
                    "-c:v",
                    "h264_amf",
                    "-usage",
                    "transcoding",
                    "-profile:v",
                    "high",
                    "-quality",
                    "quality",
                    "-rc",
                    "cqp",
                    "-qp_i",
                    "16",
                    "-qp_p",
                    "16",
                    "-qp_b",
                    "16",
                ),
        )

    fun isAvailable(): Boolean =
        System.getProperty("os.name").startsWith("Windows", ignoreCase = true) &&
            ffmpegSupports("ffmpeg", videoEncoder)
}
