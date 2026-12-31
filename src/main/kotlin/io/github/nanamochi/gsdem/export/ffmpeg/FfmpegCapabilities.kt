package io.github.nanamochi.gsdem.export.ffmpeg

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val PROBE_WIDTH = 320
private const val PROBE_HEIGHT = 180
private const val VERSION_TIMEOUT_SECONDS = 5L

private val supportCache = ConcurrentHashMap<String, Boolean>()
private val versionCache = ConcurrentHashMap<String, String>()

internal fun ffmpegSupports(
    executable: String,
    encoder: FfmpegVideoEncoder,
): Boolean {
    val fingerprint = toolFingerprint(executable)
    val key = "$fingerprint|${encoder.ffmpegName}"
    supportCache[key]?.let {
        return it
    }

    val result = runCatching { probe(executable, encoder) }.getOrDefault(false)
    supportCache[key] = result

    return result
}

internal fun ffmpegListsEncoder(
    output: String,
    encoder: FfmpegVideoEncoder,
): Boolean =
    output.lineSequence().any { line ->
        val fields = line.trim().split(Regex("\\s+"))
        fields.size >= 2 && fields[1] == encoder.ffmpegName
    }

private fun probe(
    executable: String,
    encoder: FfmpegVideoEncoder,
): Boolean {
    val listProcess =
        ProcessBuilder(executable, "-hide_banner", "-encoders").redirectErrorStream(true).start()
    val listOutput = readProcessOutput(listProcess, VERSION_TIMEOUT_SECONDS) ?: return false
    if (listProcess.exitValue() != 0 || !ffmpegListsEncoder(listOutput, encoder)) return false

    val encodeProcess =
        ProcessBuilder(
                buildList {
                    addAll(
                        listOf(
                            executable,
                            "-hide_banner",
                            "-loglevel",
                            "error",
                            "-y",
                            "-f",
                            "rawvideo",
                            "-pix_fmt",
                            "nv12",
                            "-s",
                            "${PROBE_WIDTH}x${PROBE_HEIGHT}",
                            "-r",
                            "30",
                            "-i",
                            "-",
                        ),
                    )
                    addAll(encoder.videoArgs)
                    addAll(listOf("-f", "null", "-"))
                },
            )
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    val frameBytes = PROBE_WIDTH * PROBE_HEIGHT * 3 / 2
    val frames = ByteArray(frameBytes * 2)
    val writer = Thread {
        try {
            encodeProcess.outputStream.use { stream -> stream.write(frames) }
        } catch (_: IOException) {}
    }
        .apply {
            isDaemon = true
            start()
        }

    if (!encodeProcess.waitFor(10, TimeUnit.SECONDS)) {
        encodeProcess.destroyForcibly()
        return false
    }
    try {
        writer.join(1_000)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }

    return encodeProcess.exitValue() == 0
}

private fun toolFingerprint(executable: String): String =
    versionCache.getOrPut(executable) {
        runCatching {
                val process =
                    ProcessBuilder(executable, "-version").redirectErrorStream(true).start()
                readProcessOutput(process, VERSION_TIMEOUT_SECONDS)
                    ?.lineSequence()
                    ?.firstOrNull()
                    ?.trim()
                    ?.ifEmpty { executable } ?: executable
            }
            .getOrDefault(executable)
    }

private fun readProcessOutput(
    process: Process,
    timeoutSeconds: Long,
): String? {
    val output = ByteArrayOutputStream()
    val reader = Thread {
        try {
            process.inputStream.use { input -> input.copyTo(output) }
        } catch (_: IOException) {}
    }
        .apply {
            isDaemon = true
            start()
        }

    if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
        process.destroyForcibly()
        try {
            reader.join(1_000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return null
    }
    try {
        reader.join(1_000)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }

    return output.toString(Charsets.UTF_8)
}
