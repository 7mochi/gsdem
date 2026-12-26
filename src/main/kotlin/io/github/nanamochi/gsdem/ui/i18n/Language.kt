package io.github.nanamochi.gsdem.ui.i18n

import java.util.Locale

enum class Language(val code: String, val nativeName: String) {
    English("en", "English"),
    Spanish("es", "Español");

    companion object {
        private val byCode: Map<String, Language> = entries.associateBy { it.code.lowercase() }

        fun from(code: String): Language? = byCode[code.lowercase()]

        fun systemDefault(): Language = from(Locale.getDefault().language) ?: English
    }
}
