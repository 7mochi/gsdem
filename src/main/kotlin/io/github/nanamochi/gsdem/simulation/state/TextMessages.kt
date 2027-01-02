package io.github.nanamochi.gsdem.simulation.state

internal const val TEXT_MESSAGE_WRITE_OUT = 2
internal const val TEXT_MESSAGE_MIDDLE = -1f
private const val TEXT_MESSAGE_CHANNELS = 6

/** State of server text messages. */
data class TextMessages(
    val channels: List<TextMessageSlot?> = List(TEXT_MESSAGE_CHANNELS) { null },
    val nextChannel: Int = 0,
    val titled: List<TextMessageSlot> = emptyList(),
)

data class HudColor(
    val red: Int,
    val green: Int,
    val blue: Int,
)

/** Server text message (`TE_TEXTMESSAGE` or `titles.txt`). */
data class TextMessage(
    val x: Float,
    val y: Float,
    val effect: Int,
    val color: HudColor,
    val color2: HudColor,
    val fadeIn: Float,
    val fadeOut: Float,
    val hold: Float,
    val settle: Float,
    val text: String,
) {
    val duration: Float
        get() {
            val fadeIn = if (effect == TEXT_MESSAGE_WRITE_OUT) fadeIn * text.length else fadeIn
            return fadeIn + hold + fadeOut
        }
}

data class TextMessageSlot(
    val message: TextMessage,
    val start: Float,
)
