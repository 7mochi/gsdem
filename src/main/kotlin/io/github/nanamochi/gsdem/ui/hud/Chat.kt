package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.scenes.scene2d.ui.Table
import io.github.nanamochi.gsdem.simulation.state.ChatMessage

private const val CHAT_LEFT = 10f
private const val CHAT_RIGHT_ROOM = 30f
private const val CHAT_BOTTOM_ROOM = 60f
private const val CHAT_LINE_HEIGHT = 16f
private const val CHAT_ROOM_LINES = 7f

internal class Chat(
    private val halfLifeOrAg: Boolean,
    private val scaleFactor: Float = 1f,
) : Table() {
    private var font: BitmapFont? = null
    private var lastChat: List<ChatMessage>? = null

    private val hudScale: Float
        get() = stage.viewport.worldHeight / HUD_SCREEN_HEIGHT * scaleFactor

    private val hudWidth: Float
        get() = stage.viewport.worldWidth / hudScale

    init {
        setFillParent(true)
    }

    fun invalidate(font: BitmapFont) {
        this.font = font
        lastChat = null
    }

    fun update(
        messages: List<ChatMessage>,
        serverTime: Float,
    ) {
        val shown = messages.filter { it.time.isFresh(serverTime, 5f) }.takeLast(7)
        if (shown == lastChat) return
        lastChat = shown
        val labelFont = font ?: return

        clearChildren()
        top().left()
        padLeft(CHAT_LEFT * hudScale)
        padTop(
            stage.viewport.worldHeight -
                (CHAT_BOTTOM_ROOM + CHAT_LINE_HEIGHT * CHAT_ROOM_LINES) * hudScale
        )

        for ([_, sender, text] in shown) {
            val [senderName, senderTeam] = sender.nameAndTeam()
            val parts =
                text.colorizeWithName(
                    TEXT_COLOR,
                    senderName,
                    senderTeam.teamColor(),
                    halfLifeOrAg,
                )
            val label = hudLabel(labelFont, parts.toColorizedString(), Color.WHITE, HUD_TEXT_SIZE)
            label.setWrap(true)
            add(label).width((hudWidth - CHAT_LEFT - CHAT_RIGHT_ROOM) * hudScale).left().row()
        }
    }
}
