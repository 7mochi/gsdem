package io.github.nanamochi.gsdem.gamedata.formats

import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.gamedata.AssetException

private const val HEADER_SIZE = 40
private const val VERSION = 2
private const val MAX_FRAMES = 4096
private const val MAX_FRAME_TEXELS = 16 * 1024 * 1024
private const val MAX_PALETTE_COLOURS = 256

/** Parsed SPR sprite data. */
class Spr(bytes: ByteArray) {
    val orientation: Orientation
    val format: Format
    val radius: Float
    val palette: Palette
    val frames: List<Frame>

    init {
        if (bytes.size < HEADER_SIZE) throw AssetException("invalid SPR: header is truncated")

        val reader = BinaryReader(bytes)
        val signature = String(reader.readBytes(4), Charsets.US_ASCII)
        if (signature != "IDSP") throw AssetException("invalid SPR: signature is $signature")

        val version = reader.readInt()
        if (version != VERSION)
            throw AssetException("invalid SPR: version is $version, expected $VERSION")

        orientation =
            when (val value = reader.readInt()) {
                0 -> Orientation.ParallelUpright
                1 -> Orientation.FacingUpright
                2 -> Orientation.Parallel
                3 -> Orientation.Oriented
                4 -> Orientation.ParallelOriented
                else -> throw AssetException("invalid SPR: orientation $value is unknown")
            }
        format =
            when (val value = reader.readInt()) {
                0 -> Format.Normal
                1 -> Format.Additive
                2 -> Format.IndexAlpha
                3 -> Format.AlphaTest
                else -> throw AssetException("invalid SPR: format $value is unknown")
            }

        radius = reader.readFloat()
        reader.readInt()
        reader.readInt()

        val frameCount = reader.readInt()
        if (frameCount !in 0..MAX_FRAMES) {
            throw AssetException("invalid SPR: frame count $frameCount")
        }

        reader.readFloat()
        reader.readInt()

        val colours = reader.readUShort()
        if (colours !in 1..MAX_PALETTE_COLOURS) {
            throw AssetException("invalid SPR: $colours palette colours")
        }

        val paletteBytes = ByteArray(MAX_PALETTE_COLOURS * 3)
        reader.readBytes(colours * 3).copyInto(paletteBytes)
        palette = Palette(paletteBytes)

        val parsed = ArrayList<Frame>(frameCount)
        for (index in 0 until frameCount) {
            when (reader.readInt()) {
                0 -> parsed.add(readFrame(reader, null))
                else -> {
                    val grouped = reader.readInt()
                    if (grouped !in 0..MAX_FRAMES - parsed.size) {
                        throw AssetException("invalid SPR: frame group $grouped is out of range")
                    }
                    val intervals = FloatArray(grouped) { reader.readFloat() }
                    for (interval in intervals) {
                        parsed.add(readFrame(reader, interval))
                    }
                }
            }
        }
        frames = parsed
    }

    /** How a sprite faces the camera. */
    enum class Orientation {
        ParallelUpright,
        FacingUpright,
        Parallel,
        Oriented,
        ParallelOriented,
    }

    /** How palette indices become colors. */
    enum class Format {
        Normal,
        Additive,
        IndexAlpha,
        AlphaTest,
    }

    /** One sprite frame with its origin offset, size and palette indices. */
    data class Frame(
        val originX: Int,
        val originY: Int,
        val width: Int,
        val height: Int,
        val indices: ByteArray,
        val interval: Float?,
    )
}

private fun readFrame(reader: BinaryReader, interval: Float?): Spr.Frame {
    val originX = reader.readInt()
    val originY = reader.readInt()
    val width = reader.readInt()
    val height = reader.readInt()
    if (width < 0 || height < 0) {
        throw AssetException("invalid SPR: frame has negative size $width x $height")
    }

    val texels = width.toLong() * height.toLong()
    if (texels > MAX_FRAME_TEXELS) {
        throw AssetException("invalid SPR: frame $width x $height exceeds $MAX_FRAME_TEXELS texels")
    }

    val indices = reader.readBytes(texels.toInt())

    return Spr.Frame(originX, originY, width, height, indices, interval)
}
