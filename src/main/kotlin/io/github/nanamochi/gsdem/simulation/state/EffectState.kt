package io.github.nanamochi.gsdem.simulation.state

import com.badlogic.gdx.math.Vector3

/** Effect state kept by the simulation. */
internal class EffectState {
    val sprites = ArrayList<SpriteEffect>()
    val dots = ArrayList<DotEffect>()
    val sparkShowers = ArrayList<SparkShowerEffect>()
    val beams = ArrayList<BeamEffect>()
    val trails = ArrayList<TrailEffect>()
    val streaks = ArrayList<StreakEffect>()
    val modelEffects = ArrayList<ModelEffect>()
    val decals = ArrayList<DecalEffect>()
    val lights = ArrayList<TimedLight>()
    val tracerCounts = HashMap<Int, Int>()
    var nextId: Long = 0L
    var nextDecalId: Long = 0L
    var decalRevision: Long = 0L
    var beamMade: Long = 0L
    var lastStep: Double? = null
    var egonShooter: Int? = null

    fun copy(): EffectState =
        EffectState().also { copy ->
            copy.sprites.addAll(sprites)
            copy.dots.addAll(dots)
            copy.sparkShowers.addAll(sparkShowers)
            copy.beams.addAll(beams)
            copy.trails.addAll(trails.map { it.copy() })
            copy.streaks.addAll(streaks)
            copy.modelEffects.addAll(modelEffects)
            copy.tracerCounts.putAll(tracerCounts)
            copy.decals.addAll(decals)
            copy.lights.addAll(lights)
            copy.nextId = nextId
            copy.nextDecalId = nextDecalId
            copy.decalRevision = decalRevision
            copy.beamMade = beamMade
            copy.lastStep = lastStep
            copy.egonShooter = egonShooter
        }

    fun retainedBytes(): Long {
        val lists =
            sprites.size +
                dots.size +
                sparkShowers.size +
                beams.size +
                trails.size +
                streaks.size +
                modelEffects.size +
                decals.size +
                lights.size
        var bytes = 256L + lists * 8L + tracerCounts.size * 48L
        for (trail in trails) bytes += 64L + trail.points.size * 40L

        return bytes
    }

    fun clear() {
        clearMap()
        tracerCounts.clear()
        nextDecalId = 0L
        decalRevision = 0L
        lastStep = null
    }

    fun clearMap() {
        sprites.clear()
        dots.clear()
        sparkShowers.clear()
        beams.clear()
        trails.clear()
        streaks.clear()
        modelEffects.clear()
        decals.clear()
        lights.clear()
        decalRevision++
        nextId = 0L
        beamMade = 0L
        egonShooter = null
    }
}

/** A temporary sprite drawn in the world. */
data class SpriteEffect(
    val sprite: String,
    val origin: Vector3,
    val born: Double,
    val life: Double,
    val velocity: Vector3 = Vector3.Zero.cpy(),
    val scale: Float = 1f,
    val color: Vector3 = Vector3(1f, 1f, 1f),
    val alpha: Float = 1f,
    val additive: Boolean = false,
    val paletteColor: Int? = null,
    val animate: Boolean = false,
    val frame: Float = 0f,
    val frameRate: Float = 0f,
    val gravity: Float = 0f,
    val fadeOut: Boolean = false,
    val randomFrame: Boolean = false,
    val fadeDuration: Float = 0f,
    val glow: Boolean = false,
    val collides: Boolean = false,
    val stepped: Boolean = false,
    val roll: Float = 0f,
    val steady: Boolean = false,
) {
    fun expired(time: Double): Boolean = born + life + fadeDuration < time
}

/** How a particle dot moves. */
enum class DotMotion {
    Gravity,
    SlowGravity,
    Explode,
    Explode2,
    Flicker,
}

/** A particle dot drawn in its palette color. */
data class DotEffect(
    val origin: Vector3,
    val color: Int,
    val velocity: Vector3,
    val motion: DotMotion,
    val ramp: Float,
    val die: Double,
    val hidden: Boolean,
    val randomState: Long,
) {
    fun alpha(time: Double): Float? {
        if (hidden) return null
        val alpha = (((die - time) * 16.0).coerceAtMost(1.0)).toFloat()

        return alpha.takeIf { it > 0f }
    }
}

/** A spark shower that throws a glint and sparks every tenth of a second. */
data class SparkShowerEffect(
    val origin: Vector3,
    val velocity: Vector3,
    val die: Double,
    val remaining: Float,
    val nextGlint: Double,
    val collides: Boolean = true,
    val slowGravity: Boolean = true,
)

/** A temporary sprite stretched between two points. */
data class BeamEffect(
    val sprite: String,
    val start: Vector3,
    val end: Vector3,
    val width: Float,
    val color: Vector3,
    val born: Double,
    val life: Double,
    val alpha: Float = 1f,
    val gunHolder: Int? = null,
    val scroll: Float = 0f,
    val startFrame: Float = 0f,
    val frameRate: Float = 0f,
) {
    fun expired(time: Double): Boolean = born + life < time
}

/** One point of a stationary sprite trail. */
data class TrailPoint(
    val origin: Vector3,
    val expires: Double,
)

/** A temporary sprite following an entity. */
class TrailEffect(
    val sprite: String,
    val entity: Int,
    val width: Float,
    val color: Vector3,
    val life: Double,
    val points: ArrayDeque<TrailPoint> = ArrayDeque(),
    var head: Vector3? = null,
) {
    fun copy(): TrailEffect =
        TrailEffect(
            sprite = sprite,
            entity = entity,
            width = width,
            color = color.cpy(),
            life = life,
            points = ArrayDeque(points.map { it.copy(origin = it.origin.cpy()) }),
            head = head?.cpy(),
        )
}

/** A short additive streak that moves along its velocity. */
data class StreakEffect(
    val origin: Vector3,
    val velocity: Vector3,
    val color: Vector3,
    val width: Float,
    val alpha: Float,
    val lengthFactor: Float,
    val born: Double,
    val die: Double,
    val spark: Boolean = false,
) {
    fun expired(time: Double): Boolean = die < time
}

/** A thrown studio model with bounce, rotation and optional fade. */
data class ModelEffect(
    val model: String,
    val origin: Vector3,
    val velocity: Vector3,
    val angles: Vector3,
    val spin: Vector3,
    val born: Double,
    val life: Double,
    val body: Int = 0,
    val collides: Boolean = true,
    val gravity: Boolean = true,
    val slowGravity: Boolean = false,
    val rotates: Boolean = true,
    val fades: Boolean = false,
    val fadeSpeed: Float = 0.5f,
    val amount: Float = 1f,
    val baseAmount: Float = 1f,
    val bounceFactor: Float = 1f,
)

/** A decal on a map face or brush model. */
data class DecalEffect(
    val id: Long,
    val number: Int,
    val name: String?,
    val model: Int?,
    val entity: Int,
    val origin: Vector3,
    val map: Boolean,
)

/** A dynamic light that brightens nearby surfaces. */
data class DynamicLight(
    val origin: Vector3,
    val radius: Float,
    val color: Vector3,
    val modelsOnly: Boolean,
)

/** A dynamic light while it shines, shrinking until it expires. */
internal data class TimedLight(
    val light: DynamicLight,
    val born: Double,
    val die: Double,
    val decay: Float,
)
