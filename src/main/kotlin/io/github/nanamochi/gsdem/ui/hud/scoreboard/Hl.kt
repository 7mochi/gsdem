package io.github.nanamochi.gsdem.ui.hud.scoreboard

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.simulation.state.ScoreboardPlayer
import io.github.nanamochi.gsdem.simulation.state.ScoreboardTeam
import io.github.nanamochi.gsdem.ui.hud.HUD_COLOR
import io.github.nanamochi.gsdem.ui.hud.SPECTATOR_COLOR
import io.github.nanamochi.gsdem.ui.hud.miniTeamColor
import io.github.nanamochi.gsdem.ui.i18n.Localization

private const val TOP = 40f
private const val HEADER_HEIGHT = 15f
private const val UNDER_LINE = 2f
private const val ROW_HEIGHT = 12f
private const val ROW_SIZE = 9.5f
private const val ROW_LEFT = 0.009f
private const val ROW_RIGHT = 0.982f

private const val PANEL_WIDTH = 432f
private const val HEADER_BORDER = 4f
private const val TRACKER_WIDTH = 24f
private const val NAME_WIDTH = 140f
private const val CLASS_WIDTH = 56f
private const val SCORE_WIDTH = 40f
private const val DEATHS_WIDTH = 46f
private const val LATENCY_WIDTH = 46f

