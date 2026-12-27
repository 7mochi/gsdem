package io.github.nanamochi.gsdem.ui.hud.scoreboard

import com.badlogic.gdx.graphics.Texture
import io.github.nanamochi.gsdem.simulation.state.ScoreboardPlayer
import io.github.nanamochi.gsdem.ui.i18n.Localization

private const val PANEL_WIDTH = 432f
private const val HEADER_BORDER = 4f
private const val TRACKER_WIDTH = 24f
private const val NAME_WIDTH = 136f
private const val STEAM_ID_WIDTH = 60f

/** OpenAG's VGUI scoreboard */
internal class Ag(
    white: Texture,
    localization: Localization,
    scaleFactor: Float = 1f,
) : Hl(white, localization, scaleFactor) {
    override val namesEnd: Float = (HEADER_BORDER + TRACKER_WIDTH + NAME_WIDTH) / PANEL_WIDTH
    override val steamIdWidth: Float = STEAM_ID_WIDTH / PANEL_WIDTH
    override val steamIdHeadingKey: String = "scoreboard.steamId"

    override fun playerName(name: String): String {
        val result = StringBuilder(name.length)
        var index = 0
        while (index < name.length) {
            if (name[index] == '^' && index + 1 < name.length && name[index + 1] in '0'..'9') {
                index += 2
            } else {
                result.append(name[index])
                index++
            }
        }

        return result.toString()
    }

    override fun playerId(player: ScoreboardPlayer): String? =
        when {
            player.hltv -> localization["scoreboard.hltv"]
            player.bot -> localization["scoreboard.bot"]
            else ->
                player.steamId?.let { id ->
                    val account = id - 76_561_197_960_265_728L
                    "0:${account and 1L}:${account ushr 1}"
                }
        }

    override fun latencyText(
        ping: Long?,
        loss: Long?,
    ): String = if (ping != null && loss != null) "$ping/$loss" else ""
}
