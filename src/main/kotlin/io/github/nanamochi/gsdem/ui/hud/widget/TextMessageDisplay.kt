package io.github.nanamochi.gsdem.ui.hud.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.WidgetGroup
import io.github.nanamochi.gsdem.simulation.state.HudColor
import io.github.nanamochi.gsdem.simulation.state.TEXT_MESSAGE_MIDDLE
import io.github.nanamochi.gsdem.simulation.state.TEXT_MESSAGE_WRITE_OUT
import io.github.nanamochi.gsdem.simulation.state.TextMessage
import io.github.nanamochi.gsdem.simulation.state.TextMessageSlot
import io.github.nanamochi.gsdem.simulation.state.TextMessages
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_HEIGHT
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_WIDTH
import io.github.nanamochi.gsdem.ui.hud.HUD_TEXT_SIZE
import io.github.nanamochi.gsdem.ui.hud.hudLabel
import io.github.nanamochi.gsdem.ui.util.Format
import kotlin.math.max
import kotlin.math.min

private const val LINE_ROWS = 16f
private val BLACK = HudColor(0, 0, 0)

internal class TextMessageDisplay(private val scaleFactor: Float = 1f) : WidgetGroup() {
    private var font: BitmapFont? = null
    private var lastMessages: List<VisibleTextMessage>? = null
    private var lastWidth = 0f
    private var lastHeight = 0f

    private val baseScale: Float
        get() = stage.viewport.worldHeight / HUD_SCREEN_HEIGHT

    private val hudScale: Float
        get() =
            min(
                stage.viewport.worldWidth / HUD_SCREEN_WIDTH,
                stage.viewport.worldHeight / HUD_SCREEN_HEIGHT,
            ) * scaleFactor

    private val fontScaleRatio: Float
        get() = hudScale / (baseScale * max(1f, scaleFactor))

    init {
        setFillParent(true)
    }

    fun invalidate(font: BitmapFont) {
        this.font = font
        lastMessages = null
        clearChildren()
    }

    fun update(
        textMessages: TextMessages,
        hudTime: Float,
    ) {
        val stage = stage ?: return
        val worldWidth = stage.viewport.worldWidth
        val worldHeight = stage.viewport.worldHeight
        val messages = visibleMessages(textMessages, hudTime)
        if (messages == lastMessages && worldWidth == lastWidth && worldHeight == lastHeight) {
            return
        }

        lastMessages = messages
        lastWidth = worldWidth
        lastHeight = worldHeight
        clearChildren()
        val labelFont = font ?: return
        val fontScale = fontScaleRatio
        val lineHeight = LINE_ROWS * hudScale
        for ((val message, val since) in messages) {
            val lines = markupLines(message, since)
            if (lines.isEmpty()) continue

            val labels = ArrayList<Label>(lines.size)
            var widest = 0f
            for (line in lines) {
                val label =
                    hudLabel(
                        labelFont,
                        line,
                        Color.WHITE,
                        HUD_TEXT_SIZE,
                        fontScale,
                    )
                label.pack()
                widest = max(widest, label.prefWidth)
                labels.add(label)
            }

            val totalHeight = lineHeight * lines.size
            val top = place(message.y, totalHeight, totalHeight, worldHeight)
            for (index in labels.indices) {
                val label = labels[index]
                val width = label.prefWidth
                val left = place(message.x, width, widest, worldWidth)
                val lineTop = top + index * lineHeight
                label.setBounds(left, worldHeight - lineTop - lineHeight, width, lineHeight)
                addActor(label)
            }
        }
    }
}

private data class VisibleTextMessage(
    val message: TextMessage,
    val since: Float,
)

private fun visibleMessages(
    textMessages: TextMessages,
    time: Float,
): List<VisibleTextMessage> {
    val visible =
        ArrayList<VisibleTextMessage>(textMessages.channels.size + textMessages.titled.size)
    for (slot in textMessages.channels) {
        slot?.visibleAt(time)?.let { visible.add(it) }
    }
    for (slot in textMessages.titled) {
        slot.visibleAt(time)?.let { visible.add(it) }
    }
    return visible
}

