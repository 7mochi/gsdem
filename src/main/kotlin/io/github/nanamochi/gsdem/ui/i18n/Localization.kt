package io.github.nanamochi.gsdem.ui.i18n

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.utils.I18NBundle
import java.util.Locale

class Localization
private constructor(
    val language: Language,
    private val bundle: I18NBundle,
) {
    operator fun get(key: String): String = bundle.get(key)

    fun format(key: String, vararg args: Any): String = bundle.format(key, *args)

    companion object {
        fun load(language: Language): Localization {
            val locale =
                if (language == Language.English) Locale.ROOT
                else Locale.forLanguageTag(language.code)
            val bundle =
                I18NBundle.createBundle(Gdx.files.internal("i18n/strings"), locale, "UTF-8")

            return Localization(language, bundle)
        }
    }
}
