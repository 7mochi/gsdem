package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Color
import kotlin.math.roundToInt

internal val HUD_COLOR = Color(255f / 255f, 160f / 255f, 0f, 1f)
internal val TEXT_COLOR = Color(255f / 255f, 180f / 255f, 30f / 255f, 1f)
internal val HURT_COLOR = Color(250f / 255f, 0f, 0f, 1f)
internal val KILL_ICON_COLOR = Color(255f / 255f, 80f / 255f, 0f, 1f)
internal val TEAMKILL_ICON_COLOR = Color(10f / 255f, 240f / 255f, 10f / 255f, 1f)
internal val SPECTATOR_COLOR = Color(100f / 255f, 100f / 255f, 100f / 255f, 1f)

internal val TAG_COLORS =
    listOf(
        Color(1f, 0f, 0f, 1f),
        Color(0f, 1f, 0f, 1f),
        Color(1f, 1f, 0f, 1f),
        Color(0f, 0f, 1f, 1f),
        Color(0f, 1f, 1f, 1f),
        Color(1f, 0f, 1f, 1f),
        Color(136f / 255f, 136f / 255f, 136f / 255f, 1f),
        Color(1f, 1f, 1f, 1f),
    )

internal fun Color.scaled(brightness: Float): Color {
    val factor = brightness.coerceIn(0f, 255f) / 255f
    fun scale(channel: Float): Float =
        (channel * factor * 255f).roundToInt().coerceIn(0, 255) / 255f

    return Color(scale(r), scale(g), scale(b), 1f)
}

internal fun String?.teamColor(): Color =
    when (this?.trim()?.lowercase().orEmpty()) {
        "blue" -> Color(153f / 255f, 204f / 255f, 1f, 1f)
        "red" -> Color(1f, 64f / 255f, 64f / 255f, 1f)
        "" -> Color(1f, 179f / 255f, 0f, 1f)
        else -> Color(204f / 255f, 204f / 255f, 204f / 255f, 1f)
    }

internal fun Color.dimmed(): Color {
    fun scale(channel: Float): Float = ((channel * 255f).roundToInt() * 135 / 255) / 255f

    return Color(scale(r), scale(g), scale(b), 1f)
}

private val MINI_TEAM_COLORS =
    listOf(
        Color(1f, 170f / 255f, 0f, 1f),
        Color(125f / 255f, 165f / 255f, 210f / 255f, 1f),
        Color(200f / 255f, 90f / 255f, 70f / 255f, 1f),
        Color(225f / 255f, 205f / 255f, 45f / 255f, 1f),
        Color(145f / 255f, 215f / 255f, 140f / 255f, 1f),
    )

internal fun Int.miniTeamColor(): Color =
    MINI_TEAM_COLORS[Math.floorMod(this, MINI_TEAM_COLORS.size)]
