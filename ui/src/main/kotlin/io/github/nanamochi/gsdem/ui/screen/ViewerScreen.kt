package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.ScreenAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Window
import com.badlogic.gdx.utils.ScreenUtils
import com.badlogic.gdx.utils.viewport.FitViewport
import io.github.nanamochi.gsdem.render.gdx.CubeRenderer

/** First screen of the application. Displays the MVP cube and the Scene2D view. */
class ViewerScreen : ScreenAdapter() {
    private val stage = Stage(FitViewport(VIRTUAL_W, VIRTUAL_H))
    private val skin = Skin(Gdx.files.internal("ui/uiskin.json"))
    private val cubeRenderer = CubeRenderer()
    private val background = Color(0.08f, 0.08f, 0.1f, 1f)

    override fun show() {
        val window = Window("gsdem", skin, "border")
        window.defaults().pad(4f)
        window.add("MVP: cube")
        window.pack()
        window.setPosition(
            MathUtils.roundPositive(stage.width / 2f - window.width / 2f).toFloat(),
            MathUtils.roundPositive(stage.height / 2f - window.height / 2f).toFloat(),
        )
        window.addAction(Actions.sequence(Actions.alpha(0f), Actions.fadeIn(1f)))
        stage.addActor(window)

        Gdx.input.setInputProcessor(stage)
    }

    override fun render(delta: Float) {
        ScreenUtils.clear(background, true)
        cubeRenderer.render(delta)
        stage.act(Gdx.graphics.deltaTime)
        stage.draw()
    }

    override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        stage.viewport.update(width, height)
        cubeRenderer.resize(width, height)
    }

    override fun dispose() {
        stage.dispose()
        skin.dispose()
        cubeRenderer.dispose()
    }

    companion object {
        const val VIRTUAL_W = 1280f
        const val VIRTUAL_H = 800f
    }
}
