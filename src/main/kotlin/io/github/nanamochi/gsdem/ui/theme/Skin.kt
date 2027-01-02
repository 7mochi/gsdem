package io.github.nanamochi.gsdem.ui.theme

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.NinePatch
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.List as Scene2dList
import com.badlogic.gdx.scenes.scene2d.ui.ProgressBar
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Slider
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.utils.Drawable
import com.badlogic.gdx.scenes.scene2d.utils.NinePatchDrawable
import com.badlogic.gdx.utils.Align

private const val FIELD_PAD_X = 10f
private const val FIELD_PAD_Y = 5f
private const val SCROLLBAR_WIDTH = 18f
private const val FONT_OVERSAMPLE = 4

/** Creates the Scene2D skin for [palette]. */
fun createSkin(palette: Palette): Skin {
    val skin = Skin()

    val whitePixmap = Pixmap(1, 1, Pixmap.Format.RGBA8888)
    whitePixmap.setColor(Color.WHITE)
    whitePixmap.fill()
    texture(skin, "white", whitePixmap)

    skin.add("background-color", palette.background.cpy(), Color::class.java)
    skin.add("viewport-color", Color.BLACK, Color::class.java)

    flat(skin, "background", palette.background)
    flat(skin, "overlay", color(0x000000, 0.65f))
    flat(skin, "alternate-row", color(0x000000, 0x22 / 255f))
    flat(skin, "divider", palette.bevelDark)
    flat(skin, "control-bar", palette.background.cpy().apply { a = 0.4f })
    flat(skin, "transparent", Color(0f, 0f, 0f, 0f))

    bevel(
        skin,
        "bevel-surface-up",
        palette.surface,
        raised = true,
        palette.bevelLight,
        palette.bevelDark,
    )
    bevel(
        skin,
        "bevel-surface-down",
        palette.surface,
        raised = false,
        palette.bevelLight,
        palette.bevelDark,
    )
    bevel(
        skin,
        "bevel-hover-up",
        palette.hover,
        raised = true,
        palette.bevelLight,
        palette.bevelDark,
    )
    bevel(
        skin,
        "bevel-selection-up",
        palette.selection,
        raised = true,
        palette.bevelLight,
        palette.bevelDark,
    )
    bevel(
        skin,
        "bevel-selection-down",
        palette.selection,
        raised = false,
        palette.bevelLight,
        palette.bevelDark,
    )
    bevel(
        skin,
        "bevel-background-down",
        palette.background,
        raised = false,
        palette.bevelLight,
        palette.bevelDark,
    )
    bevel(
        skin,
        "bevel-focus-down",
        palette.fieldFocus,
        raised = false,
        palette.bevelLight,
        palette.bevelDark,
    )
    skin.add("card", skin.getDrawable("bevel-surface-up"), Drawable::class.java)

    val generator = FreeTypeFontGenerator(Gdx.files.internal("ui/DejaVuSans.ttf"))
    val titleFont = font(generator, 16)
    val bodyFont = font(generator, 14)
    val smallFont = font(generator, 12)
    generator.dispose()

    skin.add("title-font", titleFont)
    skin.add("body-font", bodyFont)
    skin.add("small-font", smallFont)

    skin.add("default", Label.LabelStyle(bodyFont, palette.text))
    skin.add("title", Label.LabelStyle(titleFont, Color.WHITE))
    skin.add("section", Label.LabelStyle(bodyFont, palette.accent))
    skin.add("hint", Label.LabelStyle(smallFont, palette.faint))
    skin.add("warning", Label.LabelStyle(smallFont, palette.gold))
    skin.add("error", Label.LabelStyle(smallFont, palette.accent))
    skin.add("control", Label.LabelStyle(smallFont, palette.text))
    skin.add("progress", Label.LabelStyle(smallFont, Color.WHITE))

    skin.add(
        "default",
        buttonStyle(
            up = skin.getDrawable("bevel-surface-up"),
            over = skin.getDrawable("bevel-hover-up"),
            down = skin.getDrawable("bevel-surface-down"),
            disabled = skin.getDrawable("bevel-background-down"),
            font = bodyFont,
            fontColor = Color.WHITE,
            overFontColor = palette.accent,
            downFontColor = palette.text,
            disabledFontColor = palette.disabled,
        ),
    )
    skin.add(
        "selected",
        buttonStyle(
            up = skin.getDrawable("bevel-selection-up"),
            over = skin.getDrawable("bevel-selection-up"),
            down = skin.getDrawable("bevel-selection-down"),
            disabled = skin.getDrawable("bevel-background-down"),
            font = bodyFont,
            fontColor = Color.BLACK,
            overFontColor = Color.BLACK,
            downFontColor = Color.BLACK,
            disabledFontColor = palette.disabled,
        ),
    )
    skin.add(
        "small",
        buttonStyle(
            up = skin.getDrawable("bevel-surface-up"),
            over = skin.getDrawable("bevel-hover-up"),
            down = skin.getDrawable("bevel-surface-down"),
            disabled = skin.getDrawable("bevel-background-down"),
            font = smallFont,
            fontColor = Color.WHITE,
            overFontColor = palette.accent,
            downFontColor = palette.text,
            disabledFontColor = palette.disabled,
        ),
    )
    skin.add("column-header", columnHeaderStyle(smallFont, palette.faint, palette.accent))
    skin.add(
        "column-header-selected",
        columnHeaderStyle(smallFont, palette.accent, palette.accent),
    )
    skin.add(
        "icon",
        TextButton.TextButtonStyle().apply {
            font = bodyFont
            fontColor = palette.text
            overFontColor = palette.accent
            downFontColor = palette.accent
        },
    )

    val listSelection =
        skin.newDrawable("white", palette.selection).apply {
            leftWidth = 8f
            rightWidth = 8f
            topHeight = 2f
            bottomHeight = 2f
        }
    skin.add(
        "default",
        Scene2dList.ListStyle(bodyFont, Color.BLACK, palette.text, listSelection),
    )

    val fieldBackground = padded(skin, "bevel-background-down")
    skin.add(
        "default",
        TextField.TextFieldStyle().apply {
            font = bodyFont
            fontColor = palette.text
            focusedFontColor = Color.WHITE
            disabledFontColor = palette.faint
            messageFont = bodyFont
            messageFontColor = palette.faint
            background = fieldBackground
            focusedBackground = padded(skin, "bevel-focus-down")
            disabledBackground = fieldBackground
            cursor = skin.newDrawable("white", palette.accent).apply { minWidth = 2f }
            selection = skin.newDrawable("white", palette.selection)
        },
    )

    val vScroll =
        skin.newDrawable("white", palette.hover).apply {
            minWidth = SCROLLBAR_WIDTH
            minHeight = SCROLLBAR_WIDTH
        }
    val vScrollKnob =
        skin.newDrawable("bevel-surface-up").apply {
            minWidth = SCROLLBAR_WIDTH
            minHeight = SCROLLBAR_WIDTH
        }
    skin.add(
        "default",
        ScrollPane.ScrollPaneStyle().apply {
            this.vScroll = vScroll
            this.vScrollKnob = vScrollKnob
        },
    )

    val selectScroll =
        ScrollPane.ScrollPaneStyle().apply {
            background = padded(skin, "bevel-background-down")
            this.vScroll = vScroll
            this.vScrollKnob = vScrollKnob
        }
    skin.add(
        "default",
        SelectBox.SelectBoxStyle().apply {
            font = bodyFont
            fontColor = palette.text
            overFontColor = palette.accent
            disabledFontColor = palette.faint
            background = padded(skin, "bevel-surface-up")
            backgroundOver = padded(skin, "bevel-hover-up")
            backgroundOpen = padded(skin, "bevel-surface-down")
            backgroundDisabled = padded(skin, "bevel-background-down")
            scrollStyle = selectScroll
            listStyle = skin.get("default", Scene2dList.ListStyle::class.java)
        },
    )
    val controlSelectBackground = padded(skin, "transparent")
    skin.add(
        "control",
        SelectBox.SelectBoxStyle().apply {
            font = bodyFont
            fontColor = palette.text
            overFontColor = palette.accent
            disabledFontColor = palette.faint
            background = controlSelectBackground
            backgroundOver = controlSelectBackground
            backgroundOpen = controlSelectBackground
            backgroundDisabled = controlSelectBackground
            scrollStyle = selectScroll
            listStyle = skin.get("default", Scene2dList.ListStyle::class.java)
        },
    )

    val sliderGhost =
        skin.newDrawable("white", palette.faint.cpy().apply { a *= 0.25f }).apply { minHeight = 4f }
    val sliderLine = skin.newDrawable("white", palette.faint).apply { minHeight = 4f }
    val sliderLineActive = skin.newDrawable("white", palette.accent).apply { minHeight = 4f }
    val sliderKnob =
        skin.newDrawable("white", palette.faint).apply {
            minWidth = 12f
            minHeight = 12f
        }
    val sliderKnobActive =
        skin.newDrawable("white", palette.accent).apply {
            minWidth = 12f
            minHeight = 12f
        }
    skin.add(
        "default-horizontal",
        Slider.SliderStyle().apply {
            background = sliderGhost
            backgroundOver = sliderGhost
            backgroundDown = sliderGhost
            knob = sliderKnob
            knobOver = sliderKnobActive
            knobDown = sliderKnobActive
            knobBefore = sliderLine
            knobBeforeOver = sliderLineActive
            knobBeforeDown = sliderLineActive
        },
    )

    val progressHeight = smallFont.lineHeight + 4f
    val progressBackground =
        skin.newDrawable("bevel-background-down").apply { minHeight = progressHeight }
    val progressFill =
        skin.newDrawable("white", palette.accent).apply { minHeight = progressHeight }
    skin.add(
        "default-horizontal",
        ProgressBar.ProgressBarStyle().apply {
            background = progressBackground
            knobBefore = progressFill
        },
    )

    return skin
}

