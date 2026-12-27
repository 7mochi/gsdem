package io.github.nanamochi.gsdem.ui.hud.scoreboard

import com.badlogic.gdx.graphics.Texture
import io.github.nanamochi.gsdem.simulation.state.ScoreboardPlayer
import io.github.nanamochi.gsdem.ui.i18n.Localization

/** AG's VGUI scoreboard */
internal class Ag(
    white: Texture,
    localization: Localization,
    colorTags: Boolean,
    scaleFactor: Float = 1f,
) : Hl(white, localization, colorTags, scaleFactor) {
    override fun playerId(player: ScoreboardPlayer): String? =
        if (player.bot) {
            localization["scoreboard.bot"]
        } else {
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
