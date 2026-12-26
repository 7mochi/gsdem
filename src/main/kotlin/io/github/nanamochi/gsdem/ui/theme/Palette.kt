package io.github.nanamochi.gsdem.ui.theme

import com.badlogic.gdx.graphics.Color

/** UI color palettes. */
enum class Palette(
    val code: String,
    val background: Color,
    val surface: Color,
    val hover: Color,
    val bevelLight: Color,
    val bevelDark: Color,
    val fieldFocus: Color,
    val text: Color,
    val faint: Color,
    val gold: Color,
    val accent: Color,
    val selection: Color,
    val disabled: Color,
) {
    GreenSteam(
        code = "greensteam",
        background = color(0x3e4637),
        surface = color(0x4c5844),
        hover = color(0x5a6a50),
        bevelLight = color(0x899281),
        bevelDark = color(0x292d23),
        fieldFocus = color(0x4a5942),
        text = color(0xd8ded3),
        faint = color(0xaaaaaa),
        gold = color(0xc4b550),
        accent = color(0xe3e41f),
        selection = color(0x96892d),
        disabled = color(0x7b8484),
    ),
    GreySteam(
        code = "greysteam",
        background = color(0x000000, 0.5f),
        surface = color(0xa0a0a0, 0.75f),
        hover = color(0xa0a0a0, 0.5f),
        bevelLight = color(0xc8c8c8),
        bevelDark = color(0x282828, 0.75f),
        fieldFocus = color(0xa4a4a2),
        text = color(0xd8ded3),
        faint = color(0xaaaaaa),
        gold = Color.WHITE,
        accent = color(0xe3e41f),
        selection = Color.WHITE,
        disabled = color(0x7b8484),
    ),
    BlackSteam(
        code = "blacksteam",
        background = color(0x080808),
        surface = color(0x212121),
        hover = color(0x181818),
        bevelLight = color(0x323232),
        bevelDark = color(0x080808),
        fieldFocus = color(0x212121),
        text = color(0xd8ded3),
        faint = color(0xaaaaaa),
        gold = color(0xf0b43f),
        accent = color(0xe3e41f),
        selection = color(0x96892d),
        disabled = color(0x7b8484),
    );

    companion object {
        private val byCode: Map<String, Palette> = entries.associateBy { it.code.lowercase() }

        fun from(code: String): Palette? = byCode[code.lowercase()]
    }
}

internal fun color(
    hex: Int,
    alpha: Float = 1f,
): Color =
    Color(
        ((hex ushr 16) and 0xFF) / 255f,
        ((hex ushr 8) and 0xFF) / 255f,
        (hex and 0xFF) / 255f,
        alpha,
    )