fun Skin.textButton(
    text: String,
    styleName: String = "default",
    small: Boolean = false,
): TextButton =
    TextButton(text, this, styleName).apply {
        label.setAlignment(Align.left)
        if (small) pad(3f, 8f, 3f, 8f) else pad(4f, 10f, 4f, 10f)
    }

private fun texture(
    skin: Skin,
    name: String,
    pixmap: Pixmap,
): Texture {
    val texture = Texture(pixmap)
    pixmap.dispose()
    texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
    skin.add(name, texture)
    return texture
}

private fun flat(
    skin: Skin,
    name: String,
    color: Color,
) {
    skin.add(name, skin.newDrawable("white", color), Drawable::class.java)
}

private fun bevel(
    skin: Skin,
    name: String,
    fill: Color,
    raised: Boolean,
    bevelLight: Color,
    bevelDark: Color,
) {
    val pixmap = Pixmap(3, 3, Pixmap.Format.RGBA8888)
    val lead = if (raised) bevelLight else bevelDark
    val trail = if (raised) bevelDark else bevelLight

    pixmap.setColor(lead)
    pixmap.drawPixel(0, 0)
    pixmap.drawPixel(1, 0)
    pixmap.drawPixel(0, 1)

    pixmap.setColor(trail)
    pixmap.drawPixel(2, 0)
    pixmap.drawPixel(2, 1)
    pixmap.drawPixel(0, 2)
    pixmap.drawPixel(1, 2)
    pixmap.drawPixel(2, 2)

    pixmap.setColor(fill)
    pixmap.drawPixel(1, 1)

    val texture = texture(skin, name, pixmap)
    skin.add(name, NinePatchDrawable(NinePatch(texture, 1, 1, 1, 1)), Drawable::class.java)
}

