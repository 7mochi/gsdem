package io.github.nanamochi.gsdem.dem.demo.types

import io.github.nanamochi.gsdem.dem.DemoFormatException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader

val DEMO_MAGIC = byteArrayOf(0x48, 0x4C, 0x44, 0x45, 0x4D, 0x4F, 0x00, 0x00)
const val MAGIC_SIZE = 8
const val MAP_NAME_SIZE = 260
const val GAME_DIR_SIZE = 260
const val LEGACY_MAP_NAME_SIZE = 128
const val LEGACY_GAME_DIR_SIZE = 128
const val HEADER_SIZE = 544
const val LEGACY_HEADER_SIZE = 280

/** Header byte length for [demoProtocol]. */
fun headerLength(demoProtocol: Int): Int =
    when (demoProtocol) {
        4 -> LEGACY_HEADER_SIZE
        5 -> HEADER_SIZE
        else -> throw DemoFormatException("unsupported demo protocol $demoProtocol")
    }

/** Demo file header. */
data class Header(
    /** Demo protocol, 4 or 5. */
    val demoProtocol: Int,
    /** Network protocol inside the demo, for example 47 or 48. */
    val networkProtocol: Int,
    val mapName: String,
    val gameDirectory: String,
    val mapChecksum: Long,
    val directoryOffset: Int,
    /** Header length in bytes; protocol 4 files come in 280 and 544 byte forms. */
    val headerSize: Int = headerLength(demoProtocol),
) {
    init {
        val expected =
            when {
                demoProtocol == 5 && headerSize == HEADER_SIZE -> MAP_NAME_SIZE
                demoProtocol == 4 && headerSize == LEGACY_HEADER_SIZE -> LEGACY_MAP_NAME_SIZE
                demoProtocol == 4 && headerSize == HEADER_SIZE -> MAP_NAME_SIZE
                else ->
                    throw DemoFormatException(
                        "unsupported demo protocol $demoProtocol with $headerSize-byte header"
                    )
            }
        require(mapName.encodeToByteArray().size <= expected) {
            "map name exceeds $expected bytes"
        }
        require(gameDirectory.encodeToByteArray().size <= expected) {
            "game directory exceeds $expected bytes"
        }
    }
}

/** Parses a demo header from [bytes], choosing the protocol 4 header size that fits the file. */
fun parseDemoHeader(
    bytes: ByteArray,
    fileLength: Int = bytes.size,
): Header {
    if (fileLength < LEGACY_HEADER_SIZE) {
        throw DemoFormatException(
            "file is $fileLength bytes, shorter than the $LEGACY_HEADER_SIZE-byte header"
        )
    }
    if (bytes.size < MAGIC_SIZE || !bytes.copyOfRange(0, MAGIC_SIZE).contentEquals(DEMO_MAGIC)) {
        throw DemoFormatException("not a GoldSrc demo: bad magic")
    }
    val probe = BinaryReader(bytes, limit = minOf(bytes.size, LEGACY_HEADER_SIZE))
    probe.seek(MAGIC_SIZE)
    val protocol = probe.readInt()
    val layouts =
        when (protocol) {
            4 -> listOf(LEGACY_HEADER_SIZE, HEADER_SIZE)
            5 -> listOf(HEADER_SIZE)
            else -> throw DemoFormatException("unsupported demo protocol $protocol")
        }
    var failure: DemoFormatException? = null
    var firstCandidate: Header? = null
    for (length in layouts) {
        if (fileLength < length) {
            failure =
                DemoFormatException(
                    "file is $fileLength bytes, shorter than the $length-byte header"
                )
            continue
        }
        if (bytes.size < length) {
            failure = DemoFormatException("cannot read the $length-byte header")
            continue
        }
        val reader = BinaryReader(bytes, limit = length)
        reader.seek(MAGIC_SIZE)
        val demoProtocol = reader.readInt()
        val networkProtocol = reader.readInt()
        val mapLen = if (length == LEGACY_HEADER_SIZE) LEGACY_MAP_NAME_SIZE else MAP_NAME_SIZE
        val gameLen = if (length == LEGACY_HEADER_SIZE) LEGACY_GAME_DIR_SIZE else GAME_DIR_SIZE
        val mapName = readHeaderCString(reader, mapLen)
        val gameDir = readHeaderCString(reader, gameLen)
        val mapChecksum = reader.readUInt()
        val directoryOffset = reader.readInt()
        val candidate =
            Header(
                demoProtocol,
                networkProtocol,
                mapName,
                gameDir,
                mapChecksum,
                directoryOffset,
                length,
            )
        if (firstCandidate == null) firstCandidate = candidate
        val validOffset =
            directoryOffset == 0 ||
                (directoryOffset >= length && directoryOffset.toLong() + 4 <= fileLength)
        if (validOffset) return candidate
        failure =
            DemoFormatException("directory offset $directoryOffset is outside $length..$fileLength")
    }
    firstCandidate?.let {
        return it
    }
    throw failure ?: DemoFormatException("could not read the demo header")
}

private fun readHeaderCString(
    reader: BinaryReader,
    length: Int,
): String {
    val raw = reader.readBytes(length)
    val end = raw.indexOf(0.toByte())
    return raw.copyOfRange(0, if (end == -1) raw.size else end).decodeToString()
}
