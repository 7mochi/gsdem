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
import java.nio.file.Path

/** Displays the demo map as the simulation advances. */
class ViewerScreen(install: Path, demo: Path) : ScreenAdapter() {
    private val background = Color(0.08f, 0.08f, 0.1f, 1f)
    private val simulation = Simulation(demo)
    private val renderer = openRenderer(install, simulation.header)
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
        val camera = simulation.state.camera
        renderer.render(camera.origin, camera.angles, camera.fov)
    }

    override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        renderer.resize(width, height)
    }

    override fun dispose() {
        renderer.dispose()
    }
}

private fun openRenderer(install: Path, header: Header): BspWorldRenderer {
    val gameDirectory = header.gameDirectory.trim()
    val mapName = header.mapName.trim()
    require(gameDirectory.isNotEmpty()) { "demo header has no game directory" }
    require(mapName.isNotEmpty()) { "demo header has no map name" }

    val content = GameContent(install, gameDirectory)
    val bsp = Bsp(content.read("maps/$mapName.bsp"))

    return BspWorldRenderer(
        bsp = bsp,
        textures = bsp.loadTextures(content),
        lightmaps = bsp.loadLightmaps(),
    )
}
