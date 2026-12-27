package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Preferences
import io.github.nanamochi.gsdem.ui.hud.scoreboard.ScoreboardStyle
import io.github.nanamochi.gsdem.ui.i18n.Language
import io.github.nanamochi.gsdem.ui.theme.Palette
import java.nio.file.Path

private const val KEY_INSTALL = "installDirectory"
private const val KEY_FOLDERS = "demoFolders"
private const val KEY_LANGUAGE = "language"
private const val KEY_THEME = "theme"
private const val KEY_HUD_SCALE = "hudScale"
private const val KEY_SCOREBOARD_STYLE = "scoreboardStyle"

internal const val HUD_SCALE_MIN = 0.5f
internal const val HUD_SCALE_MAX = 1.5f

class Settings(private val preferences: Preferences) {
    var installDirectory: Path? = null
    var demoFolders: List<Path> = emptyList()
    var language: Language = Language.systemDefault()
    var theme: Palette = Palette.GreenSteam
    var hudScale: Float = 1f
    var scoreboardStyle: ScoreboardStyle = ScoreboardStyle.Auto

    fun save() {
        preferences.putString(KEY_INSTALL, installDirectory?.toString().orEmpty())
        preferences.putString(KEY_FOLDERS, demoFolders.joinToString("\n") { it.toString() })
        preferences.putString(KEY_LANGUAGE, language.code)
        preferences.putString(KEY_THEME, theme.code)
        preferences.putFloat(KEY_HUD_SCALE, hudScale)
        preferences.putString(KEY_SCOREBOARD_STYLE, scoreboardStyle.code)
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
        hudScale =
            preferences.getFloat(KEY_HUD_SCALE, hudScale).coerceIn(HUD_SCALE_MIN, HUD_SCALE_MAX)
        scoreboardStyle =
            ScoreboardStyle.from(preferences.getString(KEY_SCOREBOARD_STYLE, scoreboardStyle.code))
                ?: ScoreboardStyle.Auto
    }
}
