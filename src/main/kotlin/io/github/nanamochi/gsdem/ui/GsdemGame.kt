package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Game
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Screen
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import io.github.nanamochi.gsdem.export.ExportRequest
import io.github.nanamochi.gsdem.ui.i18n.Language
import io.github.nanamochi.gsdem.ui.i18n.Localization
import io.github.nanamochi.gsdem.ui.screen.HomeScreen
import io.github.nanamochi.gsdem.ui.screen.SettingsScreen
import io.github.nanamochi.gsdem.ui.screen.ViewerScreen
import io.github.nanamochi.gsdem.ui.theme.Palette
import io.github.nanamochi.gsdem.ui.theme.createSkin
import io.github.nanamochi.gsdem.ui.util.InstallDetection
import java.nio.file.Path

/** Switches between the demo list, settings and the demo viewer. */
class GsdemGame(
    private val install: Path? = null,
    private val demo: Path? = null,
    private val exportRequest: ExportRequest? = null,
    private val exportSize: Pair<Int, Int>? = null,
    private val onExportFinished: (Throwable?) -> Unit = {},
) : Game() {
    lateinit var settings: Settings
        private set

    lateinit var localization: Localization
        private set

    lateinit var skin: Skin
        private set

    private var windowShown = false
    private var disposed = false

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

        val request = exportRequest
        if (request != null) {
            openExporter(request)
            return
        }

        // demo passed at startup opens the viewer directly if an install exists
        if (demo != null && settings.installDirectory != null) {
            openViewer(demo)
        } else {
            showHome()
        }
    }

    override fun render() {
        super.render()

        if (!windowShown && exportRequest == null) {
            windowShown = true
            // show the window after the first rendered frame
            Gdx.app.postRunnable {
                (Gdx.graphics as Lwjgl3Graphics).window.setVisible(true)
            }
        }
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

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
                    hudScale = settings.hudScale,
                    scoreboardStyle = settings.scoreboardStyle,
                    fov = settings.fov,
                    onBack = ::showHome,
                ),
            )
        } catch (cause: Exception) {
            Gdx.app.error("gsdem", "Cannot open demo $demo", cause)
            if (screen !is HomeScreen) showHome()
        }
    }

    private fun openExporter(request: ExportRequest) {
        val target = demo
        if (target == null) {
            finishExport(IllegalArgumentException("video export needs --demo"))
            return
        }

        val install = settings.installDirectory
        if (install == null) {
            finishExport(
                IllegalStateException(
                    "video export needs a Half-Life installation (use --game or Settings)",
                ),
            )
            return
        }

        try {
            switchScreen(
                ViewerScreen(
                    install = install,
                    demo = target,
                    skin = skin,
                    localization = localization,
                    hudScale = settings.hudScale,
                    scoreboardStyle = settings.scoreboardStyle,
                    fov = settings.fov,
                    exportRequest = request,
                    exportSize = exportSize,
                    onExportFinished = ::finishExport,
                    onBack = ::showHome,
                ),
            )
        } catch (cause: Exception) {
            Gdx.app.error("gsdem", "Cannot open demo $target", cause)
            finishExport(cause)
        }
    }

    private fun finishExport(failure: Throwable?) {
        onExportFinished(failure)
        Gdx.app.exit()
    }

    private fun switchScreen(next: Screen) {
        val previous = screen
        setScreen(next)
        previous?.dispose()
    }
}
