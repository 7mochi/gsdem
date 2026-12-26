package io.github.nanamochi.gsdem.ui.util

import io.github.nanamochi.gsdem.dem.MAX_DEMO_BUFFER
import io.github.nanamochi.gsdem.dem.MAX_DIRECTORY_ENTRIES
import io.github.nanamochi.gsdem.dem.MAX_NETWORK_MESSAGE
import io.github.nanamochi.gsdem.dem.MAX_SOUND_SAMPLE
import io.github.nanamochi.gsdem.dem.demo.types.DEMO_INFO_SIZE
import io.github.nanamochi.gsdem.dem.demo.types.HEADER_SIZE
import io.github.nanamochi.gsdem.dem.demo.types.Header
import io.github.nanamochi.gsdem.dem.demo.types.LEGACY_HEADER_SIZE
import io.github.nanamochi.gsdem.dem.demo.types.PRE_45_DEMO_INFO_SIZE
import io.github.nanamochi.gsdem.dem.demo.types.parseDemoHeader
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.Protocols
import io.github.nanamochi.gsdem.simulation.state.NetworkDecoder
import java.io.IOException
import java.io.RandomAccessFile
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// svc_hltv appears in the first network frames so stop scanning early
private const val MAX_SCANNED_FRAMES = 512
private const val MAX_SCANNED_NETWORK_FRAMES = 8

