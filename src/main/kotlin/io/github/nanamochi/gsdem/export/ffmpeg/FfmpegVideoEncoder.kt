package io.github.nanamochi.gsdem.export.ffmpeg

internal data class FfmpegVideoEncoder(
    val ffmpegName: String,
    val videoArgs: List<String>,
)
