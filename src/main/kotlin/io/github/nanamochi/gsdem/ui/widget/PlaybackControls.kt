package io.github.nanamochi.gsdem.ui.widget

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.InputListener
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Slider
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.ui.Playback
import io.github.nanamochi.gsdem.ui.input.onClick
import io.github.nanamochi.gsdem.ui.theme.textButton
import io.github.nanamochi.gsdem.ui.util.Format

private const val HIDE_DELAY = 2f
private const val FADE_TIME = 0.2f

/** Timeline, speed, play/pause and time controls. */
internal class PlaybackControls(
    skin: Skin,
    private val playback: Playback,
    private val preview: TimelinePreview,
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
                        preview.leave()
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
                        showPreview(x, y)
                    }

                    override fun enter(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                        pointer: Int,
                        fromActor: Actor?,
                    ) {
                        if (pointer != -1) return

                        hovering = true
                        activity()
                        if (!scrubbing) showPreview(x, y)
                    }

                    override fun exit(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                        pointer: Int,
                        toActor: Actor?,
                    ) {
                        if (pointer != -1) return

                        hovering = false
                        preview.leave()
                    }

                    override fun mouseMoved(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                    ): Boolean {
                        hovering = true
                        activity()
                        if (!scrubbing) showPreview(x, y)

                        return false
                    }
                },
            )
        }
    private val speedDownButton = iconButton(skin, "◀◀") { playback.speedDown() }
    private val playPauseButton = iconButton(skin, "▶") { playback.toggle() }
    private val speedUpButton = iconButton(skin, "▶▶") { playback.speedUp() }
    private val speedLabel = Label("", skin, "control")
    private val timeLabel = Label("", skin, "control")
    private var scrubbing = false
    private var hovering = false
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
        if (scrubbing || hovering) {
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
        speedLabel.setText(Format.speed(playback.speed))
        timeLabel.setText(
            "${Format.time(time, truncate = true)} / " +
                "${Format.time(playback.duration, truncate = true)}",
        )
    }

    private fun iconButton(
        skin: Skin,
        text: String,
        action: () -> Unit,
    ): TextButton =
        skin.textButton(text, "icon").apply {
            label.setAlignment(Align.center)
            onClick {
                action()
                activity()
                refresh()
            }
        }

    private fun showPreview(
        x: Float,
        y: Float,
    ) {
        if (playback.duration <= 0.0) return
        val style = timeline.style
        val background = style.background
        val knob = style.knob
        val left = background?.leftWidth ?: 0f
        val right = background?.rightWidth ?: 0f
        val knobWidth = knob?.minWidth ?: 0f
        val trackWidth = timeline.width - left - right - knobWidth
        val fraction =
            if (trackWidth > 0f) {
                ((x - left - knobWidth * 0.5f) / trackWidth).coerceIn(0f, 1f)
            } else {
                0f
            }
        val time = fraction * playback.duration
        val pointer = timeline.localToStageCoordinates(Vector2(x, y))
        val trackLeft = timeline.localToStageCoordinates(Vector2(0f, 0f)).x
        val trackRight = timeline.localToStageCoordinates(Vector2(timeline.width, 0f)).x
        val trackTop = timeline.localToStageCoordinates(Vector2(0f, timeline.height)).y
        preview.hover(time, pointer.x, trackTop, trackLeft, trackRight)
    }
}