/** Finds GoldSrc demos under the configured folders. */
object DemoScanner {
    fun find(folders: List<Path>): List<DemoFile> {
        val seen = HashSet<Path>()
        val entries = ArrayList<DemoFile>()
        for (folder in folders) {
            if (!Files.isDirectory(folder)) continue

            try {
                Files.walk(folder).use { paths ->
                    paths
                        .filter { path ->
                            Files.isRegularFile(path) &&
                                path.fileName.toString().endsWith(".dem", ignoreCase = true)
                        }
                        .forEach { path ->
                            val normalized = path.toAbsolutePath().normalize()
                            if (seen.add(normalized)) {
                                entry(normalized)?.let(entries::add)
                            }
                        }
                }
            } catch (_: IOException) {} catch (_: UncheckedIOException) {} catch (
                _: SecurityException) {}
        }

        return entries.sortedWith(
            compareBy<DemoFile, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.path.toString() }
        )
    }

    private fun entry(path: Path): DemoFile? {
        val header =
            try {
                val length = Files.size(path)
                if (length < LEGACY_HEADER_SIZE || length > Int.MAX_VALUE) return null
                val bytes = Files.newInputStream(path).use { it.readNBytes(HEADER_SIZE) }
                parseDemoHeader(bytes, length.toInt())
            } catch (_: Exception) {
                return null
            }

        val modified =
            try {
                Files.getLastModifiedTime(path).toMillis()
            } catch (_: Exception) {
                null
            }

        return DemoFile(
            path = path,
            name = path.fileName?.toString() ?: path.toString(),
            mapName = header.mapName.trim(),
            gameDirectory = header.gameDirectory.trim(),
            demoProtocol = header.demoProtocol,
            networkProtocol = header.networkProtocol,
            recordedAt =
                modified?.let {
                    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime()
                },
            hltv = path.isHltv(header),
        )
    }

    private fun Path.isHltv(header: Header): Boolean {
        if (header.demoProtocol != 5 || header.networkProtocol < 45) return false

        val protocol =
            try {
                Protocols.select(header.demoProtocol, header.networkProtocol)
            } catch (_: Exception) {
                return false
            }

        return try {
            RandomAccessFile(toFile(), "r").use { file ->
                detectHltv(file, header, protocol)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun detectHltv(
        file: RandomAccessFile,
        header: Header,
        protocol: Protocol,
    ): Boolean {
        val directoryOffset = header.directoryOffset.toLong()
        if (directoryOffset == 0L) {
            return scanHltvEntry(
                file,
                header,
                header.headerSize.toLong(),
                file.length(),
                NetworkDecoder(protocol),
            )
        }
        if (directoryOffset < header.headerSize || directoryOffset + 4 > file.length()) return false

        file.seek(directoryOffset)
        val directoryCount = file.readIntLe()
        if (directoryCount !in 0..MAX_DIRECTORY_ENTRIES) return false

        val entryRanges = ArrayList<Pair<Long, Int>>(directoryCount)
        repeat(directoryCount) {
            file.readIntLe()
            file.seek(file.filePointer + 64)
            file.seek(file.filePointer + 16)
            val frameOffset = file.readIntLe().toLong()
            val frameLength = file.readIntLe()
            entryRanges.add(frameOffset to frameLength)
        }

        val networkDecoder = NetworkDecoder(protocol)
        for ([entryOffset, entryLength] in entryRanges) {
            if (entryOffset < header.headerSize || entryLength <= 0) continue
            val entryEnd = entryOffset + entryLength
            if (entryEnd > file.length()) continue

            if (scanHltvEntry(file, header, entryOffset, entryEnd, networkDecoder)) return true
            if (networkDecoder.hltv) return true
        }

        return false
    }

    private fun scanHltvEntry(
        file: RandomAccessFile,
        header: Header,
        entryOffset: Long,
        entryEnd: Long,
        networkDecoder: NetworkDecoder,
    ): Boolean {
        val demoInfoLength =
            if (header.networkProtocol < 45) PRE_45_DEMO_INFO_SIZE else DEMO_INFO_SIZE
        var position = entryOffset
        var framesScanned = 0
        var networkFramesScanned = 0

        while (
            position + 9 <= entryEnd &&
                framesScanned < MAX_SCANNED_FRAMES &&
                networkFramesScanned < MAX_SCANNED_NETWORK_FRAMES
        ) {
            file.seek(position)
            val type = file.readUnsignedByte()
            position += 9

            when (type) {
                0,
                1 -> {
                    position += demoInfoLength + 28
                    if (position + 4 > entryEnd) return false
                    file.seek(position)
                    val length = file.readIntLe()
                    position += 4
                    if (length !in 0..MAX_NETWORK_MESSAGE || position + length > entryEnd) {
                        return false
                    }
                    val payload = ByteArray(length)
                    file.readFully(payload)
                    position += length
                    try {
                        networkDecoder.networkFrame(0L, payload) {}
                    } catch (_: Exception) {}

                    if (networkDecoder.hltv) return true
                    networkFramesScanned++
                }
                2 -> {}
                3 -> position += 64
                4 -> position += 32
                5 -> return false
                6 -> position += 84
                7 -> position += 8
                8 -> {
                    position += 4
                    if (position + 4 > entryEnd) return false

                    file.seek(position)

                    val sampleLength = file.readIntLe()
                    position += 4
                    if (sampleLength !in 0..MAX_SOUND_SAMPLE) return false

                    position += sampleLength.toLong() + 16
                }
                9 -> {
                    if (position + 4 > entryEnd) return false

                    file.seek(position)

                    val length = file.readIntLe()
                    position += 4
                    if (length !in 0..MAX_DEMO_BUFFER) return false

                    position += length.toLong()
                }
                else -> return false
            }
            framesScanned++
        }

        return false
    }

    private fun RandomAccessFile.readIntLe(): Int {
        val bytes = ByteArray(4)
        readFully(bytes)
        return (bytes[0].toInt() and 0xFF) or
            ((bytes[1].toInt() and 0xFF) shl 8) or
            ((bytes[2].toInt() and 0xFF) shl 16) or
            (bytes[3].toInt() shl 24)
    }
}

/** One demo found by [DemoScanner]. */
data class DemoFile(
    val path: Path,
    val name: String,
    val mapName: String,
    val gameDirectory: String,
    val demoProtocol: Int,
    val networkProtocol: Int,
    val recordedAt: LocalDateTime?,
    val hltv: Boolean,
) {
    val recordedAtText: String?
        get() = recordedAt?.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))

    val kind: String
        get() = if (hltv) "HLTV" else "POV"
}
