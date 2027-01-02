package io.github.nanamochi.gsdem.ui.util

import com.badlogic.gdx.graphics.Color
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** UI display formatters. */
internal object Format {
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun time(
        seconds: Double,
        decimals: Int = 0,
        padMinutes: Boolean = true,
        useHours: Boolean = false,
        truncate: Boolean = false,
    ): String {
        var scale = 1L
        repeat(decimals) { scale *= 10L }

        val scaled = seconds.coerceAtLeast(0.0) * scale
        val ticks = if (truncate) scaled.toLong() else scaled.roundToLong()
        val totalSeconds = ticks / scale
        val secs = totalSeconds % 60
        val minutes = totalSeconds / 60
        val fraction =
            if (decimals == 0) {
                ""
            } else {
                "." + (ticks % scale).toString().padStart(decimals, '0')
            }
        val secsText = secs.toString().padStart(2, '0')

        if (useHours && minutes >= 60) {
            val hours = minutes / 60
            val remainder = minutes % 60
            return "${hours.toString().padStart(2, '0')}:" +
                "${remainder.toString().padStart(2, '0')}:$secsText$fraction"
        }

        val minutesText =
            if (padMinutes) minutes.toString().padStart(2, '0') else minutes.toString()
        return "$minutesText:$secsText$fraction"
    }

    fun eta(seconds: Double?): String =
        if (seconds == null) "--:--" else time(seconds, useHours = true)

    fun speed(speed: Float): String =
        if (speed == floor(speed.toDouble()).toFloat()) {
            "${speed.toInt()}x"
        } else {
            "${speed}x"
        }

    fun dateTime(value: LocalDateTime): String = value.format(DATE_TIME)

    fun colorHex(color: Color): String =
        colorHex(
            (color.r * 255f).roundToInt().coerceIn(0, 255),
            (color.g * 255f).roundToInt().coerceIn(0, 255),
            (color.b * 255f).roundToInt().coerceIn(0, 255),
        )

    fun colorHex(
        red: Int,
        green: Int,
        blue: Int,
    ): String =
        String.format(
            Locale.ROOT,
            "%02x%02x%02x",
            red.coerceIn(0, 255),
            green.coerceIn(0, 255),
            blue.coerceIn(0, 255),
        )
}