private fun padded(
    skin: Skin,
    name: String,
): Drawable {
    val drawable = skin.newDrawable(name)
    drawable.leftWidth = FIELD_PAD_X
    drawable.rightWidth = FIELD_PAD_X
    drawable.topHeight = FIELD_PAD_Y
    drawable.bottomHeight = FIELD_PAD_Y
    drawable.minWidth += FIELD_PAD_X * 2f
    drawable.minHeight += FIELD_PAD_Y * 2f

    return drawable
}

private fun font(
    generator: FreeTypeFontGenerator,
    size: Int,
): BitmapFont {
    val parameter: FreeTypeFontParameter =
        FreeTypeFontParameter().apply {
            this.size = size * FONT_OVERSAMPLE
            characters = FreeTypeFontGenerator.DEFAULT_CHARS + " ▼▲▶◀❚"
            kerning = true
            genMipMaps = true
            minFilter = Texture.TextureFilter.MipMapLinearLinear
            magFilter = Texture.TextureFilter.Linear
        }

    return generator.generateFont(parameter).apply {
        data.setScale(1f / FONT_OVERSAMPLE)
        setUseIntegerPositions(false)
    }
}

private fun columnHeaderStyle(
    font: BitmapFont,
    base: Color,
    active: Color,
): TextButton.TextButtonStyle =
    TextButton.TextButtonStyle().apply {
        this.font = font
        fontColor = base
        overFontColor = active
        downFontColor = active
    }

private fun buttonStyle(
    up: Drawable,
    over: Drawable,
    down: Drawable,
    disabled: Drawable,
    font: BitmapFont,
    fontColor: Color,
    overFontColor: Color,
    downFontColor: Color,
    disabledFontColor: Color,
): TextButton.TextButtonStyle =
    TextButton.TextButtonStyle().apply {
        this.up = up
        this.over = over
        this.down = down
        this.disabled = disabled
        this.font = font
        this.fontColor = fontColor
        this.overFontColor = overFontColor
        this.downFontColor = downFontColor
        this.disabledFontColor = disabledFontColor
    }
