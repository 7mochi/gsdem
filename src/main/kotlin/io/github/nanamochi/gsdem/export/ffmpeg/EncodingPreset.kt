package io.github.nanamochi.gsdem.export.ffmpeg

import java.nio.file.Path

enum class EncodingPreset(
    val fileExtension: String,
    val videoArgs: List<String>,
) {
    MP4(
        fileExtension = "mp4",
        videoArgs =
            listOf(
                "-an",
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
                "-movflags",
                "+faststart",
                "-f",
                "mp4",
            ),
    );

    companion object {
        fun forPath(path: Path): EncodingPreset? {
            val name = path.fileName?.toString()?.lowercase() ?: return null
            val extension = name.substringAfterLast('.', missingDelimiterValue = "")

            return entries.firstOrNull { it.fileExtension == extension }
        }
    }
}
