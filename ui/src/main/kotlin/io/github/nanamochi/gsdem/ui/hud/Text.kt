package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Color

internal data class TextPart(val text: String, val color: Color)

internal fun colorize(
    text: String,
    base: Color,
    tags: Boolean,
): List<TextPart> {
    if (!tags) return if (text.isEmpty()) emptyList() else listOf(TextPart(text, base))

    val parts = ArrayList<TextPart>()
    val part = StringBuilder()

    var color = base
    var index = 0
    while (index < text.length) {
        val current = text[index]
        val digit =
            if (current == '^' && index + 1 < text.length) {
                val next = text[index + 1]
                if (next in '0'..'9') next - '0' else null
            } else {
                null
            }

        if (digit == null) {
            part.append(current)
            index += 1
            continue
        }

        index += 2
        if (part.isNotEmpty()) parts.add(TextPart(part.toString(), color))
        part.setLength(0)

        color = if (digit in 1..8) TAG_COLORS[digit - 1] else base
    }

    if (part.isNotEmpty()) parts.add(TextPart(part.toString(), color))

    return parts
}

internal fun colorizeWithName(
    text: String,
    base: Color,
    name: String?,
    nameColor: Color,
    tags: Boolean,
): List<TextPart> {
    if (name.isNullOrEmpty()) return colorize(text, base, tags)

    val at = text.indexOf(name)
    if (at < 0) return colorize(text, base, tags)

    val parts = ArrayList<TextPart>()
    parts.addAll(colorize(text.substring(0, at), base, tags))
    parts.addAll(colorize(text.substring(at, at + name.length), nameColor, tags))
    parts.addAll(colorize(text.substring(at + name.length), base, tags))

    return parts
}

internal fun markup(parts: List<TextPart>): String {
    val out = StringBuilder()
    for ([text, color] in parts) {
        out.append("[#").append(hex(color)).append(']')
        out.append(text.replace("[", "[["))
        out.append("[]")
    }

    return out.toString()
}

internal fun plain(parts: List<TextPart>): String = parts.joinToString("") { it.text }

private fun hex(color: Color): String =
    String.format(
        "%02x%02x%02x",
        (color.r * 255f).toInt(),
        (color.g * 255f).toInt(),
        (color.b * 255f).toInt(),
    )