private fun TextMessageSlot.visibleAt(time: Float): VisibleTextMessage? {
    val since = time - start
    if (since < 0f || since > message.duration) return null

    return VisibleTextMessage(message, since)
}

private fun markupLines(
    message: TextMessage,
    since: Float,
): List<String> {
    val lines = ArrayList<String>()
    val out = StringBuilder(message.text.length * 2 + 16)
    val fade = faded(message, since)
    if (message.effect != TEXT_MESSAGE_WRITE_OUT) {
        val color = blended(message.color, BLACK, fade)
        appendColor(out, color)
        for (character in message.text) {
            if (character == '\n') {
                out.append("[]")
                lines.add(out.toString())
                out.setLength(0)
                appendColor(out, color)
                continue
            }
            appendEscaped(out, character)
        }
        if (out.isNotEmpty()) {
            out.append("[]")
            lines.add(out.toString())
        }
        return lines
    }

    val fadeOutFrom = message.fadeIn * message.text.length + message.hold
    var appears = 0f
    var previous: HudColor? = null
    for (character in message.text) {
        if (character == '\n') {
            if (previous != null) {
                out.append("[]")
                previous = null
            }
            lines.add(out.toString())
            out.setLength(0)
            continue
        }
        appears += message.fadeIn
        val color =
            when {
                appears > since -> BLACK
                since > fadeOutFrom -> blended(message.color, BLACK, fade)
                since - appears >= message.settle -> message.color
                else -> {
                    val settled = (since - appears) / message.settle
                    blended(message.color, message.color2, 255f - settled * 255f)
                }
            }
        if (color != previous) {
            if (previous != null) out.append("[]")
            appendColor(out, color)
            previous = color
        }
        appendEscaped(out, character)
    }
    if (out.isNotEmpty()) {
        if (previous != null) out.append("[]")
        lines.add(out.toString())
    }
    return lines
}

private fun faded(
    message: TextMessage,
    since: Float,
): Float {
    val fadeIn =
        if (message.effect == TEXT_MESSAGE_WRITE_OUT) {
            message.fadeIn * message.text.length
        } else {
            message.fadeIn
        }
    val fadeOutFrom = fadeIn + message.hold
    return when {
        message.effect != TEXT_MESSAGE_WRITE_OUT && since < message.fadeIn ->
            if (message.fadeIn > 0f) (message.fadeIn - since) / message.fadeIn * 255f else 0f
        since > fadeOutFrom && message.fadeOut > 0f ->
            (since - fadeOutFrom) / message.fadeOut * 255f
        since > fadeOutFrom && message.effect != TEXT_MESSAGE_WRITE_OUT -> 255f
        else -> 0f
    }
}

private fun blended(
    from: HudColor,
    to: HudColor,
    blend: Float,
): HudColor {
    val amount = blend.coerceIn(0f, 255f)
    fun mix(a: Int, b: Int): Int = ((a * (255f - amount) + b * amount) / 256f).toInt()

    return HudColor(mix(from.red, to.red), mix(from.green, to.green), mix(from.blue, to.blue))
}

private fun appendColor(
    out: StringBuilder,
    color: HudColor,
) {
    out.append("[#").append(Format.colorHex(color.red, color.green, color.blue)).append(']')
}

private fun appendEscaped(
    out: StringBuilder,
    character: Char,
) {
    if (character == '[') out.append('[')
    out.append(character)
}

private fun place(
    share: Float,
    size: Float,
    whole: Float,
    room: Float,
): Float {
    val at =
        when {
            share == TEXT_MESSAGE_MIDDLE -> (room - size) / 2f
            share < 0f -> (1f + share) * room - whole
            else -> share * room
        }
    return at.coerceAtMost(room - size).coerceAtLeast(0f)
}
