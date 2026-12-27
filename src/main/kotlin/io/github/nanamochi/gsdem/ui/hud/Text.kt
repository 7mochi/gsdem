package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.simulation.state.PlayerInfo
import kotlin.math.roundToInt

internal const val HUD_TEXT_SIZE = 13f

internal fun hudLabel(
    font: BitmapFont,
    text: String,
    color: Color,
    rows: Float,
    scale: Float = 1f,
): Label =
    Label(text, Label.LabelStyle(font, color)).apply {
        setFontScale(rows / HUD_TEXT_SIZE * scale)
        setAlignment(Align.left)
    }

internal fun hudTextWidth(
    font: BitmapFont,
    text: String,
    rows: Float = HUD_TEXT_SIZE,
    scale: Float = 1f,
): Float = GlyphLayout(font, text).width * (rows / HUD_TEXT_SIZE) * scale

internal data class TextPart(val text: String, val color: Color)

internal fun String.colorize(base: Color, tags: Boolean): List<TextPart> {
    if (!tags) return if (isEmpty()) emptyList() else listOf(TextPart(this, base))

    val parts = ArrayList<TextPart>()
    val part = StringBuilder()

    var color = base
    var index = 0
    while (index < length) {
        val current = this[index]
        val digit =
            if (current == '^' && index + 1 < length) {
                val next = this[index + 1]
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

internal fun String.colorizeWithName(
    base: Color,
    name: String?,
    nameColor: Color,
    tags: Boolean,
): List<TextPart> {
    if (name.isNullOrEmpty()) return colorize(base, tags)

    val at = indexOf(name)
    if (at < 0) return colorize(base, tags)

    val parts = ArrayList<TextPart>()
    parts.addAll(substring(0, at).colorize(base, tags))
    parts.addAll(substring(at, at + name.length).colorize(nameColor, tags))
    parts.addAll(substring(at + name.length).colorize(base, tags))

    return parts
}

internal fun List<TextPart>.toColorizedString(): String {
    val out = StringBuilder()
    for ([text, color] in this) {
        out.append("[#").append(color.hex()).append(']')
        out.append(text.replace("[", "[["))
        out.append("[]")
    }

    return out.toString()
}

internal fun List<TextPart>.plain(): String = joinToString("") { it.text }

private fun Color.hex(): String =
    String.format(
        "%02x%02x%02x",
        (r * 255f).roundToInt().coerceIn(0, 255),
        (g * 255f).roundToInt().coerceIn(0, 255),
        (b * 255f).roundToInt().coerceIn(0, 255),
    )

internal fun PlayerInfo?.nameAndTeam(): Pair<String?, String?> {
    if (this == null) return null to null

    val [_, _, name, _, _, _, team, _] = this
    return name to team
}

internal fun Float.isFresh(serverTime: Float, seconds: Float): Boolean {
    if (serverTime <= 0f) return true

    val age = serverTime - this
    return age >= -0.05f && age <= seconds
}
