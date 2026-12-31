package io.github.nanamochi.gsdem.gamedata.formats

import io.github.nanamochi.gsdem.AssetException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader

private const val HEADER_SIZE = 12
private const val ENTRY_SIZE = 32
private const val MAX_ENTRIES = 1 shl 18
private const val MIP_HEADER_SIZE = 40
private const val MAX_TEXTURE_SIDE = 8192
private const val MAX_PALETTE_COLOURS = 256

/** Parsed WAD3 archive data. */
class Wad(private val bytes: ByteArray) {
    val entries: List<Entry>

    init {
        if (bytes.size < HEADER_SIZE) throw AssetException("invalid WAD3: header is truncated")

        val reader = BinaryReader(bytes)
        val signature = String(reader.readBytes(4), Charsets.US_ASCII)
        if (signature != "WAD3") throw AssetException("invalid WAD3: signature is $signature")

        val entryCount = reader.readInt()
        val directoryOffset = reader.readInt()
        if (entryCount !in 0..MAX_ENTRIES) {
            throw AssetException("invalid WAD3: entry count $entryCount")
        }

        val directoryEnd = directoryOffset.toLong() + entryCount.toLong() * ENTRY_SIZE
        if (directoryOffset < 0 || directoryEnd > bytes.size) {
            throw AssetException("invalid WAD3: directory runs past the end")
        }

        val parsed = ArrayList<Entry>(entryCount)
        for (index in 0 until entryCount) {
            val at = directoryOffset + index * ENTRY_SIZE
            val entryReader = BinaryReader(bytes, start = at, limit = at + ENTRY_SIZE)
            val offset = entryReader.readInt()
            entryReader.readInt()
            val size = entryReader.readInt()
            val type = entryReader.readUByte()
            val compression = entryReader.readUByte()
            entryReader.readUShort()
            val name = entryReader.readBytes(16).readName()
            if (offset < 0 || size < 0 || offset.toLong() + size.toLong() > bytes.size) {
                throw AssetException("invalid WAD3: entry $index ($name) is outside the archive")
            }

            parsed.add(Entry(name, type, compression, offset, size))
        }

        entries = parsed
    }

    /** Finds the first entry named [name], ignoring ASCII case. */
    fun find(name: String): Entry? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Decodes a texture or decal entry as a full-size mip level with palette. */
    fun mipTexture(entry: Entry): MipTexture {
        if (entry.type != EntryType.MIP_TEXTURE && entry.type != EntryType.DECAL) {
            throw AssetException("invalid WAD3: entry ${entry.name} is not a texture")
        }

        if (entry.compression != 0) {
            throw AssetException(
                "invalid WAD3: entry ${entry.name} uses compression ${entry.compression}",
            )
        }

        return bytes.readMipTexture(entry.offset, entry.offset + entry.size)
    }

    /** A WAD3 directory entry. */
    data class Entry(
        val name: String,
        val type: Int,
        val compression: Int,
        val offset: Int,
        val size: Int,
    )

    /** WAD3 entry types used by GoldSrc. */
    object EntryType {
        const val DECAL = 0x40
        const val PICTURE = 0x42
        const val MIP_TEXTURE = 0x43
        const val FONT = 0x46
    }
}

/** A miptex full-size level with a palette. */
data class MipTexture(
    val name: String,
    val width: Int,
    val height: Int,
    val indices: ByteArray,
    val palette: Palette,
) {
    /** Converts full-size pixels to RGBA8, with index 255 transparent for `{` textures. */
    fun toRgba(): ByteArray {
        val rgba = palette.toRgba(indices, if (name.startsWith("{")) 255 else -1)
        if (name.startsWith("{")) fillCutOut(rgba)

        return rgba
    }

    /** Decal pixels in RGBA8. */
    fun toDecalRgba(): ByteArray {
        val colour = if (palette.size > 255) palette.rgb(255) else 0
        val red = ((colour ushr 16) and 0xFF).toByte()
        val green = ((colour ushr 8) and 0xFF).toByte()
        val blue = (colour and 0xFF).toByte()
        val pixels = ByteArray(indices.size * 4)
        for (index in indices.indices) {
            val at = index * 4
            pixels[at] = red
            pixels[at + 1] = green
            pixels[at + 2] = blue
            pixels[at + 3] = indices[index]
        }

        return pixels
    }

    private fun fillCutOut(pixels: ByteArray) {
        if (width <= 0 || height <= 0 || width.toLong() * height.toLong() * 4L > pixels.size) return

        val source = pixels.copyOf()
        for (y in 0 until height) {
            for (x in 0 until width) {
                val at = (y * width + x) * 4
                if (source[at + 3] != 0.toByte()) continue

                var red = 0
                var green = 0
                var blue = 0
                var solid = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val nearX = (x + dx + width) % width
                        val nearY = (y + dy + height) % height
                        val near = (nearY * width + nearX) * 4
                        if (source[near + 3] == 0.toByte()) continue

                        red += source[near].toInt() and 0xFF
                        green += source[near + 1].toInt() and 0xFF
                        blue += source[near + 2].toInt() and 0xFF
                        solid++
                    }
                }

                if (solid == 0) continue

                pixels[at] = (red / solid).toByte()
                pixels[at + 1] = (green / solid).toByte()
                pixels[at + 2] = (blue / solid).toByte()
            }
        }
    }
}

