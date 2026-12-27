package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration.GLEmulation
import com.badlogic.gdx.scenes.scene2d.utils.UIUtils
import java.nio.file.Path
import org.lwjgl.glfw.GLFW

/** Launches the gsdem window. */
fun launchApp(
    install: Path? = null,
    demo: Path? = null,
) {
    // Prefer X11 when on Linux and there is a display.
    if (UIUtils.isLinux && !System.getenv("DISPLAY").isNullOrEmpty()) {
        GLFW.glfwInitHint(GLFW.GLFW_PLATFORM, GLFW.GLFW_PLATFORM_X11)
    }

    Lwjgl3Application(
        GsdemGame(install, demo),
        Lwjgl3ApplicationConfiguration().apply {
            setTitle("gsdem")
            setOpenGLEmulation(GLEmulation.GL30, 3, 2)
            setDepthBits(24)
            useVsync(true)
            setWindowedMode(1280, 800)
            setInitialVisible(false)
        },
    )
}
