package io.github.nanamochi.gsdem.simulation.state

import com.badlogic.gdx.math.Vector3
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.math.truncate

/** Player movement state for the legs and torso. */
data class Gait(
    val yaw: Float = 0f,
    val torso: Float = 0f,
    val distance: Double = 0.0,
    val elapsed: Double = 0.0,
)

/** Gait and last position for one entity. */
data class GaitTrack(
    val modelIndex: Int,
    val gait: Gait,
    val lastOrigin: Vector3,
) {
    /** Updates the gait by [dt] at [origin], facing [yaw]. */
    fun step(
        origin: Vector3,
        yaw: Float,
        dt: Float,
    ): GaitTrack {
        var movement = 0f
        var g = gait
        var last = lastOrigin
        if (dt > 0f) {
            var vx = origin.x - last.x
            var vy = origin.y - last.y
            val vz = origin.z - last.z
            last = origin.cpy()
            movement = sqrt(vx * vx + vy * vy + vz * vz)
            if (movement / dt < 5f) {
                movement = 0f
                vx = 0f
                vy = 0f
            }
            if (vx == 0f && vy == 0f) {
                val difference = halfTurn(yaw - g.yaw)
                val scale = if (dt < 0.25f) dt * 4f else dt
                g = g.copy(yaw = wrap(g.yaw + difference * scale))
                movement = 0f
            } else {
                val degrees = Math.toDegrees(atan2(vy.toDouble(), vx.toDouble())).toFloat()
                g = g.copy(yaw = degrees.coerceIn(-180f, 180f))
            }
        }
        var turn = halfTurn(yaw - g.yaw)
        if (turn > 120f) {
            g = g.copy(yaw = g.yaw - 180f)
            movement = -movement
            turn -= 180f
        } else if (turn < -120f) {
            g = g.copy(yaw = g.yaw + 180f)
            movement = -movement
            turn += 180f
        }
        val torso = (turn / 4f + 30f) / (60f / 255f)
        return copy(
            gait =
                g.copy(
                    torso = torso,
                    distance = g.distance + movement.toDouble(),
                    elapsed = g.elapsed + dt.toDouble(),
                ),
            lastOrigin = last,
        )
    }
}

private fun wrap(x: Float): Float = x - truncate(x / 360f) * 360f

private fun halfTurn(x: Float): Float {
    val wrapped = wrap(x)
    return when {
        wrapped > 180f -> wrapped - 360f
        wrapped < -180f -> wrapped + 360f
        else -> wrapped
    }
}
