package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.utils.Disposable
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Spr

private const val HUD_RESOLUTION = "640"

/** Loads `sprites/hud.txt`, weapon sprite lists and `IDSP` sheets from game content. */
internal class Sprites(private val content: GameContent) : Disposable {
    private val lists = HashMap<String, Map<String, Place>>()
    private val listLoaded = HashSet<String>()
    private val sheets = HashMap<String, Spr>()
    private val sheetLoaded = HashSet<String>()
    private val icons = HashMap<String, Icon>()
    private val iconLoaded = HashSet<String>()
    private val textures = ArrayList<Texture>()

    fun icon(
        list: String,
        name: String,
    ): Icon? {
        val key = "$list|$name"
        if (key in iconLoaded) return icons[key]
        iconLoaded.add(key)

        val place = places(list)[name] ?: return null
        val sheet = sheet(place.sheet) ?: return null
        val rgba = added(sheet, place) ?: return null

        val icon =
            Icon(
                texture(place.width, place.height, rgba, Texture.TextureFilter.Linear),
                place.width,
                place.height,
            )
        icons[key] = icon

        return icon
    }

    fun crosshair(
        list: String,
        zoomed: Boolean,
    ): Icon? {
        val key = "cross|$list|$zoomed"
        if (key in iconLoaded) return icons[key]
        iconLoaded.add(key)

        val places = places(list)
        val place =
            if (zoomed) {
                places["zoom"] ?: places["crosshair"] ?: return null
            } else {
                places["crosshair"] ?: return null
            }
        val [sheetName, _, _, width, height] = place
        val sheet = sheet(sheetName) ?: return null
        val rgba = cut(sheet, place) ?: return null
        val icon =
            Icon(
                texture(width, height, rgba, Texture.TextureFilter.Nearest),
                width,
                height,
            )
        icons[key] = icon

        return icon
    }

    override fun dispose() {
        textures.forEach { it.dispose() }
        textures.clear()
    }

    private fun places(list: String): Map<String, Place> {
        if (list in listLoaded) return lists[list] ?: emptyMap()
        listLoaded.add(list)

        val bytes = load(list) ?: return emptyMap()
        val parsed = hudPlaces(bytes.decodeToString())
        lists[list] = parsed

        return parsed
    }

    private fun sheet(name: String): Spr? {
        if (name in sheetLoaded) return sheets[name]
        sheetLoaded.add(name)

        val bytes = load("sprites/$name.spr") ?: return null
        val sprite =
            try {
                Spr(bytes)
            } catch (_: Exception) {
                return null
            }
        sheets[name] = sprite

        return sprite
    }

    private fun load(path: String): ByteArray? {
        val file = content.find(path) ?: return null
        return try {
            content.read(file)
        } catch (_: Exception) {
            null
        }
    }

    private fun texture(
        width: Int,
        height: Int,
        rgba: ByteArray,
        filter: Texture.TextureFilter,
    ): Texture {
        val pixmap = Pixmap(width, height, Pixmap.Format.RGBA8888)
        val buffer = pixmap.pixels
        buffer.clear()

        val rowBytes = width * 4
        for (row in height - 1 downTo 0) {
            buffer.put(rgba, row * rowBytes, rowBytes)
        }

        buffer.flip()
        val texture = Texture(pixmap)
        pixmap.dispose()

        texture.setFilter(filter, filter)
        texture.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge)
        textures.add(texture)

        return texture
    }
}

/** Icon rectangle in a 640-wide sprite list sheet. */
private data class Place(
    val sheet: String,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

/** Uploaded HUD texture with width and height in 640-wide HUD pixels. */
internal data class Icon(val texture: Texture, val width: Int, val height: Int)

private fun hudPlaces(text: String): Map<String, Place> {
    val places = LinkedHashMap<String, Place>()
    for (line in text.lines()) {
        val words = splitWhitespace(line)
        if (words.size != 7 || words[1] != HUD_RESOLUTION) continue

        val x = unsigned(words[3]) ?: continue
        val y = unsigned(words[4]) ?: continue

        val width = unsigned(words[5]) ?: continue
        val height = unsigned(words[6]) ?: continue
        if (width <= 0 || height <= 0) continue

        places[words[0]] = Place(words[2], x, y, width, height)
    }

    return places
}

private fun added(sheet: Spr, place: Place): ByteArray? {
    val [_, placeX, placeY, placeWidth, placeHeight] = place
    val [_, _, width, height, indices, _] = sheet.frames.firstOrNull() ?: return null
    val pixels = ByteArray(placeWidth * placeHeight * 4)

    for (row in 0 until placeHeight) {
        val y = placeY + row
        for (column in 0 until placeWidth) {
            val px = placeX + column
            if (px >= width || y >= height) continue

            val index = indices[y * width + px].toInt() and 0xFF
            val rgb = sheet.palette.rgb(index)
            val red = (rgb ushr 16) and 0xFF
            val green = (rgb ushr 8) and 0xFF
            val blue = rgb and 0xFF
            if (red == 0 && green == 0 && blue == 0) continue

            val at = (row * placeWidth + column) * 4
            pixels[at] = red.toByte()
            pixels[at + 1] = green.toByte()
            pixels[at + 2] = blue.toByte()
            pixels[at + 3] = 0xFF.toByte()
        }
    }

    return pixels
}

private fun cut(
    sheet: Spr,
    place: Place,
): ByteArray? {
    val [_, placeX, placeY, placeWidth, placeHeight] = place
    val [_, _, width, height, indices, _] = sheet.frames.firstOrNull() ?: return null
    val pixels = ByteArray(placeWidth * placeHeight * 4)
    val last = sheet.palette.rgb(sheet.palette.size - 1)

    for (row in 0 until placeHeight) {
        val y = placeY + row
        for (column in 0 until placeWidth) {
            val x = placeX + column
            if (x >= width || y >= height) continue

            val index = indices[y * width + x].toInt() and 0xFF
            val at = (row * placeWidth + column) * 4

            when (sheet.format) {
                Spr.Format.IndexAlpha -> {
                    pixels[at] = ((last ushr 16) and 0xFF).toByte()
                    pixels[at + 1] = ((last ushr 8) and 0xFF).toByte()
                    pixels[at + 2] = (last and 0xFF).toByte()
                    pixels[at + 3] = index.toByte()
                }
                Spr.Format.AlphaTest if index == 255 -> Unit
                else -> {
                    val rgb = sheet.palette.rgb(index)
                    pixels[at] = ((rgb ushr 16) and 0xFF).toByte()
                    pixels[at + 1] = ((rgb ushr 8) and 0xFF).toByte()
                    pixels[at + 2] = (rgb and 0xFF).toByte()
                    pixels[at + 3] = 0xFF.toByte()
                }
            }
        }
    }

    return pixels
}

private fun splitWhitespace(line: String): List<String> {
    val words = ArrayList<String>()
    var index = 0
    while (index < line.length) {
        while (index < line.length && line[index].isWhitespace()) index++
        if (index >= line.length) break

        val start = index
        while (index < line.length && !line[index].isWhitespace()) index++
        words.add(line.substring(start, index))
    }

    return words
}

private fun unsigned(text: String): Int? {
    val value = text.toUIntOrNull() ?: return null
    if (value > Int.MAX_VALUE.toUInt()) return null

    return value.toInt()
}
