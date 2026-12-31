package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.scenes.scene2d.ui.*
import io.github.nanamochi.gsdem.ui.FOV_MAX
import io.github.nanamochi.gsdem.ui.FOV_MIN
import io.github.nanamochi.gsdem.ui.GsdemGame
import io.github.nanamochi.gsdem.ui.HUD_SCALE_MAX
import io.github.nanamochi.gsdem.ui.HUD_SCALE_MIN
import io.github.nanamochi.gsdem.ui.hud.scoreboard.ScoreboardStyle
import io.github.nanamochi.gsdem.ui.i18n.Language
import io.github.nanamochi.gsdem.ui.input.onChange
import io.github.nanamochi.gsdem.ui.theme.Palette
import io.github.nanamochi.gsdem.ui.widget.FolderPicker
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.roundToInt

internal class SettingsScreen(game: GsdemGame) : BaseScreen(game) {
    private var folders = game.settings.demoFolders.toMutableList()
    private val installField: TextField
    private val folderField: TextField
    private val folderRows: Table
    private val hudScaleLabel: Label
    private val fovLabel: Label
    private val errorLabel: Label

    init {
        root.pad(0f)

        val content =
            Table().apply {
                top()
                defaults().top().left().pad(10f)
            }
        content
            .add(Label(localization["settings.title"], skin, "title"))
            .colspan(2)
            .left()
            .pad(10f)
            .row()

        installField =
            TextField(game.settings.installDirectory?.toString().orEmpty(), skin).apply {
                messageText = localization["settings.install.hint"]
            }
        val installControls = Table()
        installControls.add(installField).growX().minWidth(220f).padRight(8f)
        installControls
            .add(button(localization["common.browse"], small = true) { browseInstall() })
            .right()
        content.add(Label(localization["settings.install"], skin)).width(180f)
        content.add(installControls).growX().fillX().row()

        folderRows = Table().apply { defaults().growX().left().padBottom(4f) }
        folderField =
            TextField("", skin).apply { messageText = localization["settings.folders.hint"] }
        val folderControls = Table()
        folderControls.add(folderRows).growX().row()
        val addRow = Table()
        addRow.add(folderField).growX().minWidth(220f).padRight(8f)
        addRow
            .add(button(localization["common.browse"], small = true) { browseFolder() })
            .padRight(8f)
        addRow
            .add(button(localization["settings.folders.add"], small = true) { addFolder() })
            .right()
        folderControls.add(addRow).growX().padTop(8f).row()
        rebuildFolders()
        content.add(Label(localization["settings.folders"], skin)).width(180f)
        content.add(folderControls).growX().fillX().row()

        hudScaleLabel = Label("${(game.settings.hudScale * 100f).roundToInt()}%", skin, "hint")
        val hudScaleSlider =
            Slider(HUD_SCALE_MIN * 100f, HUD_SCALE_MAX * 100f, 1f, false, skin).apply {
                value = game.settings.hudScale * 100f
                onChange { changeHudScale(value.roundToInt()) }
            }
        val hudScaleControls = Table()
        hudScaleControls.add(hudScaleSlider).growX().minWidth(220f).padRight(8f)
        hudScaleControls.add(hudScaleLabel).width(48f).right()
        content.add(Label(localization["settings.hudScale"], skin)).width(180f)
        content.add(hudScaleControls).growX().fillX().row()

        fovLabel = Label("${game.settings.fov.roundToInt()}°", skin, "hint")
        val fovSlider =
            Slider(FOV_MIN, FOV_MAX, 1f, false, skin).apply {
                value = game.settings.fov
                onChange { changeFov(value.roundToInt()) }
            }
        val fovControls = Table()
        fovControls.add(fovSlider).growX().minWidth(220f).padRight(8f)
        fovControls.add(fovLabel).width(48f).right()
        content.add(Label(localization["settings.fov"], skin)).width(180f)
        content.add(fovControls).growX().fillX().row()

        val scoreboardStyleControls = Table()
        for (style in ScoreboardStyle.entries) {
            scoreboardStyleControls
                .add(
                    button(
                        localization[style.labelKey],
                        selected = style == game.settings.scoreboardStyle,
                    ) {
                        changeScoreboardStyle(style)
                    },
                )
                .growX()
                .fillX()
                .padBottom(4f)
                .row()
        }
        content.add(Label(localization["settings.scoreboardStyle"], skin)).width(180f)
        content.add(scoreboardStyleControls).growX().fillX().row()

        val themeControls = Table()
        for (theme in Palette.entries) {
            themeControls
                .add(
                    button(theme.name, selected = theme == game.settings.theme) {
                        changeTheme(theme)
                    },
                )
                .growX()
                .fillX()
                .padBottom(4f)
                .row()
        }
        content.add(Label(localization["settings.theme"], skin)).width(180f)
        content.add(themeControls).growX().fillX().row()

        val languageControls = Table()
        for (language in Language.entries) {
            languageControls
                .add(
                    button(language.nativeName, selected = language == game.settings.language) {
                        changeLanguage(language)
                    },
                )
                .growX()
                .fillX()
                .padBottom(4f)
                .row()
        }
        content.add(Label(localization["settings.language"], skin)).width(180f)
        content.add(languageControls).growX().fillX().row()

        errorLabel = Label("", skin, "error").apply { isVisible = false }
        content.add(errorLabel).colspan(2).growX().left().row()

        val scroll =
            ScrollPane(content, skin).apply {
                setScrollingDisabled(true, false)
                setFadeScrollBars(false)
                setFlickScroll(false)
                setOverscroll(false, false)
            }

        val bottom = Table().apply { pad(10f) }
        bottom.add(button(localization["common.back"]) { back() }).left()

        root.add(scroll).grow().row()
        root.add(bottom).growX().row()
    }

