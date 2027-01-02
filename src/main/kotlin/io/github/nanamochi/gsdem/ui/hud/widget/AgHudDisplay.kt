package io.github.nanamochi.gsdem.ui.hud.widget

import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.WidgetGroup
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import io.github.nanamochi.gsdem.simulation.state.AgHud
import io.github.nanamochi.gsdem.simulation.state.COUNTDOWN_WAITING
import io.github.nanamochi.gsdem.simulation.state.Countdown
import io.github.nanamochi.gsdem.simulation.state.ServerSettings
import io.github.nanamochi.gsdem.simulation.state.Timeout
import io.github.nanamochi.gsdem.simulation.state.Vote
import io.github.nanamochi.gsdem.simulation.state.VoteStatus
import io.github.nanamochi.gsdem.ui.hud.HUD_COLOR
import io.github.nanamochi.gsdem.ui.hud.HUD_LIST
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_HEIGHT
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_WIDTH
import io.github.nanamochi.gsdem.ui.hud.HUD_TEXT_SIZE
import io.github.nanamochi.gsdem.ui.hud.Sprites
import io.github.nanamochi.gsdem.ui.hud.colorize
import io.github.nanamochi.gsdem.ui.hud.hudLabel
import io.github.nanamochi.gsdem.ui.hud.toColorizedString
import kotlin.math.max
import kotlin.math.min

private const val LINE_ROWS = 16f
private const val TIMER_LINE = 1f
private const val SUDDEN_DEATH_LINE = 2f
private const val MATCH_ON_LINE = 2f
private const val NEXT_MAP_LINE = 5f
private const val TIMEOUT_LINE = 6f
private const val SETTINGS_GAP = 1.5f
private const val SETTINGS_RIGHT = 1f / 5f
private const val VOTE_LEFT = 1f / 20f
private const val VOTE_TOP = 1f / 8f
private const val VOTE_GAP = 1.5f
private const val MINUTE = 60L
private const val HOUR = 60L * MINUTE
private const val DAY = 24L * HOUR

internal class AgHudDisplay(
    private val sprites: Sprites,
    private val colorTags: Boolean,
    private val scaleFactor: Float = 1f,
) : WidgetGroup() {
    private var font: BitmapFont? = null
    private var lastAgHud: AgHud? = null
    private var lastTime = 0f
    private var lastExpires: Float? = null
    private var worldWidth = 0f
    private var worldHeight = 0f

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
        lastAgHud = null
        lastTime = 0f
        lastExpires = null
        clearChildren()
    }

    fun update(
        agHud: AgHud,
        hudTime: Float,
    ) {
        val stage = stage ?: return
        val width = stage.viewport.worldWidth
        val height = stage.viewport.worldHeight
        val expired = lastExpires?.let { hudTime >= it } == true
        val rewound = hudTime < lastTime
        if (
            width == worldWidth &&
                height == worldHeight &&
                agHud == lastAgHud &&
                !expired &&
                !rewound
        ) {
            return
        }

        worldWidth = width
        worldHeight = height
        lastAgHud = agHud
        lastTime = hudTime
        lastExpires = nextExpiry(agHud, hudTime)
        clearChildren()
        val labelFont = font ?: return
        val line = LINE_ROWS * hudScale

        agHud.countdown
            ?.takeIf { it.isShownAt(hudTime, agHud.countdownUntil) }
            ?.let { drawCountdown(labelFont, it, line) }
        drawAgHud(labelFont, agHud, hudTime, line)
    }

    private fun drawCountdown(
        font: BitmapFont,
        countdown: Countdown,
        line: Float,
    ) {
        val first = countdown.names.getOrNull(0).orEmpty()
        val second = countdown.names.getOrNull(1).orEmpty()
        val text =
            when {
                countdown.seconds == COUNTDOWN_WAITING ->
                    if (first.isEmpty()) {
                        "Waiting for players to get ready..."
                    } else {
                        "The last round was won by $first^0!"
                    }
                first.isNotEmpty() && second.isNotEmpty() -> "$first^0 vs. $second"
                else -> "The match is about to start."
            }
        addCentered(font, colored(text), 7f * line, markup = true)
        if (countdown.seconds != COUNTDOWN_WAITING) {
            drawCountdownNumber(countdown.seconds, 10f * line)
        }
    }

    private fun drawCountdownNumber(
        seconds: Int,
        top: Float,
    ) {
        val [_, iconWidth, iconHeight] = sprites.icon(HUD_LIST, "number_0") ?: return
        val width = iconWidth * hudScale
        val height = iconHeight * hudScale
        val digits = seconds.toString().map { it - '0' }
        val left = worldWidth / 2f - width * digits.size / 2f
        for ([index, digit] in digits.withIndex()) {
            val icon = sprites.icon(HUD_LIST, "number_$digit") ?: continue
            val image =
                Image(TextureRegionDrawable(TextureRegion(icon.texture))).apply {
                    color = HUD_COLOR
                }
            image.setBounds(left + index * width, worldHeight - top - height, width, height)
            addActor(image)
        }
    }

    private fun drawAgHud(
        font: BitmapFont,
        agHud: AgHud,
        time: Float,
        line: Float,
    ) {
        shownValue(agHud.timer, agHud.timerUntil, time)?.let {
            addCentered(font, clock(it), TIMER_LINE * line)
        }
        if (agHud.suddenDeath) {
            addCentered(font, "Sudden death!", SUDDEN_DEATH_LINE * line)
        }
        shownValue(agHud.nextMap, agHud.nextMapUntil, time)?.let {
            addCentered(font, "The next map is $it.", NEXT_MAP_LINE * line)
        }
        agHud.timeout?.let { timeout ->
            addCentered(font, timeoutLine(timeout), TIMEOUT_LINE * line)
        }
        shownValue(agHud.vote, agHud.voteUntil, time)?.let { drawVote(font, it, line) }
        shownValue(agHud.settings, agHud.settingsUntil, time)?.let {
            drawSettings(font, it, line)
        }
    }

    private fun drawVote(
        font: BitmapFont,
        vote: Vote,
        line: Float,
    ) {
        val left = worldWidth * VOTE_LEFT
        var top = worldHeight * VOTE_TOP
        addLeft(font, "Vote: ${vote.subject} ${vote.value}", left, top)
        top += line
        addLeft(font, colored("Called by: ${vote.calledBy}"), left, top, markup = true)
        top += line * VOTE_GAP
        for (text in voteLines(vote)) {
            addLeft(font, text, left, top)
            top += line
        }
    }

    private fun drawSettings(
        font: BitmapFont,
        settings: ServerSettings,
        line: Float,
    ) {
        val left = worldWidth - worldWidth * SETTINGS_RIGHT
        var top = line
        addLeft(font, "AG version ${settings.version}", left, top)
        top += line
        addLeft(font, settings.mode, left, top)
        top += line * SETTINGS_GAP
        addLeft(font, "Time limit: ${settings.timeLimit}", left, top)
        top += line
        addLeft(font, "Frag limit: ${settings.fragLimit}", left, top)
        top += line
        addLeft(
            font,
            "Friendly fire: ${if (settings.friendlyFire) "On" else "Off"}",
            left,
            top,
        )
        top += line
        addLeft(
            font,
            "Weaponstay: ${if (settings.weaponStay) "On" else "Off"}",
            left,
            top,
        )
        top += line
        settings.wallgauss?.let {
            addLeft(font, "Wallgauss: ${it}x (1)", left, top)
            top += line
        }
        settings.headshot?.let {
            addLeft(font, "Headshot: ${it}x (3)", left, top)
            top += line
        }
        settings.blastRadius?.let {
            addLeft(font, "Blast radius: ${it}x (1)", left, top)
        }
        if (settings.matchOn) {
            addCentered(font, "A match is on!", MATCH_ON_LINE * line)
        }
    }

    private fun colored(text: String): String =
        text.colorize(HUD_COLOR, colorTags).toColorizedString()

    private fun addCentered(
        font: BitmapFont,
        text: String,
        top: Float,
        markup: Boolean = false,
    ) {
        val label =
            hudLabel(
                font,
                if (markup) text else escapeMarkup(text),
                HUD_COLOR,
                HUD_TEXT_SIZE,
                fontScaleRatio,
            )
        label.pack()
        val left = (worldWidth - label.prefWidth) / 2f
        addLeft(label, left, top)
    }

    private fun addLeft(
        font: BitmapFont,
        text: String,
        left: Float,
        top: Float,
        markup: Boolean = false,
    ) {
        val label =
            hudLabel(
                font,
                if (markup) text else escapeMarkup(text),
                HUD_COLOR,
                HUD_TEXT_SIZE,
                fontScaleRatio,
            )
        addLeft(label, left, top)
    }

    private fun addLeft(
        label: Label,
        left: Float,
        top: Float,
    ) {
        label.pack()
        val width = label.prefWidth
        val height = label.prefHeight
        label.setBounds(left, worldHeight - top - height, width, height)
        addActor(label)
    }
}

