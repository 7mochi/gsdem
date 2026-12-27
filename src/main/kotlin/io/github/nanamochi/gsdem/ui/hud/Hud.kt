package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.simulation.state.*
import kotlin.math.max
import kotlin.math.roundToInt

internal const val HUD_LIST = "sprites/hud.txt"
internal const val HUD_SCREEN_HEIGHT = 480f

/** Draws the GoldSrc HUD, chat, kill feed and scoreboards over the demo view. */
internal class Hud(
    content: GameContent,
    private val halfLifeOrAg: Boolean,
    private val scaleFactor: Float = 1f,
) : Disposable {
    private val sprites = Sprites(content)
    private val generator = FreeTypeFontGenerator(Gdx.files.internal("ui/DejaVuSans.ttf"))
    private var hudFontSize = 32
    private var font: BitmapFont = generator.createHudFont(hudFontSize)
    private val white = whiteTexture()
    private val statusDisplay = StatusDisplay(sprites, white, scaleFactor)
    private val chat = Chat(halfLifeOrAg, scaleFactor)
    private val killFeed = KillFeed(sprites, halfLifeOrAg, scaleFactor)
    private val scoreboard = Scoreboard(white, halfLifeOrAg, scaleFactor)
    private val miniScoreboard = MiniScoreboard(white, halfLifeOrAg, scaleFactor)
    private val statusBatch =
        SpriteBatch().apply { setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE) }
    private val miniBatch = SpriteBatch().apply { setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE) }
    private val statusStage = Stage(ScreenViewport(), statusBatch)
    private val miniStage = Stage(ScreenViewport(), miniBatch)
    val textStage: Stage = Stage(ScreenViewport())
    private var resized = false
    private var disposed = false

    init {
        statusStage.addActor(statusDisplay)
        miniStage.addActor(miniScoreboard)
        textStage.addActor(chat)
        textStage.addActor(killFeed)
        textStage.addActor(scoreboard)
    }

    fun render(delta: Float, state: ClientState, serverTime: Float) {
        val [map, camera, _, _, _, players, statusState, chatMessages, kills, _, scoreRows] = state
        val [_, _, _, fov] = camera

        if (!resized) resize(Gdx.graphics.width, Gdx.graphics.height)

        statusDisplay.update(delta, statusState, fov)
        chat.update(chatMessages, serverTime)
        killFeed.update(kills, serverTime)
        scoreboard.update(map, players)
        if (halfLifeOrAg) miniScoreboard.update(scoreRows)

        statusStage.act(delta)
        statusStage.draw()
        textStage.act(delta)
        textStage.draw()
        if (halfLifeOrAg) {
            miniStage.act(delta)
            miniStage.draw()
        }
    }

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        val scale = height / HUD_SCREEN_HEIGHT * scaleFactor
        val desiredFont = max(1, (HUD_TEXT_SIZE * scale).roundToInt())
        if (desiredFont != hudFontSize) {
            val next = generator.createHudFont(desiredFont)
            font.dispose()
            font = next
            hudFontSize = desiredFont
        }

        statusStage.viewport.update(width, height, true)
        textStage.viewport.update(width, height, true)
        miniStage.viewport.update(width, height, true)

        chat.invalidate(font)
        killFeed.invalidate(font)
        scoreboard.invalidate(font)
        miniScoreboard.invalidate(font)

        resized = true
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        statusStage.dispose()
        textStage.dispose()
        miniStage.dispose()
        statusBatch.dispose()
        miniBatch.dispose()
        white.dispose()
        sprites.dispose()
        font.dispose()
        generator.dispose()
    }
}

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

private fun FreeTypeFontGenerator.createHudFont(size: Int): BitmapFont {
    val parameter =
        FreeTypeFontParameter().apply {
            this.size = size
            kerning = true
            minFilter = Texture.TextureFilter.Linear
            magFilter = Texture.TextureFilter.Linear
        }

    return generateFont(parameter).apply {
        data.markupEnabled = true
        setUseIntegerPositions(false)
    }
}

private fun whiteTexture(): Texture {
    val pixmap = Pixmap(1, 1, Pixmap.Format.RGBA8888)
    pixmap.drawPixel(0, 0, 0xFFFFFFFF.toInt())

    val texture = Texture(pixmap)
    pixmap.dispose()
    return texture
}