/** Half-Life's VGUI scoreboard */
internal open class Hl(
    white: Texture,
    localization: Localization,
    scaleFactor: Float = 1f,
) : Scoreboard(white, localization, scaleFactor) {
    protected open val borderColor: Color = Color(60f / 255f, 60f / 255f, 60f / 255f, 128f / 255f)
    protected open val nameLeft: Float = (HEADER_BORDER + TRACKER_WIDTH) / PANEL_WIDTH
    protected open val namesEnd: Float = (HEADER_BORDER + TRACKER_WIDTH + NAME_WIDTH) / PANEL_WIDTH
    protected open val steamIdEnd: Float =
        (HEADER_BORDER + TRACKER_WIDTH + NAME_WIDTH + CLASS_WIDTH) / PANEL_WIDTH
    protected open val steamIdWidth: Float = CLASS_WIDTH / PANEL_WIDTH
    protected open val scoreEnd: Float =
        (HEADER_BORDER + TRACKER_WIDTH + NAME_WIDTH + CLASS_WIDTH + SCORE_WIDTH) / PANEL_WIDTH
    protected open val deathsEnd: Float = scoreEnd + DEATHS_WIDTH / PANEL_WIDTH
    protected open val latencyEnd: Float = deathsEnd + LATENCY_WIDTH / PANEL_WIDTH
    protected open val steamIdHeadingKey: String? = null

    override fun drawScoreboard(
        batch: SpriteBatch,
        font: BitmapFont,
    ) {
        val scale = hudScale
        if (scale <= 0f) return

        val width = stage.viewport.worldWidth
        val height = stage.viewport.worldHeight
        val panelX = width * 104f / 640f
        val panelTop = TOP * scale
        val panelWidth = width - panelX * 2f
        val panelHeight = height - TOP * 2f * scale
        if (panelWidth <= 0f || panelHeight <= 0f) return

        val markup = font.data.markupEnabled
        font.data.markupEnabled = false
        try {
            rect(
                batch,
                panelX,
                panelTop,
                panelWidth,
                panelHeight,
                Color(0f, 0f, 0f, 96f / 255f),
            )
            rect(batch, panelX, panelTop, panelWidth, 1f, borderColor)
            rect(batch, panelX, panelTop + panelHeight - 1f, panelWidth, 1f, borderColor)
            rect(batch, panelX, panelTop, 1f, panelHeight, borderColor)
            rect(batch, panelX + panelWidth - 1f, panelTop, 1f, panelHeight, borderColor)

            drawText(
                batch,
                font,
                state.server,
                HUD_COLOR,
                8f,
                panelX + panelWidth * ((TRACKER_WIDTH + 3f) / PANEL_WIDTH),
                panelTop + 14f * scale,
            )

            val headings =
                listOfNotNull(
                    steamIdHeadingKey?.let { localization[it] to steamIdEnd },
                    localization["scoreboard.score"] to scoreEnd,
                    localization["scoreboard.deaths"] to deathsEnd,
                    localization["scoreboard.latency"] to latencyEnd,
                )
            for ([heading, end] in headings) {
                drawText(
                    batch,
                    font,
                    heading,
                    HUD_COLOR,
                    6f,
                    panelX + panelWidth * end,
                    panelTop + 25f * scale,
                    align = Align.right,
                )
            }

            var top = panelTop + 34f * scale
            for (team in state.teams) {
                val color = team.teamNumber.miniTeamColor()
                if (team.name != null) {
                    top =
                        drawTeamLine(
                            batch,
                            font,
                            panelX = panelX,
                            panelWidth = panelWidth,
                            scale = scale,
                            top = top,
                            name = team.name,
                            team = team,
                            color = color,
                        )
                }
                for (player in team.players) {
                    drawPlayer(
                        batch,
                        font,
                        panelX = panelX,
                        panelWidth = panelWidth,
                        scale = scale,
                        top = top,
                        player = player,
                        color = color,
                    )
                    top += ROW_HEIGHT * scale
                }
                top += 15f * scale
            }

            if (state.spectators.isNotEmpty()) {
                val middle = top + HEADER_HEIGHT * scale / 2f
                drawText(
                    batch,
                    font,
                    localization["scoreboard.spectators"],
                    SPECTATOR_COLOR,
                    ROW_SIZE,
                    panelX + panelWidth * nameLeft,
                    middle,
                )
                top += HEADER_HEIGHT * scale
                rect(
                    batch,
                    panelX + panelWidth * ROW_LEFT,
                    top,
                    panelWidth * (ROW_RIGHT - ROW_LEFT),
                    1f,
                    Color(SPECTATOR_COLOR.r, SPECTATOR_COLOR.g, SPECTATOR_COLOR.b, 0.6f),
                )
                top += UNDER_LINE * scale
                for (spectator in state.spectators) {
                    drawPlayer(
                        batch,
                        font,
                        panelX = panelX,
                        panelWidth = panelWidth,
                        scale = scale,
                        top = top,
                        player = spectator,
                        color = SPECTATOR_COLOR,
                    )
                    top += ROW_HEIGHT * scale
                }
            }
        } finally {
            font.data.markupEnabled = markup
        }
    }

    protected open fun drawTeamLine(
        batch: SpriteBatch,
        font: BitmapFont,
        panelX: Float,
        panelWidth: Float,
        scale: Float,
        top: Float,
        name: String,
        team: ScoreboardTeam,
        color: Color,
    ): Float {
        val height = HEADER_HEIGHT * scale
        val middle = top + height / 2f
        val nameX = panelX + panelWidth * nameLeft
        val nameWidth =
            drawText(
                batch,
                font,
                name,
                color,
                ROW_SIZE,
                nameX,
                middle,
                maxWidth = panelX + panelWidth * namesEnd - nameX,
            )
        val count = localization.format("scoreboard.players", team.players.size)
        drawText(
            batch,
            font,
            count,
            color,
            5.5f,
            nameX + nameWidth + 4f * scale,
            middle + ROW_SIZE * scale * 0.3f,
        )

        val ping = average(team.players.mapNotNull { it.ping })
        val loss = average(team.players.mapNotNull { it.loss })
        drawText(
            batch,
            font,
            team.frags.toString(),
            color,
            ROW_SIZE,
            panelX + panelWidth * scoreEnd,
            middle,
            align = Align.right,
            maxWidth = panelWidth * SCORE_WIDTH / PANEL_WIDTH,
        )
        drawText(
            batch,
            font,
            team.deaths.toString(),
            color,
            ROW_SIZE,
            panelX + panelWidth * deathsEnd,
            middle,
            align = Align.right,
            maxWidth = panelWidth * DEATHS_WIDTH / PANEL_WIDTH,
        )
        drawText(
            batch,
            font,
            latencyText(ping, loss),
            color,
            ROW_SIZE,
            panelX + panelWidth * latencyEnd,
            middle,
            align = Align.right,
            maxWidth = panelWidth * LATENCY_WIDTH / PANEL_WIDTH,
        )

        val bottom = top + height
        rect(
            batch,
            panelX + panelWidth * ROW_LEFT,
            bottom,
            panelWidth * (ROW_RIGHT - ROW_LEFT),
            1f,
            Color(color.r, color.g, color.b, 200f / 255f),
        )

        return bottom + UNDER_LINE * scale
    }

    protected open fun drawPlayer(
        batch: SpriteBatch,
        font: BitmapFont,
        panelX: Float,
        panelWidth: Float,
        scale: Float,
        top: Float,
        player: ScoreboardPlayer,
        color: Color,
    ) {
        val height = ROW_HEIGHT * scale
        if (player.recorder) {
            rect(
                batch,
                panelX + panelWidth * ROW_LEFT,
                top,
                panelWidth * (ROW_RIGHT - ROW_LEFT),
                height,
                Color(110f / 255f, 130f / 255f, 150f / 255f, 120f / 255f),
            )
        }

        val middle = top + height / 2f
        val nameX = panelX + panelWidth * nameLeft
        drawText(
            batch,
            font,
            playerName(player.name),
            color,
            ROW_SIZE,
            nameX,
            middle,
            maxWidth = panelX + panelWidth * namesEnd - nameX,
        )

        val id = playerId(player)
        if (id != null) {
            drawText(
                batch,
                font,
                id,
                color,
                ROW_SIZE,
                panelX + panelWidth * steamIdEnd,
                middle,
                align = Align.right,
                maxWidth = panelWidth * steamIdWidth,
            )
        }

        drawText(
            batch,
            font,
            player.frags.toString(),
            color,
            ROW_SIZE,
            panelX + panelWidth * scoreEnd,
            middle,
            align = Align.right,
            maxWidth = panelWidth * SCORE_WIDTH / PANEL_WIDTH,
        )
        drawText(
            batch,
            font,
            player.deaths.toString(),
            color,
            ROW_SIZE,
            panelX + panelWidth * deathsEnd,
            middle,
            align = Align.right,
            maxWidth = panelWidth * DEATHS_WIDTH / PANEL_WIDTH,
        )
        drawText(
            batch,
            font,
            latencyText(player.ping, player.loss),
            color,
            ROW_SIZE,
            panelX + panelWidth * latencyEnd,
            middle,
            align = Align.right,
            maxWidth = panelWidth * LATENCY_WIDTH / PANEL_WIDTH,
        )
    }

    protected open fun playerName(name: String): String = name

    protected open fun playerId(player: ScoreboardPlayer): String? = null

    protected open fun latencyText(
        ping: Long?,
        loss: Long?,
    ): String = ping?.toString().orEmpty()

    protected fun average(values: List<Long>): Long? =
        if (values.isEmpty()) null else values.sum() / values.size
}
