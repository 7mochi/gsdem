package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Preferences
import io.github.nanamochi.gsdem.ui.i18n.Language
import io.github.nanamochi.gsdem.ui.theme.Palette
import java.nio.file.Path

private const val KEY_INSTALL = "installDirectory"
private const val KEY_FOLDERS = "demoFolders"
private const val KEY_LANGUAGE = "language"
private const val KEY_THEME = "theme"

class Settings(private val preferences: Preferences) {
    var installDirectory: Path? = null
    var demoFolders: List<Path> = emptyList()
    var language: Language = Language.systemDefault()
    var theme: Palette = Palette.GreenSteam

    fun save() {
        preferences.putString(KEY_INSTALL, installDirectory?.toString().orEmpty())
        preferences.putString(KEY_FOLDERS, demoFolders.joinToString("\n") { it.toString() })
        preferences.putString(KEY_LANGUAGE, language.code)
        preferences.putString(KEY_THEME, theme.code)
        preferences.flush()
    }

    companion object {
        fun load(): Settings = Settings(Gdx.app.getPreferences("gsdem")).also { it.read() }
    }

    private fun read() {
        installDirectory =
            preferences
                .getString(KEY_INSTALL, "")
                .trim()
                .takeIf { it.isNotEmpty() }
                ?.let { runCatching { Path.of(it).toAbsolutePath().normalize() }.getOrNull() }
        demoFolders =
            preferences
                .getString(KEY_FOLDERS, "")
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { runCatching { Path.of(it).toAbsolutePath().normalize() }.getOrNull() }
                .distinct()
                .toList()
        language =
            Language.from(preferences.getString(KEY_LANGUAGE, language.code))
                ?: Language.systemDefault()
        theme = Palette.from(preferences.getString(KEY_THEME, theme.code)) ?: Palette.GreenSteam
    }
}
