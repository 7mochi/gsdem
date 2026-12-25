package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.ScreenAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.utils.ScreenUtils
import io.github.nanamochi.gsdem.dem.demo.types.Header
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Bsp
import io.github.nanamochi.gsdem.render.gdx.BspWorldRenderer
import io.github.nanamochi.gsdem.simulation.Simulation
import io.github.nanamochi.gsdem.ui.hud.Hud
import java.nio.file.Path

/** Displays the demo map as the simulation advances. */
class ViewerScreen(install: Path, demo: Path) : ScreenAdapter() {
    private val background = Color(0.08f, 0.08f, 0.1f, 1f)
    private val simulation = Simulation(demo)
    private val content = simulation.header.openContent(install)
    private val renderer = simulation.header.openRenderer(content)
    private val hud = Hud(content, simulation.header.isHalfLifeOrAg())
    private var elapsed = 0.0
    private var reportedStop = false

    init {
        simulation.advanceTo(0.0)
    }

    override fun render(delta: Float) {
        elapsed += delta
        if (!simulation.atEnd) simulation.advanceTo(elapsed)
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
    }

    override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        renderer.resize(width, height)
        hud.resize(width, height)
    }

    override fun dispose() {
        hud.dispose()
        renderer.dispose()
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