    private fun rebuildFolders() {
        folderRows.clearChildren()
        if (folders.isEmpty()) {
            folderRows.add(Label(localization["settings.folders.empty"], skin, "hint")).left().row()
            return
        }

        for (folder in folders) {
            val row = Table()
            row.add(Label(folder.toString(), skin)).left().expandX().fillX()
            row.add(
                    button(localization["settings.folders.remove"], small = true) {
                        removeFolder(folder)
                    },
                )
                .right()
            folderRows.add(row).growX().row()
        }
    }

    private fun back() {
        if (!saveInstall()) return
        game.settings.demoFolders = folders.toList()
        game.settings.save()
        schedule { game.showHome() }
    }

    private fun saveInstall(): Boolean {
        val raw = installField.text.trim()
        if (raw.isEmpty()) {
            game.settings.installDirectory = null
            game.settings.save()
            clearError()
            return true
        }

        val path = runCatching { Path.of(raw).toAbsolutePath().normalize() }.getOrNull()
        if (path == null || !Files.isDirectory(path)) {
            showError(localization["settings.error.install"])
            return false
        }

        game.settings.installDirectory = path
        game.settings.save()
        clearError()
        return true
    }

    private fun browseInstall() {
        FolderPicker.open(stage, skin, localization, installField.text) { chosen ->
            installField.text = chosen.toString()
            saveInstall()
        }
    }

    private fun browseFolder() {
        FolderPicker.open(stage, skin, localization, folderField.text) { chosen ->
            folderField.text = chosen.toString()
            addFolder()
        }
    }

    private fun addFolder() {
        val raw = folderField.text.trim()
        val path =
            raw.takeIf { it.isNotEmpty() }
                ?.let { runCatching { Path.of(it).toAbsolutePath().normalize() }.getOrNull() }
        if (path == null || !Files.isDirectory(path)) {
            showError(localization["settings.error.folder"])
            return
        }
        if (path in folders) {
            showError(localization["settings.error.duplicate"])
            return
        }

        folders.add(path)
        game.settings.demoFolders = folders.toList()
        game.settings.save()
        folderField.text = ""
        clearError()
        rebuildFolders()
    }

    private fun removeFolder(folder: Path) {
        folders.remove(folder)
        game.settings.demoFolders = folders.toList()
        game.settings.save()
        rebuildFolders()
        clearError()
    }

    private fun changeHudScale(percent: Int) {
        hudScaleLabel.setText("$percent%")
        game.settings.hudScale = percent / 100f
    }

    private fun changeFov(degrees: Int) {
        fovLabel.setText("$degrees°")
        game.settings.fov = degrees.toFloat()
    }

    private fun changeScoreboardStyle(style: ScoreboardStyle) {
        if (style == game.settings.scoreboardStyle) return
        if (!saveInstall()) return

        game.settings.demoFolders = folders.toList()
        game.settings.scoreboardStyle = style
        game.settings.save()
        schedule { game.showSettings() }
    }

    private fun changeTheme(theme: Palette) {
        if (theme == game.settings.theme) return
        if (!saveInstall()) return

        game.settings.demoFolders = folders.toList()
        game.settings.save()
        schedule { game.setTheme(theme) }
    }

    private fun changeLanguage(language: Language) {
        if (language == game.settings.language) return
        if (!saveInstall()) return

        game.settings.demoFolders = folders.toList()
        game.settings.save()
        schedule {
            game.setLanguage(language)
            game.showSettings()
        }
    }

    private fun showError(message: String) {
        errorLabel.setText(message)
        errorLabel.isVisible = true
    }

    private fun clearError() {
        errorLabel.setText("")
        errorLabel.isVisible = false
    }
}
