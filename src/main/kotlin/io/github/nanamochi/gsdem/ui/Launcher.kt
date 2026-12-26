package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Game
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Screen
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.utils.UIUtils
import io.github.nanamochi.gsdem.ui.i18n.Language
import io.github.nanamochi.gsdem.ui.i18n.Localization
import io.github.nanamochi.gsdem.ui.screen.HomeScreen
import io.github.nanamochi.gsdem.ui.screen.SettingsScreen
import io.github.nanamochi.gsdem.ui.screen.ViewerScreen
import io.github.nanamochi.gsdem.ui.theme.Palette
import io.github.nanamochi.gsdem.ui.theme.createSkin
import io.github.nanamochi.gsdem.ui.util.InstallDetection
import java.nio.file.Path
import org.lwjgl.glfw.GLFW

/** Switches between the demo list, settings and the demo viewer. */
class GsdemGame(
    private val install: Path? = null,
    private val demo: Path? = null,
) : Game() {
    lateinit var settings: Settings
        private set

    lateinit var localization: Localization
        private set

    lateinit var skin: Skin
        private set

    private var windowShown = false

    override fun create() {
        settings = Settings.load()

        // install passed at startup overrides saved path
        // without it detect the install only when missing or invalid
        if (install != null) {
            settings.installDirectory = install.toAbsolutePath().normalize()
            settings.save()
        } else if (settings.installDirectory?.let(InstallDetection::looksInstalled) != true) {
            InstallDetection.find()?.let {
                settings.installDirectory = it
                settings.save()
            }
        }

        localization = Localization.load(settings.language)
        skin = createSkin(settings.theme)

        // demo passed at startup opens the viewer directly if an install exists
        if (demo != null && settings.installDirectory != null) {
            openViewer(demo)
        } else {
            showHome()
        }
    }

    override fun render() {
        super.render()
        if (!windowShown) {
            windowShown = true
            // show the window after the first rendered frame
            Gdx.app.postRunnable {
                (Gdx.graphics as Lwjgl3Graphics).window.setVisible(true)
            }
        }
    }

    override fun dispose() {
        screen?.dispose()
        if (::skin.isInitialized) skin.dispose()
        super.dispose()
    }

    fun showHome() {
        switchScreen(HomeScreen(this))
    }

    fun showSettings() {
        switchScreen(SettingsScreen(this))
    }

    fun openDemo(demo: Path) {
        if (settings.installDirectory == null) {
            showSettings()
            return
        }

        openViewer(demo)
    }

    fun setLanguage(language: Language) {
        if (settings.language == language) return

        settings.language = language
        settings.save()
        localization = Localization.load(language)
    }

    fun setTheme(theme: Palette) {
        if (settings.theme == theme) return

        val previousSkin = skin
        settings.theme = theme
        settings.save()
        skin = createSkin(theme)
        showSettings()
        previousSkin.dispose()
    }

    private fun openViewer(demo: Path) {
        val install = settings.installDirectory ?: return

        try {
            switchScreen(
                ViewerScreen(
                    install = install,
                    demo = demo,
                    skin = skin,
                    localization = localization,
                    onBack = ::showHome,
                )
            )
        } catch (cause: Exception) {
            Gdx.app.error("gsdem", "Cannot open demo $demo", cause)
            if (screen !is HomeScreen) showHome()
        }
    }

    private fun switchScreen(next: Screen) {
        val previous = screen
        setScreen(next)
        previous?.dispose()
    }
}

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
            useVsync(true)
            setForegroundFPS(Lwjgl3ApplicationConfiguration.getDisplayMode().refreshRate + 1)
            setWindowedMode(1280, 800)
            setInitialVisible(false)
        },
    )
}
