package io.github.nanamochi.gsdem.gamedata.formats

import io.github.nanamochi.gsdem.AssetException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader

private const val HEADER_SIZE = 18
private const val TOP_FIRST = 0x20
private const val MAX_SIDE = 8192
private const val MAX_PIXELS = 16L * 1024L * 1024L

/** Parsed TGA image data. */
class Tga(bytes: ByteArray) {
    val width: Int
    val height: Int
    val rgba: ByteArray

    init {
        if (bytes.size < HEADER_SIZE) throw AssetException("invalid TGA: header is truncated")

        val reader = BinaryReader(bytes)
        val idLength = reader.readUByte()
        val mapType = reader.readUByte()
        val imageType = reader.readUByte()
        reader.readUShort()
        val mapLength = reader.readUShort()
        val mapBits = reader.readUByte()
        reader.readUShort()
        reader.readUShort()
        width = reader.readUShort()
        height = reader.readUShort()
        val bits = reader.readUByte()
        val descriptor = reader.readUByte()

        val [runLength, grey] =
            when (imageType) {
                2 -> false to false
                3 -> false to true
                10 -> true to false
                11 -> true to true
                else ->
                    throw AssetException(
                        "invalid TGA: image type $imageType is not truecolour or greyscale",
                    )
            }
        val pixel =
            when {
                grey && bits == 8 -> 1
                !grey && bits == 24 -> 3
                !grey && bits == 32 -> 4
                else -> throw AssetException("invalid TGA: $bits bits a pixel are not read")
            }

        val pixels = width.toLong() * height.toLong()
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE || pixels > MAX_PIXELS) {
            throw AssetException("invalid TGA: size ${width}x$height")
        }

        val mapBytes = if (mapType == 1) mapLength * ((mapBits + 7) / 8) else 0
        val dataStart = HEADER_SIZE.toLong() + idLength + mapBytes
        if (dataStart > bytes.size) throw AssetException("invalid TGA: pixels are missing")

        val count = pixels.toInt()
        val pixelBytes = count * pixel
        val stored =
            if (runLength) {
                decodeRunLength(bytes, dataStart.toInt(), pixelBytes, pixel)
            } else {
                val end = dataStart + pixelBytes
                if (end > bytes.size) throw AssetException("invalid TGA: pixels end early")

                bytes.copyOfRange(dataStart.toInt(), end.toInt())
            }

        rgba = ByteArray(count * 4)
        for (index in 0 until count) {
            val x = index % width
            val sourceY = index / width
            val y = if ((descriptor and TOP_FIRST) != 0) sourceY else height - 1 - sourceY
            val source = index * pixel
            val target = (y * width + x) * 4
            when (pixel) {
                1 -> {
                    val greyValue = stored[source]
                    rgba[target] = greyValue
                    rgba[target + 1] = greyValue
                    rgba[target + 2] = greyValue
                    rgba[target + 3] = -1
                }
                3 -> {
                    rgba[target] = stored[source + 2]
                    rgba[target + 1] = stored[source + 1]
                    rgba[target + 2] = stored[source]
                    rgba[target + 3] = -1
                }
                else -> {
                    rgba[target] = stored[source + 2]
                    rgba[target + 1] = stored[source + 1]
                    rgba[target + 2] = stored[source]
                    rgba[target + 3] = stored[source + 3]
                }
            }
        }
    }
}

private fun decodeRunLength(
    bytes: ByteArray,
    start: Int,
    pixelBytes: Int,
    pixel: Int,
): ByteArray {
    val stored = ByteArray(pixelBytes)
    var written = 0
    var at = start
    while (written < pixelBytes) {
        if (at >= bytes.size) throw AssetException("invalid TGA: pixels end early")

        val packet = bytes[at++].toInt() and 0xFF
        val repeat = (packet and 0x7F) + 1
        val values = repeat * pixel
        val count = minOf(values, pixelBytes - written)
        if ((packet and 0x80) != 0) {
            if (at + pixel > bytes.size) throw AssetException("invalid TGA: pixels end early")

            for (i in 0 until repeat) {
                val target = written + i * pixel
                if (target >= pixelBytes) break
                bytes.copyInto(stored, target, at, at + pixel)
            }
            at += pixel
        } else {
            if (at + values > bytes.size) throw AssetException("invalid TGA: pixels end early")
            bytes.copyInto(stored, written, at, at + count)
            at += values
        }

        written += count
    }

    return stored
}
