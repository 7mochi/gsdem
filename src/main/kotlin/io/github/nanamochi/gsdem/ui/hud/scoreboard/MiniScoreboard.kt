package io.github.nanamochi.gsdem.ui.hud.scoreboard

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.simulation.state.ScoreRow
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_HEIGHT
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_WIDTH
import io.github.nanamochi.gsdem.ui.hud.HUD_TEXT_SIZE
import io.github.nanamochi.gsdem.ui.hud.colorize
import io.github.nanamochi.gsdem.ui.hud.dimmed
import io.github.nanamochi.gsdem.ui.hud.hudLabel
import io.github.nanamochi.gsdem.ui.hud.hudTextWidth
import io.github.nanamochi.gsdem.ui.hud.miniTeamColor
import io.github.nanamochi.gsdem.ui.hud.toColorizedString
import kotlin.math.max
import kotlin.math.min

private const val MINI_LEFT = 20f
private const val MINI_TOP = 50f
private const val MINI_ROW_HEIGHT = 16f
private const val MINI_PADDING = 10f
private const val MINI_GAP = 10f

internal class MiniScoreboard(
    private val white: Texture,
    private val scaleFactor: Float = 1f,
) : Table() {
    private var font: BitmapFont? = null
    private var rows: List<ScoreRow> = emptyList()

    private val hudScale: Float
        get() =
            min(
                stage.viewport.worldWidth / HUD_SCREEN_WIDTH,
                stage.viewport.worldHeight / HUD_SCREEN_HEIGHT,
            ) * scaleFactor

    private val fontScaleRatio: Float
        get() = hudScale / (stage.viewport.worldHeight / HUD_SCREEN_HEIGHT * max(1f, scaleFactor))

    init {
        setFillParent(true)
    }

    fun invalidate(font: BitmapFont) {
        this.font = font
        rows = emptyList()
        clearChildren()
    }

    fun update(rows: List<ScoreRow>) {
        val shown = rows.take(4)
        if (shown == this.rows) return

        this.rows = shown
        val labelFont = font ?: return

        clearChildren()
        if (shown.isEmpty()) return

        val fragsText = shown.map { it.frags.toString() }
        val maxFrags = fragsText.maxOf { hudTextWidth(labelFont, it, scale = fontScaleRatio) }
        val maxName: Float = shown.maxOf { (val name, val teamNumber) ->
            name.colorize(teamNumber.miniTeamColor(), true).fold(0f) { total, part ->
                total + hudTextWidth(labelFont, part.text, scale = fontScaleRatio)
            }
        }

        val heightPx = MINI_ROW_HEIGHT * hudScale
        val gapPx = MINI_GAP * hudScale
        val padPx = MINI_PADDING * hudScale
        val rowWidth = padPx * 2f + gapPx + maxFrags + maxName

        top().left()
        padLeft(MINI_LEFT * hudScale)
        padTop(MINI_TOP * hudScale)

        shown.forEachIndexed { index, (val scoreName = name, val teamNumber) ->
            val dim = teamNumber.miniTeamColor().dimmed()
            val row = Table()
            val frags = hudLabel(labelFont, fragsText[index], dim, HUD_TEXT_SIZE, fontScaleRatio)
            frags.setAlignment(Align.right)
            val nameLabel =
                hudLabel(
                    labelFont,
                    scoreName.colorize(dim, true).toColorizedString(),
                    Color.WHITE,
                    HUD_TEXT_SIZE,
                    fontScaleRatio,
                )

            row.add(frags).width(maxFrags).right().padLeft(padPx).padRight(padPx)
            row.add(nameLabel).width(maxName).left().padRight(padPx)
            add(row).width(rowWidth).height(heightPx).row()
        }
    }

    override fun draw(
        batch: Batch,
        parentAlpha: Float,
    ) {
        val labelFont = font ?: return
        val spriteBatch = batch as? SpriteBatch ?: return

        drawBackgrounds(spriteBatch, labelFont)
        super.draw(batch, parentAlpha)
    }

    private fun drawBackgrounds(
        batch: SpriteBatch,
        labelFont: BitmapFont,
    ) {
        if (rows.isEmpty()) return

        val maxFrags = rows.maxOf {
            hudTextWidth(labelFont, it.frags.toString(), scale = fontScaleRatio)
        }
        val maxName: Float = rows.maxOf { (val name, val teamNumber) ->
            name.colorize(teamNumber.miniTeamColor(), true).fold(0f) { total, part ->
                total + hudTextWidth(labelFont, part.text, scale = fontScaleRatio)
            }
        }

        val heightPx = MINI_ROW_HEIGHT * hudScale
        val rowWidth = (MINI_PADDING * 2f + MINI_GAP) * hudScale + maxFrags + maxName
        val left = MINI_LEFT * hudScale
        val top = MINI_TOP * hudScale

        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        rows.forEachIndexed { index, row ->
            val color = row.teamNumber.miniTeamColor()
            batch.setColor(color.r, color.g, color.b, 20f / 255f)
            batch.draw(
                white,
                left,
                stage.viewport.worldHeight - top - (index + 1) * heightPx,
                rowWidth,
                heightPx,
            )
        }
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
        batch.setColor(Color.WHITE)
    }
}
