package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.simulation.state.ScoreRow

private const val MINI_LEFT = 20f
private const val MINI_TOP = 50f
private const val MINI_ROW_HEIGHT = 16f
private const val MINI_PADDING = 10f
private const val MINI_GAP = 10f
private const val MINI_BACKGROUND_ALPHA = 12f
private const val MINI_ROWS = 4

internal class MiniScoreboard(
    private val white: Texture,
    private val halfLifeOrAg: Boolean,
    private val scaleFactor: Float = 1f,
) : Table() {
    private var font: BitmapFont? = null
    private var rows: List<ScoreRow> = emptyList()

    private val hudScale: Float
        get() = stage.viewport.worldHeight / HUD_SCREEN_HEIGHT * scaleFactor

    private val screenHeight: Float
        get() = stage.viewport.worldHeight

    init {
        setFillParent(true)
    }

    fun invalidate(font: BitmapFont) {
        this.font = font
        rows = emptyList()
        clearChildren()
    }

    fun update(rows: List<ScoreRow>) {
        val shown = rows.take(MINI_ROWS)
        if (shown == this.rows) return
        this.rows = shown
        val labelFont = font ?: return
        clearChildren()
        if (shown.isEmpty()) return

        val fragsText = shown.map { it.frags.toString() }
        val maxFrags = fragsText.maxOf { hudTextWidth(labelFont, it) }
        val maxName: Float = shown.maxOf { [name, _, teamNumber] ->
            name.colorize(teamNumber.miniTeamColor(), halfLifeOrAg).fold(0f) { total, part ->
                total + hudTextWidth(labelFont, part.text)
            }
        }

        val heightPx = MINI_ROW_HEIGHT * hudScale
        val gapPx = MINI_GAP * hudScale
        val padPx = MINI_PADDING * hudScale
        val rowWidth = padPx * 2f + gapPx + maxFrags + maxName

        top().left()
        padLeft(MINI_LEFT * hudScale)
        padTop(MINI_TOP * hudScale)

        shown.forEachIndexed { index, [scoreName, _, teamNumber] ->
            val dim = teamNumber.miniTeamColor().dimmed()
            val row = Table()
            val frags = hudLabel(labelFont, fragsText[index], dim, HUD_TEXT_SIZE)
            frags.setAlignment(Align.right)
            val nameLabel =
                hudLabel(
                    labelFont,
                    scoreName.colorize(dim, halfLifeOrAg).toColorizedString(),
                    Color.WHITE,
                    HUD_TEXT_SIZE,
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

        val maxFrags = rows.maxOf { hudTextWidth(labelFont, it.frags.toString()) }
        val maxName: Float = rows.maxOf { [name, _, teamNumber] ->
            name.colorize(teamNumber.miniTeamColor(), halfLifeOrAg).fold(0f) { total, part ->
                total + hudTextWidth(labelFont, part.text)
            }
        }

        val heightPx = MINI_ROW_HEIGHT * hudScale
        val rowWidth = (MINI_PADDING * 2f + MINI_GAP) * hudScale + maxFrags + maxName
        val left = MINI_LEFT * hudScale
        val top = MINI_TOP * hudScale

        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        rows.forEachIndexed { index, row ->
            val color = row.teamNumber.miniTeamColor()
            batch.setColor(color.r, color.g, color.b, MINI_BACKGROUND_ALPHA / 255f)
            batch.draw(
                white,
                left,
                screenHeight - top - (index + 1) * heightPx,
                rowWidth,
                heightPx,
            )
        }
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
        batch.setColor(Color.WHITE)
    }
}
