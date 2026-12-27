package io.github.nanamochi.gsdem.ui.hud.scoreboard

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.simulation.state.ScoreboardState
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_HEIGHT
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_WIDTH
import io.github.nanamochi.gsdem.ui.hud.HUD_TEXT_SIZE
import io.github.nanamochi.gsdem.ui.hud.colorize
import io.github.nanamochi.gsdem.ui.i18n.Localization
import kotlin.math.max
import kotlin.math.min

internal abstract class Scoreboard(
    private val white: Texture,
    protected val localization: Localization,
    private val colorTags: Boolean,
    private val scaleFactor: Float = 1f,
) : Actor() {
    private var font: BitmapFont? = null
    protected var state = ScoreboardState()

    protected val hudScale: Float
        get() =
            min(
                stage.viewport.worldWidth / HUD_SCREEN_WIDTH,
                stage.viewport.worldHeight / HUD_SCREEN_HEIGHT,
            )

    init {
        isVisible = false
    }

    fun invalidate(font: BitmapFont) {
        this.font = font
    }

    fun update(state: ScoreboardState) {
        val show = Gdx.input.isKeyPressed(Input.Keys.TAB)
        isVisible = show
        if (show) this.state = state
    }

    override fun draw(
        batch: Batch,
        parentAlpha: Float,
    ) {
        val labelFont = font ?: return
        val spriteBatch = batch as? SpriteBatch ?: return

        drawScoreboard(spriteBatch, labelFont)
    }

    protected abstract fun drawScoreboard(
        batch: SpriteBatch,
        font: BitmapFont,
    )

    protected fun drawText(
        batch: SpriteBatch,
        font: BitmapFont,
        content: String,
        base: Color,
        rows: Float,
        x: Float,
        middle: Float,
        align: Int = Align.left,
        maxWidth: Float = Float.MAX_VALUE,
    ): Float {
        val fontScale =
            rows / HUD_TEXT_SIZE *
                (hudScale / (stage.viewport.worldHeight / HUD_SCREEN_HEIGHT * max(1f, scaleFactor)))
        font.data.setScale(fontScale, fontScale)
        try {
            val runs = content.colorize(base, colorTags)
            if (runs.isEmpty()) return 0f

            val wholeWidth = runs.sumOf { GlyphLayout(font, it.text).width.toDouble() }.toFloat()
            val height = GlyphLayout(font, "Ag").height
            val top = middle - height / 2f
            val drawY = stage.viewport.worldHeight - top
            var cursor = if (align == Align.right) x - wholeWidth.coerceAtMost(maxWidth) else x
            var remaining = maxWidth
            var drawn = 0f

            for ((text, color) in runs) {
                if (remaining <= 0f) break

                val runWidth = GlyphLayout(font, text).width
                val piece =
                    if (maxWidth == Float.MAX_VALUE || runWidth <= remaining) {
                        text
                    } else {
                        var end = text.length
                        while (
                            end > 0 && GlyphLayout(font, text.substring(0, end)).width > remaining
                        ) end--
                        text.substring(0, end)
                    }
                if (piece.isNotEmpty()) {
                    font.color = color
                    font.draw(batch, piece, cursor, drawY)
                    val width = GlyphLayout(font, piece).width
                    cursor += width
                    drawn += width
                    remaining -= width
                }
            }

            return drawn
        } finally {
            font.data.setScale(1f, 1f)
        }
    }

    protected fun rect(
        batch: SpriteBatch,
        x: Float,
        yTop: Float,
        width: Float,
        height: Float,
        color: Color,
    ) {
        batch.setColor(color)
        batch.draw(white, x, stage.viewport.worldHeight - yTop - height, width, height)
        batch.setColor(Color.WHITE)
    }

    companion object {
        fun create(
            style: ScoreboardStyle,
            white: Texture,
            localization: Localization,
            colorTags: Boolean,
            scaleFactor: Float = 1f,
        ): Scoreboard =
            when (style) {
                ScoreboardStyle.Ag -> Ag(white, localization, colorTags, scaleFactor)
                ScoreboardStyle.Auto,
                ScoreboardStyle.Hl -> Hl(white, localization, false, scaleFactor)
            }
    }
}

enum class ScoreboardStyle(
    val code: String,
    val labelKey: String,
) {
    Auto("auto", "scoreboardStyle.auto"),
    Hl("half_life", "scoreboardStyle.halfLife"),
    Ag("adrenaline_gamer", "scoreboardStyle.adrenalineGamer");

    companion object {
        private val byCode: Map<String, ScoreboardStyle> = entries.associateBy {
            it.code.lowercase()
        }

        fun from(code: String): ScoreboardStyle? = byCode[code.lowercase()]
    }
}
