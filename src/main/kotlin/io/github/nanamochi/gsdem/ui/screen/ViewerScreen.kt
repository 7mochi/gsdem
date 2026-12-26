package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.InputMultiplexer
import com.badlogic.gdx.ScreenAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.ScreenUtils
import com.badlogic.gdx.utils.viewport.ExtendViewport
import io.github.nanamochi.gsdem.dem.demo.types.Header
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Bsp
import io.github.nanamochi.gsdem.graphics.BspWorldRenderer
import io.github.nanamochi.gsdem.simulation.Simulation
import io.github.nanamochi.gsdem.ui.Playback
import io.github.nanamochi.gsdem.ui.hud.Hud
import io.github.nanamochi.gsdem.ui.i18n.Localization
import io.github.nanamochi.gsdem.ui.theme.textButton
import io.github.nanamochi.gsdem.ui.widget.PlaybackControls
import java.nio.file.Path

/** Renders the demo + HUD */
internal class ViewerScreen(
    install: Path,
    demo: Path,
    skin: Skin,
    localization: Localization,
    private val onBack: () -> Unit,
) : ScreenAdapter() {
    private val background = Color(skin.get("viewport-color", Color::class.java))
    private val simulation = Simulation(demo)
    private val playback = Playback(simulation)
    private val content = simulation.header.openContent(install)
    private val renderer = simulation.header.openRenderer(content)
    private val hud = Hud(content, simulation.header.isHalfLifeOrAg())
    private val overlayStage = Stage(ExtendViewport(960f, 720f))
    private val backButton =
        skin.textButton(localization["viewer.back"], "small", small = true).apply {
            addListener(
                object : ClickListener() {
                    override fun clicked(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                    ) {
                        exit()
                    }
                }
            )
        }
    private val backOverlay =
        Table().apply {
            setFillParent(true)
            top().left()
            pad(10f)
            touchable = Touchable.childrenOnly
            add(backButton)
        }
    private val controls = PlaybackControls(skin, playback)
    private val controlsOverlay =
        Table().apply {
            setFillParent(true)
            bottom()
            touchable = Touchable.childrenOnly
            add(controls).growX().fillX()
        }
    private val input = InputMultiplexer()
    private var reportedStop = false
    private var exited = false

    init {
        simulation.advanceTo(0.0)
        overlayStage.addActor(backOverlay)
        overlayStage.addActor(controlsOverlay)
        input.addProcessor(overlayStage)
        input.addProcessor(hud.inputProcessor)
        input.addProcessor(
            object : InputAdapter() {
                override fun keyDown(keycode: Int): Boolean =
                    when (keycode) {
                        Input.Keys.ESCAPE -> {
                            exit()
                            true
                        }
                        Input.Keys.SPACE,
                        Input.Keys.K -> {
                            playback.toggle()
                            controls.activity()
                            controls.refresh()
                            true
                        }
                        Input.Keys.LEFT,
                        Input.Keys.J -> {
                            playback.seek(playback.time - 5.0)
                            controls.activity()
                            controls.refresh()
                            true
                        }
                        Input.Keys.RIGHT,
                        Input.Keys.L -> {
                            playback.seek(playback.time + 5.0)
                            controls.activity()
                            controls.refresh()
                            true
                        }
                        else -> false
                    }

                override fun mouseMoved(
                    screenX: Int,
                    screenY: Int,
                ): Boolean {
                    controls.activity()

                    return false
                }

                override fun touchDown(
                    screenX: Int,
                    screenY: Int,
                    pointer: Int,
                    button: Int,
                ): Boolean {
                    controls.activity()

                    return false
                }

                override fun touchDragged(
                    screenX: Int,
                    screenY: Int,
                    pointer: Int,
                ): Boolean {
                    controls.activity()

                    return false
                }
            }
        )
    }

    override fun show() {
        Gdx.input.inputProcessor = input
    }

    override fun hide() {
        if (Gdx.input.inputProcessor === input) Gdx.input.inputProcessor = null
    }

    override fun render(delta: Float) {
        playback.update(delta)

        val stopped = simulation.stopped
        if (stopped != null && !reportedStop) {
            Gdx.app.error("gsdem", "Simulation stopped: ${stopped.message}", stopped)
            reportedStop = true
        }

        ScreenUtils.clear(background, true)

        val state = simulation.state
        val [origin, angles, _, fov] = state.camera

        renderer.render(origin, angles, fov)
        hud.render(delta, state, simulation.serverTime)

        controls.update(delta)
        controls.refresh()

        overlayStage.act(delta)
        overlayStage.draw()
    }

    override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        renderer.resize(width, height)
        hud.resize(width, height)
        overlayStage.viewport.update(width, height, true)
    }

    override fun dispose() {
        if (Gdx.input.inputProcessor === input) Gdx.input.inputProcessor = null
        overlayStage.dispose()
        hud.dispose()
        renderer.dispose()
    }

    private fun exit() {
        if (exited) return
        exited = true
        Gdx.app.postRunnable(onBack)
    }
}

private fun Header.isHalfLifeOrAg(): Boolean =
    gameDirectory.trim().lowercase() in setOf("valve", "ag")

private fun Header.openContent(install: Path): GameContent {
    val game = gameDirectory.trim()
    require(game.isNotEmpty()) { "demo header has no game directory" }

    return GameContent(install, game)
}

private fun Header.openRenderer(content: GameContent): BspWorldRenderer {
    val map = mapName.trim()
    require(map.isNotEmpty()) { "demo header has no map name" }
    val bsp = Bsp(content.read("maps/$map.bsp"))

    return BspWorldRenderer(
        bsp = bsp,
        textures = bsp.loadTextures(content),
        lightmaps = bsp.loadLightmaps(),
    )
}