private fun nextExpiry(
    agHud: AgHud,
    time: Float,
): Float? =
    listOfNotNull(
            expiry(agHud.timer, agHud.timerUntil, time),
            expiry(agHud.nextMap, agHud.nextMapUntil, time),
            expiry(agHud.vote, agHud.voteUntil, time),
            expiry(agHud.settings, agHud.settingsUntil, time),
            agHud.countdown
                ?.takeIf { it.seconds != COUNTDOWN_WAITING }
                ?.let { expiry(it, agHud.countdownUntil, time) },
        )
        .minOrNull()

private fun <T> shownValue(
    value: T?,
    until: Float?,
    time: Float,
): T? = value?.takeIf { until != null && time < until }

private fun <T> expiry(
    value: T?,
    until: Float?,
    time: Float,
): Float? = until?.takeIf { value != null && time < it }

private fun Countdown.isShownAt(
    time: Float,
    until: Float?,
): Boolean = seconds == COUNTDOWN_WAITING || until?.let { time < it } == true

private fun clock(seconds: Long): String {
    if (seconds < MINUTE) return seconds.toString()
    val days = seconds / DAY
    val hours = seconds % DAY / HOUR
    val minutes = seconds % HOUR / MINUTE
    val rest = seconds % MINUTE
    return when {
        days > 0 -> {
            val plural = if (days == 1L) "" else "s"
            "$days day$plural ${hours}h ${minutes}m ${rest}s"
        }
        hours > 0 -> "${hours}h ${minutes}m ${rest}s"
        else -> "$minutes:${rest.toString().padStart(2, '0')}"
    }
}

private fun timeoutLine(timeout: Timeout): String =
    when (timeout) {
        is Timeout.Stopping -> "Timeout called, stopping in ${timeout.seconds} seconds."
        is Timeout.Starting -> "Timeout, starting in ${timeout.seconds} seconds."
    }

private fun voteLines(vote: Vote): List<String> =
    when (val status = vote.status) {
        is VoteStatus.Open ->
            listOf(
                "For: ${status.yes}",
                "Against: ${status.no}",
                "Undecided: ${status.undecided}",
            )
        VoteStatus.Accepted -> listOf("Accepted!")
        VoteStatus.Denied -> listOf("Denied!")
    }

private fun escapeMarkup(text: String): String = text.replace("[", "[[")
