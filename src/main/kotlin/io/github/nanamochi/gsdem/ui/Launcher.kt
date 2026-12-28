package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration.GLEmulation
import com.badlogic.gdx.scenes.scene2d.utils.UIUtils
import io.github.nanamochi.gsdem.export.DEFAULT_SIZE
import io.github.nanamochi.gsdem.export.ExportAvailability
import io.github.nanamochi.gsdem.export.ExportRequest
import java.nio.file.Path
import org.lwjgl.glfw.GLFW

/** Launches the gsdem window. */
fun launchApp(
    install: Path? = null,
    demo: Path? = null,
    export: ExportRequest? = null,
    exportSize: Pair<Int, Int>? = null,
): Throwable? {
    // Prefer Wayland/EGL when available; fall back to X11 otherwise.
    if (
        UIUtils.isLinux &&
            System.getenv("WAYLAND_DISPLAY").isNullOrEmpty() &&
            !System.getenv("DISPLAY").isNullOrEmpty()
    ) {
        GLFW.glfwInitHint(GLFW.GLFW_PLATFORM, GLFW.GLFW_PLATFORM_X11)
    }

    val headless = export != null
    if (headless) {
        ExportAvailability.awaitAll()
    } else {
        ExportAvailability.prefetch()
    }

    val windowSize =
        when {
            exportSize != null -> exportSize
            headless -> DEFAULT_SIZE
            else -> 1280 to 800
        }
    var exportError: Throwable? = null
    val game =
        GsdemGame(install, demo, export, exportSize) { failure ->
            exportError = failure
        }
    Lwjgl3Application(
        game,
        Lwjgl3ApplicationConfiguration().apply {
            setTitle("gsdem")
            setOpenGLEmulation(GLEmulation.GL30, 3, 3)
            setDepthBits(24)
            useVsync(!headless)
            setWindowedMode(windowSize.first, windowSize.second)
            setInitialVisible(false)
        },
    )

    return exportError
}
