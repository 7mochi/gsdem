package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.ScreenAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.utils.ScreenUtils
import io.github.nanamochi.gsdem.dem.demo.types.HEADER_SIZE
import io.github.nanamochi.gsdem.dem.demo.types.parseDemoHeader
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Bsp
import io.github.nanamochi.gsdem.render.gdx.BspWorldRenderer
import java.nio.file.Files
import java.nio.file.Path

/** Renders the BSP map named by the demo header. */
class ViewerScreen(install: Path, demo: Path) : ScreenAdapter() {
    private val background = Color(0.08f, 0.08f, 0.1f, 1f)
    private val renderer = openRenderer(install, demo)

    override fun render(delta: Float) {
        ScreenUtils.clear(background, true)
        renderer.render()
    }

    override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        renderer.resize(width, height)
    }

    override fun dispose() {
        renderer.dispose()
    }
}

private fun openRenderer(install: Path, demo: Path): BspWorldRenderer {
    val size = Files.size(demo)
    val headerBytes = Files.newInputStream(demo).use { it.readNBytes(HEADER_SIZE) }
    val header = parseDemoHeader(headerBytes, size.toInt())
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
