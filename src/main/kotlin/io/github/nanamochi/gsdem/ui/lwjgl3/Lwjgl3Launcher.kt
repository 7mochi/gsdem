@file:JvmName("Lwjgl3Launcher")

package io.github.nanamochi.gsdem.ui.lwjgl3

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.scenes.scene2d.utils.UIUtils
import io.github.nanamochi.gsdem.ui.GsdemGame
import java.nio.file.Path
import org.lwjgl.glfw.GLFW

/** Launches the desktop (LWJGL3) application. */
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
