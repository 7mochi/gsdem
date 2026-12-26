package io.github.nanamochi.gsdem.ui

import io.github.nanamochi.gsdem.simulation.Simulation
import kotlin.math.max
import kotlin.math.min

/** Playback clock over a demo simulation. */
class Playback(private val simulation: Simulation) {
    val duration: Double = simulation.duration

    var time = 0.0
        private set

    var paused = false
        private set

    var speed = 1f
        private set

    fun toggle() {
        paused = !paused
    }

    fun pause() {
        paused = true
    }

    fun speedUp() {
        speed = min(speed * 2f, 4f)
    }

    fun speedDown() {
        speed = max(speed / 2f, 0.25f)
    }

    fun seek(seconds: Double) {
        val target = seconds.coerceAtLeast(0.0)
        time = if (duration > 0.0) min(target, duration) else target
        simulation.advanceTo(time)
    }

    fun seekByPercent(percent: Float) {
        if (duration > 0.0) {
            seek((percent.coerceIn(0f, 100f) / 100.0) * duration)
        }
    }

    fun update(delta: Float) {
        if (paused) return

        val endTime = time + delta * speed
        val target = if (duration > 0.0) min(endTime, duration) else endTime
        simulation.advanceTo(target)
        time = target

        if (simulation.atEnd || (duration > 0.0 && endTime >= duration)) {
            time = 0.0
            paused = true
            speed = 1f
            simulation.advanceTo(0.0)
        }
    }
}
