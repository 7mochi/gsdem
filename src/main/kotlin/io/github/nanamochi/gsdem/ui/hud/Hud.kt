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
import io.github.nanamochi.gsdem.ui.hud.widget.Chat
import io.github.nanamochi.gsdem.ui.hud.widget.KillFeed
import io.github.nanamochi.gsdem.ui.hud.widget.StatusDisplay
import io.github.nanamochi.gsdem.ui.hud.widget.TextMessageDisplay
import io.github.nanamochi.gsdem.ui.i18n.Localization
import kotlin.math.max
import kotlin.math.roundToInt

internal const val HUD_LIST = "sprites/hud.txt"
internal const val HUD_SCREEN_WIDTH = 640f
internal const val HUD_SCREEN_HEIGHT = 480f

/** Draws the GoldSrc HUD, chat, kill feed and scoreboards over the demo view. */
internal class Hud(
    content: GameContent,
    profile: HudProfile,
    localization: Localization,
    private val scaleFactor: Float = 1f,
) : Disposable {
    private val sprites = Sprites(content)
    private val generator = FreeTypeFontGenerator(Gdx.files.internal("ui/DejaVuSans.ttf"))
    private val boldGenerator =
        FreeTypeFontGenerator(Gdx.files.internal("ui/LiberationSans-Bold.ttf"))
    private var hudFontSize = 32
    private var font: BitmapFont = generator.createHudFont(hudFontSize)
    private var boldFont: BitmapFont = boldGenerator.createHudFont(hudFontSize)
    private val white = whiteTexture()
    private val statusDisplay = StatusDisplay(sprites, white, scaleFactor)
    private val chat = Chat(profile.colorTags, scaleFactor)
    private val killFeed = KillFeed(sprites, profile.colorTags, scaleFactor)
    private val scoreboard = profile.createScoreboard(white, localization, scaleFactor)
    private val miniScoreboard = profile.createMiniScoreboard(white, scaleFactor)
    private val agHudDisplay = profile.createAgHudDisplay(sprites, scaleFactor)
    private val textMessageDisplay = TextMessageDisplay(scaleFactor)
    private val statusBatch =
        SpriteBatch().apply { setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE) }
    private val miniBatch = miniScoreboard?.let {
        SpriteBatch().apply { setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE) }
    }
    private val statusStage = Stage(ScreenViewport(), statusBatch)
    private val miniStage = miniBatch?.let { Stage(ScreenViewport(), it) }
    val textStage: Stage = Stage(ScreenViewport())
    private var resized = false
    private var disposed = false

    init {
        statusStage.addActor(statusDisplay)
        miniScoreboard?.let { actor -> miniStage?.addActor(actor) }
        textStage.addActor(chat)
        textStage.addActor(killFeed)
        textStage.addActor(scoreboard)
        agHudDisplay?.let { actor -> textStage.addActor(actor) }
        textStage.addActor(textMessageDisplay)
    }

    fun render(delta: Float, state: ClientState, hudTime: Float) {
        (
            val camera,
            val statusState = status,
            val chatMessages = chat,
            val kills,
            val scoreRows,
            val scoreboardState = scoreboard) =
            state
        (val fov) = camera

        if (!resized) resize(Gdx.graphics.width, Gdx.graphics.height)

        statusDisplay.update(delta, statusState, fov)
        chat.update(chatMessages, hudTime)
        killFeed.update(kills, hudTime)
        scoreboard.update(scoreboardState)
        miniScoreboard?.update(scoreRows)
        agHudDisplay?.update(state.agHud, hudTime)
        textMessageDisplay.update(state.textMessages, hudTime)

        statusStage.act(delta)
        statusStage.draw()
        textStage.act(delta)
        textStage.draw()
        miniStage?.let {
            it.act(delta)
            it.draw()
        }
    }

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        val baseScale = height / HUD_SCREEN_HEIGHT
        val fontScale = baseScale * max(1f, scaleFactor)
        val desiredFont = max(1, (HUD_TEXT_SIZE * fontScale).roundToInt())
        if (desiredFont != hudFontSize) {
            val next = generator.createHudFont(desiredFont)
            val nextBold = boldGenerator.createHudFont(desiredFont)
            font.dispose()
            boldFont.dispose()
            font = next
            boldFont = nextBold
            hudFontSize = desiredFont
        }

        statusStage.viewport.update(width, height, true)
        textStage.viewport.update(width, height, true)
        miniStage?.viewport?.update(width, height, true)

        chat.invalidate(font)
        killFeed.invalidate(font)
        scoreboard.invalidate(font)
        miniScoreboard?.invalidate(font)
        agHudDisplay?.invalidate(boldFont)
        textMessageDisplay.invalidate(boldFont)

        resized = true
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        statusStage.dispose()
        textStage.dispose()
        miniStage?.dispose()
        statusBatch.dispose()
        miniBatch?.dispose()
        white.dispose()
        sprites.dispose()
        font.dispose()
        boldFont.dispose()
        generator.dispose()
        boldGenerator.dispose()
    }

    private fun FreeTypeFontGenerator.createHudFont(size: Int): BitmapFont {
        val parameter =
            FreeTypeFontParameter().apply {
                this.size = size
                kerning = true
                genMipMaps = true
                minFilter = Texture.TextureFilter.MipMapLinearLinear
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
}
