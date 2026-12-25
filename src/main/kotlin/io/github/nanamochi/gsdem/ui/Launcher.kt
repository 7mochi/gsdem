package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Game
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.scenes.scene2d.utils.UIUtils
import io.github.nanamochi.gsdem.ui.screen.ViewerScreen
import java.nio.file.Path
import org.lwjgl.glfw.GLFW

/** Application listener that opens the viewer screen. */
class GsdemGame(private val install: Path, private val demo: Path) : Game() {
    override fun create() {
        try {
            setScreen(ViewerScreen(install, demo))
        } catch (cause: Exception) {
            Gdx.app.error("gsdem", "Cannot open map", cause)
            Gdx.app.exit()
        }
    }
}

/** Launches the viewer window. */
fun launchViewer(install: Path, demo: Path) {
    // Prefer X11 when on Linux and there is a display.
    if (UIUtils.isLinux && !System.getenv("DISPLAY").isNullOrEmpty()) {
        GLFW.glfwInitHint(GLFW.GLFW_PLATFORM, GLFW.GLFW_PLATFORM_X11)
    }

    Lwjgl3Application(
        GsdemGame(install, demo),
        Lwjgl3ApplicationConfiguration().apply {
            setTitle("gsdem")
            useVsync(true)
            setForegroundFPS(Lwjgl3ApplicationConfiguration.getDisplayMode().refreshRate + 1)
            setWindowedMode(1280, 800)
        },
    )
}