/** An RGB palette with up to 256 colors stored as three bytes per color. */
class Palette(bytes: ByteArray) {
    private val rgb: ByteArray = bytes.copyOf()

    init {
        if (rgb.isEmpty()) throw AssetException("empty palette")
        if (rgb.size % 3 != 0) {
            throw AssetException("palette size ${rgb.size} is not a whole number of colours")
        }
        if (rgb.size > MAX_PALETTE_COLOURS * 3) {
            throw AssetException("palette has more than $MAX_PALETTE_COLOURS colours")
        }
    }

    val size: Int
        get() = rgb.size / 3

    /** Packed 0xRRGGBB colour at [index]. */
    fun rgb(index: Int): Int {
        if (index !in 0 until size) {
            throw AssetException("palette index $index outside $size colours")
        }

        val at = index * 3

        return ((rgb[at].toInt() and 0xFF) shl 16) or
            ((rgb[at + 1].toInt() and 0xFF) shl 8) or
            (rgb[at + 2].toInt() and 0xFF)
    }

    /** Converts indexed [pixels] to RGBA8. [transparentIndex] is written with alpha 0. */
    fun toRgba(pixels: ByteArray, transparentIndex: Int = -1): ByteArray {
        val out = ByteArray(pixels.size * 4)
        for (index in pixels.indices) {
            val colour = pixels[index].toInt() and 0xFF
            if (colour == transparentIndex) {
                out[index * 4 + 3] = 0
                continue
            }
            if (colour >= size) {
                throw AssetException("palette index $colour outside $size colours")
            }
            val at = colour * 3
            out[index * 4] = rgb[at]
            out[index * 4 + 1] = rgb[at + 1]
            out[index * 4 + 2] = rgb[at + 2]
            out[index * 4 + 3] = 0xFF.toByte()
        }
        return out
    }
}

internal data class MipTextureHeader(
    val name: String,
    val width: Int,
    val height: Int,
    val offsets: IntArray,
)

internal fun ByteArray.readMipTextureHeader(start: Int, end: Int): MipTextureHeader {
    if (start < 0 || end > size || start > end || end - start < MIP_HEADER_SIZE) {
        throw AssetException("invalid miptex: $start..$end is shorter than a miptex header")
    }

    val reader = BinaryReader(this, start = start, limit = end)
    val name = reader.readBytes(16).readName()
    val width = reader.readInt()
    val height = reader.readInt()
    if (width <= 0 || height <= 0 || width > MAX_TEXTURE_SIDE || height > MAX_TEXTURE_SIDE) {
        throw AssetException("invalid miptex: $name has dimensions $width x $height")
    }

    val offsets = IntArray(4) { reader.readInt() }
    if (offsets.any { it < 0 }) {
        throw AssetException("invalid miptex: $name has a negative mipmap offset")
    }

    return MipTextureHeader(name, width, height, offsets)
}

internal fun ByteArray.readMipTexture(start: Int, end: Int): MipTexture {
    val [name, width, height, offsets] = readMipTextureHeader(start, end)
    if (offsets.all { it == 0 })
        throw AssetException("invalid miptex: $name has no embedded mipmaps")
    if (offsets.any { it == 0 }) throw AssetException("invalid miptex: $name mixes mipmap storage")
    if (offsets.any { it < MIP_HEADER_SIZE }) {
        throw AssetException("invalid miptex: $name has a mipmap offset inside the header")
    }

    val levels =
        IntArray(4) { level ->
            maxOf(width shr level, 1) * maxOf(height shr level, 1)
        }
    for (level in 0 until 4) {
        val levelStart = start.toLong() + offsets[level].toLong()
        val levelEnd = levelStart + levels[level].toLong()
        if (levelStart < start || levelEnd > end) {
            throw AssetException("invalid miptex: $name mipmap level $level is outside the entry")
        }
    }

    val paletteSizeAt = start.toLong() + offsets[3].toLong() + levels[3].toLong()
    if (paletteSizeAt + 2 > end) throw AssetException("invalid miptex: $name has no palette")

    val paletteReader = BinaryReader(this, start = paletteSizeAt.toInt(), limit = end)
    val colours = paletteReader.readUShort()
    if (colours !in 1..MAX_PALETTE_COLOURS) {
        throw AssetException("invalid miptex: $name has $colours palette colours")
    }

    val paletteAt = paletteSizeAt.toInt() + 2
    val paletteEnd = paletteAt.toLong() + colours.toLong() * 3L
    if (paletteEnd > end)
        throw AssetException("invalid miptex: $name has a palette outside the entry")

    val pixels = copyOfRange(start + offsets[0], start + offsets[0] + levels[0])

    return MipTexture(
        name = name,
        width = width,
        height = height,
        indices = pixels,
        palette = Palette(copyOfRange(paletteAt, paletteEnd.toInt())),
    )
}

private fun ByteArray.readName(): String {
    val end = indexOf(0.toByte()).let { if (it == -1) size else it }
    return String(this, 0, end, Charsets.ISO_8859_1)
}
