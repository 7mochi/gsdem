package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Texture
import io.github.nanamochi.gsdem.dem.demo.types.Header
import io.github.nanamochi.gsdem.ui.hud.scoreboard.MiniScoreboard
import io.github.nanamochi.gsdem.ui.hud.scoreboard.Scoreboard
import io.github.nanamochi.gsdem.ui.hud.scoreboard.ScoreboardStyle
import io.github.nanamochi.gsdem.ui.hud.widget.AgHudDisplay
import io.github.nanamochi.gsdem.ui.i18n.Localization

internal abstract class HudProfile(val scoreboardStyle: ScoreboardStyle) {
    open val colorTags: Boolean = false

    open fun createScoreboard(
        white: Texture,
        localization: Localization,
        scaleFactor: Float = 1f,
    ): Scoreboard = Scoreboard.create(scoreboardStyle, white, localization, scaleFactor)

    open fun createMiniScoreboard(
        white: Texture,
        scaleFactor: Float = 1f,
    ): MiniScoreboard? = null

    open fun createAgHudDisplay(
        sprites: Sprites,
        scaleFactor: Float = 1f,
    ): AgHudDisplay? = null

    companion object {
        fun from(
            header: Header,
            style: ScoreboardStyle = ScoreboardStyle.Auto,
        ): HudProfile {
            val game = header.gameDirectory.trim().lowercase()
            // Older AG demos use "aghl" instead of "ag"
            val ag = game == "ag" || game == "aghl"
            val resolved =
                when (style) {
                    ScoreboardStyle.Auto -> if (ag) ScoreboardStyle.Ag else ScoreboardStyle.Hl
                    else -> style
                }
            return when {
                ag -> AgProfile(resolved)
                game == "valve" -> HlProfile(resolved)
                else -> DefaultProfile(resolved)
            }
        }
    }
}

internal open class HlProfile(scoreboardStyle: ScoreboardStyle) : HudProfile(scoreboardStyle) {
    override val colorTags: Boolean = true
}

internal class AgProfile(scoreboardStyle: ScoreboardStyle) : HlProfile(scoreboardStyle) {
    override fun createMiniScoreboard(
        white: Texture,
        scaleFactor: Float,
    ): MiniScoreboard = MiniScoreboard(white, scaleFactor)

    override fun createAgHudDisplay(
        sprites: Sprites,
        scaleFactor: Float,
    ): AgHudDisplay = AgHudDisplay(sprites, colorTags, scaleFactor)
}

internal class DefaultProfile(scoreboardStyle: ScoreboardStyle) : HudProfile(scoreboardStyle)
