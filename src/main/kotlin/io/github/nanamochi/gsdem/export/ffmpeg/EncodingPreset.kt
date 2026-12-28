package io.github.nanamochi.gsdem.export.ffmpeg

import java.nio.file.Path

enum class EncodingPreset(
    val fileExtension: String,
    val containerArgs: List<String>,
) {
    MP4(
        fileExtension = "mp4",
        containerArgs = listOf("-an", "-movflags", "+faststart", "-f", "mp4"),
    );

    companion object {
        fun forPath(path: Path): EncodingPreset? {
            val name = path.fileName?.toString()?.lowercase() ?: return null
            val extension = name.substringAfterLast('.', missingDelimiterValue = "")

            return entries.firstOrNull { it.fileExtension == extension }
        }
    }
}
