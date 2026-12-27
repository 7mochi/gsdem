package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.simulation.state.PlayerInfo

private const val SCOREBOARD_SIDE = 104f
private const val SCOREBOARD_TOP = 40f
private const val SCOREBOARD_WIDTH = 640f

internal class Scoreboard(
    private val white: Texture,
    private val halfLifeOrAg: Boolean,
    private val scaleFactor: Float = 1f,
) : Table() {
    private var font: BitmapFont? = null
    private var scoreboardPlayers: List<PlayerInfo>? = null

    private val hudScale: Float
        get() = stage.viewport.worldHeight / HUD_SCREEN_HEIGHT * scaleFactor

    private val screenWidth: Float
        get() = stage.viewport.worldWidth

    init {
        setFillParent(true)
    }

    fun invalidate(font: BitmapFont) {
        this.font = font
        scoreboardPlayers = null
    }

    fun update(
        map: String?,
        players: List<PlayerInfo>,
    ) {
        val show = Gdx.input.isKeyPressed(Input.Keys.TAB)
        isVisible = show
        if (!show) {
            scoreboardPlayers = null
            return
        }

        if (players == scoreboardPlayers && children.size > 0) return
        scoreboardPlayers = players
        val labelFont = font ?: return
        clearChildren()

        val side = screenWidth * SCOREBOARD_SIDE / SCOREBOARD_WIDTH
        val top = SCOREBOARD_TOP * hudScale
        padLeft(side).padRight(side).padTop(top).padBottom(top)
        val panelWidth = screenWidth - side * 2f
        val panel = Table()
        panel.setBackground(
            TextureRegionDrawable(TextureRegion(white)).tint(Color(0f, 0f, 0f, 140f / 255f))
        )
        panel.pad(12f * hudScale)
        add(panel).grow()

        val title =
            hudLabel(
                labelFont,
                (map ?: "SCOREBOARD").colorize(HUD_COLOR, halfLifeOrAg).toColorizedString(),
                Color.WHITE,
                8f,
            )
        panel.add(title).colspan(5).left().row()

        val headings = listOf("PLAYER", "TEAM", "FRAGS", "DEATHS")
        panel.add(hudLabel(labelFont, "", HUD_COLOR, 6f)).width(panelWidth * 0.05f)
        for ([index, heading] in headings.withIndex()) {
            val cell = hudLabel(labelFont, heading, HUD_COLOR, 6f)
            if (index >= 2) cell.setAlignment(Align.right)
            val share =
                when (index) {
                    0 -> 0.42f
                    1 -> 0.20f
                    2 -> 0.14f
                    3 -> 0.14f
                    else -> 0.05f
                }
            panel.add(cell).width(panelWidth * share).right().padRight(6f * hudScale)
        }
        panel.row()

        val shown =
            players
                .filter { it.name.isNotEmpty() }
                .sortedWith(
                    compareByDescending<PlayerInfo> { it.frags }
                        .thenBy { it.deaths }
                        .thenBy { it.name }
                )
        shown.forEachIndexed { index, [_, _, playerName, _, fragsCount, deathsCount, teamName, _] ->
            val color = teamName.teamColor().dimmed()
            panel
                .add(hudLabel(labelFont, (index + 1).toString(), color, 9.5f))
                .width(panelWidth * 0.05f)

            val nameLabel =
                hudLabel(
                    labelFont,
                    playerName.colorize(color, halfLifeOrAg).toColorizedString(),
                    Color.WHITE,
                    9.5f,
                )
            panel.add(nameLabel).width(panelWidth * 0.42f).left().padRight(6f * hudScale)
            val teamLabel =
                hudLabel(
                    labelFont,
                    (teamName ?: "").colorize(color, halfLifeOrAg).plain(),
                    color,
                    9.5f,
                )
            panel.add(teamLabel).width(panelWidth * 0.20f).left().padRight(6f * hudScale)
            val fragsLabel = hudLabel(labelFont, fragsCount.toString(), color, 9.5f)
            fragsLabel.setAlignment(Align.right)
            panel.add(fragsLabel).width(panelWidth * 0.14f).right().padRight(6f * hudScale)
            val deathsLabel = hudLabel(labelFont, deathsCount.toString(), color, 9.5f)
            deathsLabel.setAlignment(Align.right)
            panel.add(deathsLabel).width(panelWidth * 0.14f).right()

            panel.row()
        }
    }
}
