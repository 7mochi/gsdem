package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.ScreenAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.ScreenUtils
import com.badlogic.gdx.utils.viewport.ExtendViewport
import io.github.nanamochi.gsdem.ui.GsdemGame
import io.github.nanamochi.gsdem.ui.theme.textButton

/** Base screen for the menu screens. */
internal abstract class BaseScreen(protected val game: GsdemGame) : ScreenAdapter() {
    protected val skin: Skin
        get() = game.skin

    protected val localization
        get() = game.localization

    protected val stage = Stage(ExtendViewport(960f, 720f))
    protected val root =
        Table(skin).apply {
            setFillParent(true)
            background("background")
        }

    init {
        stage.addActor(root)
    }

    protected fun button(
        text: String,
        small: Boolean = false,
        selected: Boolean = false,
        action: () -> Unit,
    ): TextButton {
        val styleName =
            when {
                selected -> "selected"
                small -> "small"
                else -> "default"
            }
        val button = skin.textButton(text, styleName, small && !selected)
        button.addListener(
            object : ClickListener() {
                override fun clicked(
                    event: InputEvent?,
                    x: Float,
                    y: Float,
                ) {
                    action()
                }
            }
        )

        return button
    }

    protected fun schedule(action: () -> Unit) {
        Gdx.app.postRunnable(action)
    }

    override fun show() {
        Gdx.input.inputProcessor = stage
    }

    override fun hide() {
        if (Gdx.input.inputProcessor === stage) Gdx.input.inputProcessor = null
    }

    override fun render(delta: Float) {
        ScreenUtils.clear(skin.get("background-color", Color::class.java))
        stage.act(delta)
        stage.draw()
    }

    override fun resize(
        width: Int,
        height: Int,
    ) {
        if (width <= 0 || height <= 0) return
        stage.viewport.update(width, height, true)
    }

    override fun dispose() {
        if (Gdx.input.inputProcessor === stage) Gdx.input.inputProcessor = null
        stage.dispose()
    }
}
