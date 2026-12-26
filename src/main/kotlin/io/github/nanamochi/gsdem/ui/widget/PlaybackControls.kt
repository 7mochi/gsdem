package io.github.nanamochi.gsdem.ui.widget

import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.InputListener
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Slider
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.ui.Playback
import io.github.nanamochi.gsdem.ui.theme.textButton
import kotlin.math.floor

private const val HIDE_DELAY = 2f
private const val FADE_TIME = 0.2f

/** Timeline, speed, play/pause and time controls. */
internal class PlaybackControls(
    skin: Skin,
    private val playback: Playback,
) : Table(skin) {
    private val timeline: Slider =
        Slider(0f, 100f, 0.01f, false, skin).apply {
            val slider = this
            isDisabled = playback.duration <= 0.0
            addListener(
                object : InputListener() {
                    override fun touchDown(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                        pointer: Int,
                        button: Int,
                    ): Boolean {
                        if (playback.duration <= 0.0) return false
                        scrubbing = true
                        activity()
                        playback.pause()
                        refresh()
                        return true
                    }

                    override fun touchDragged(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                        pointer: Int,
                    ) {
                        activity()
                        refresh()
                    }

                    override fun touchUp(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                        pointer: Int,
                        button: Int,
                    ) {
                        if (!scrubbing) return
                        scrubbing = false
                        playback.seekByPercent(slider.value)
                        playback.pause()
                        activity()
                        refresh()
                    }
                }
            )
        }
    private val speedDownButton = iconButton(skin, "◀◀") { playback.speedDown() }
    private val playPauseButton = iconButton(skin, "▶") { playback.toggle() }
    private val speedUpButton = iconButton(skin, "▶▶") { playback.speedUp() }
    private val speedLabel = Label("", skin, "control")
    private val timeLabel = Label("", skin, "control")
    private var scrubbing = false
    private var idle = 0f

    init {
        background = skin.getDrawable("control-bar")
        pad(8f, 16f, 8f, 16f)

        add(timeline).growX().fillX().height(26f).row()

        val buttons = Table()
        buttons.add(speedDownButton).size(32f).padRight(4f)
        buttons.add(playPauseButton).size(32f).padRight(4f)
        buttons.add(speedUpButton).size(32f).padRight(8f)
        buttons.add(speedLabel).padRight(12f)
        buttons.add(timeLabel)
        add(buttons).center().padTop(4f)
        refresh()
    }

    fun activity() {
        idle = 0f
        if (!isVisible) {
            isVisible = true
            clearActions()
            addAction(Actions.fadeIn(FADE_TIME))
        } else if (color.a < 1f) {
            clearActions()
            addAction(Actions.fadeIn(FADE_TIME))
        }
    }

    fun update(delta: Float) {
        if (scrubbing) {
            idle = 0f
            return
        }
        if (!isVisible) return

        idle += delta
        if (idle >= HIDE_DELAY && color.a >= 1f) {
            clearActions()
            addAction(Actions.sequence(Actions.fadeOut(FADE_TIME), Actions.visible(false)))
        }
    }

    fun refresh() {
        val time =
            if (scrubbing) {
                (timeline.value / 100.0) * playback.duration
            } else {
                if (playback.duration > 0.0) {
                    val percent =
                        (playback.time / playback.duration * 100.0).toFloat().coerceIn(0f, 100f)
                    if (timeline.value != percent) timeline.value = percent
                }
                playback.time
            }
        playPauseButton.setText(if (playback.paused) "▶" else "❚❚")
        speedLabel.setText(formatSpeed(playback.speed))
        timeLabel.setText("${formatTime(time)} / ${formatTime(playback.duration)}")
    }

    private fun iconButton(
        skin: Skin,
        text: String,
        action: () -> Unit,
    ): TextButton =
        skin.textButton(text, "icon").apply {
            label.setAlignment(Align.center)
            addListener(
                object : ClickListener() {
                    override fun clicked(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                    ) {
                        action()
                        activity()
                        refresh()
                    }
                }
            )
        }

    private fun formatSpeed(speed: Float): String =
        if (speed == floor(speed.toDouble()).toFloat()) {
            "${speed.toInt()}x"
        } else {
            "${speed}x"
        }

    private fun formatTime(seconds: Double): String {
        val total = seconds.coerceAtLeast(0.0)
        val minutes = floor(total / 60.0).toInt()
        val secs = floor(total - minutes * 60.0).toInt()
        val mm = if (minutes < 10) "0$minutes" else minutes.toString()
        val ss = if (secs < 10) "0$secs" else secs.toString()

        return "$mm:$ss"
    }
}
