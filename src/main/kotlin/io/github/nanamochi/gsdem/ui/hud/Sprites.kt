package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.utils.Disposable
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Spr

private const val HUD_RESOLUTION = "640"

/** Loads `sprites/hud.txt`, weapon sprite lists and `IDSP` sheets from game content. */
internal class Sprites(private val content: GameContent) : Disposable {
    private var disposed = false
    private val lists = HashMap<String, Map<String, Place>>()
    private val sheets = HashMap<String, Spr?>()
    private val icons = HashMap<String, Icon?>()
    private val textures = ArrayList<Texture>()

    fun icon(
        list: String,
        name: String,
    ): Icon? {
        val key = "$list|$name"
        if (icons.containsKey(key)) return icons[key]

        val place = places(list)[name]
        val sheet = place?.let { sheet(it.sheet) }
        val rgba = if (place != null && sheet != null) sheet.added(place) else null
        val icon =
            if (place != null && rgba != null) {
                Icon(
                    texture(place.width, place.height, rgba, Texture.TextureFilter.Linear),
                    place.width,
                    place.height,
                )
            } else {
                null
            }
        icons[key] = icon

        return icon
    }

    fun crosshair(
        list: String,
        zoomed: Boolean,
    ): Icon? {
        val key = "cross|$list|$zoomed"
        if (icons.containsKey(key)) return icons[key]

        val places = places(list)
        val place =
            if (zoomed) {
                places["zoom"] ?: places["crosshair"]
            } else {
                places["crosshair"]
            }
        val sheet = place?.let { sheet(it.sheet) }
        val rgba = if (place != null && sheet != null) sheet.cut(place) else null
        val icon =
            if (place != null && rgba != null) {
                Icon(
                    texture(place.width, place.height, rgba, Texture.TextureFilter.Nearest),
                    place.width,
                    place.height,
                )
            } else {
                null
            }
        icons[key] = icon

        return icon
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        textures.forEach { it.dispose() }
        textures.clear()
    }

    private fun places(list: String): Map<String, Place> {
        if (lists.containsKey(list)) return lists[list] ?: emptyMap()

        val bytes = load(list)
        val parsed = bytes?.decodeToString()?.hudPlaces() ?: emptyMap()
        lists[list] = parsed

        return parsed
    }

    private fun sheet(name: String): Spr? {
        if (sheets.containsKey(name)) return sheets[name]

        val bytes = load("sprites/$name.spr")
        val sprite =
            if (bytes != null) {
                try {
                    Spr(bytes)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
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

        buffer.put(rgba)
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

private fun String.hudPlaces(): Map<String, Place> {
    val places = LinkedHashMap<String, Place>()
    for (line in lines()) {
        val words = line.splitWhitespace()
        if (words.size != 7 || words[1] != HUD_RESOLUTION) continue

        val x = words[3].unsigned() ?: continue
        val y = words[4].unsigned() ?: continue

        val width = words[5].unsigned() ?: continue
        val height = words[6].unsigned() ?: continue
        if (width <= 0 || height <= 0) continue

        places[words[0]] = Place(words[2], x, y, width, height)
    }

    return places
}

private fun Spr.added(place: Place): ByteArray? {
    (val placeX = x, val placeY = y, val placeWidth = width, val placeHeight = height) = place
    (val width, val height, val indices) = frames.firstOrNull() ?: return null
    val pixels = ByteArray(placeWidth * placeHeight * 4)

    for (row in 0 until placeHeight) {
        val y = placeY + row
        for (column in 0 until placeWidth) {
            val px = placeX + column
            if (px >= width || y >= height) continue

            val index = indices[y * width + px].toInt() and 0xFF
            val rgb = palette.rgb(index)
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

private fun Spr.cut(place: Place): ByteArray? {
    (val placeX = x, val placeY = y, val placeWidth = width, val placeHeight = height) = place
    (val width, val height, val indices) = frames.firstOrNull() ?: return null
    val pixels = ByteArray(placeWidth * placeHeight * 4)
    val last = palette.rgb(palette.size - 1)

    for (row in 0 until placeHeight) {
        val y = placeY + row
        for (column in 0 until placeWidth) {
            val x = placeX + column
            if (x >= width || y >= height) continue

            val index = indices[y * width + x].toInt() and 0xFF
            val at = (row * placeWidth + column) * 4

            when (format) {
                Spr.Format.IndexAlpha -> {
                    pixels[at] = ((last ushr 16) and 0xFF).toByte()
                    pixels[at + 1] = ((last ushr 8) and 0xFF).toByte()
                    pixels[at + 2] = (last and 0xFF).toByte()
                    pixels[at + 3] = index.toByte()
                }
                Spr.Format.AlphaTest if index == 255 -> Unit
                else -> {
                    val rgb = palette.rgb(index)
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

private fun String.splitWhitespace(): List<String> {
    val words = ArrayList<String>()
    var index = 0
    while (index < length) {
        while (index < length && this[index].isWhitespace()) index++
        if (index >= length) break

        val start = index
        while (index < length && !this[index].isWhitespace()) index++
        words.add(substring(start, index))
    }

    return words
}

private fun String.unsigned(): Int? {
    val value = toUIntOrNull() ?: return null
    if (value > Int.MAX_VALUE.toUInt()) return null

    return value.toInt()
}
