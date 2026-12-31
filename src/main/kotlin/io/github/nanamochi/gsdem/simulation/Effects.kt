package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.simulation.state.BeamEffect
import io.github.nanamochi.gsdem.simulation.state.Camera
import io.github.nanamochi.gsdem.simulation.state.DecalEffect
import io.github.nanamochi.gsdem.simulation.state.DotEffect
import io.github.nanamochi.gsdem.simulation.state.DotMotion
import io.github.nanamochi.gsdem.simulation.state.DynamicLight
import io.github.nanamochi.gsdem.simulation.state.EffectState
import io.github.nanamochi.gsdem.simulation.state.EntityState
import io.github.nanamochi.gsdem.simulation.state.ModelEffect
import io.github.nanamochi.gsdem.simulation.state.SparkShowerEffect
import io.github.nanamochi.gsdem.simulation.state.SpriteEffect
import io.github.nanamochi.gsdem.simulation.state.StreakEffect
import io.github.nanamochi.gsdem.simulation.state.TimedLight
import io.github.nanamochi.gsdem.simulation.state.TrailEffect
import io.github.nanamochi.gsdem.simulation.state.TrailPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val MAX_DECALS = 4096
private const val MAX_PARTICLES = 2048
private const val TE_BEAM_POINTS = 0
private const val TE_GUNSHOT = 2
private const val TE_EXPLOSION = 3
private const val TE_SMOKE = 5
private const val TE_TRACER = 6
private const val TE_SPARKS = 9
private const val TE_BSP_DECAL = 13
private const val TE_SPRITE = 17
private const val TE_BEAM_FOLLOW = 22
private const val TE_DLIGHT = 27
private const val TE_ELIGHT = 28
private const val TE_KILL_BEAM = 99
private const val TE_DECAL = 104
private const val TE_MODEL = 106
private const val TE_BREAK_MODEL = 108
private const val TE_GUNSHOT_DECAL = 109
private const val TE_SPRITE_SPRAY = 110
private const val TE_ARMOR_RICOCHET = 111
private const val TE_BLOOD_SPRITE = 115
private const val TE_WORLD_DECAL = 116
private const val TE_WORLD_DECAL_HIGH = 117
private const val TE_DECAL_HIGH = 118
private const val BEAM_SPRITE = "sprites/smoke.spr"
private const val GLOW_SPRITE = "sprites/hotglow.spr"
private const val RICOCHET_SPRITE = "sprites/richo1.spr"
private const val EGON_SPRITE = "sprites/xbeam1.spr"
private const val SHELL_MODEL = "models/shell.mdl"
private const val SHOTGUN_SHELL_MODEL = "models/shotgunshell.mdl"
private const val NO_ADDITIVE = 1
private const val NO_LIGHTS = 2
private const val NO_SOUND = 4
private const val NO_PARTICLES = 8
private const val SOLID_BSP = 4
private const val SHARD_SIZE = 12f
private const val TRAIL_STEP = 32f
private const val MAX_TRAIL_POINTS = 512
private const val TRACER_SPEED = 6000f
private const val TRACER_LENGTH = 0.8f
private const val GRAVITY = 800f
private const val STREAK_RED = 255f
private const val STREAK_GREEN = 167f
private const val STREAK_BLUE = 17f
private val RAMP1 = intArrayOf(0x6f, 0x6d, 0x6b, 0x69, 0x67, 0x65, 0x63, 0x61)
private val RAMP2 = intArrayOf(0x6f, 0x6e, 0x6d, 0x6c, 0x6b, 0x6a, 0x68, 0x66)
private val SPARK_RAMP = intArrayOf(0xfe, 0xfd, 0xfc, 0x6f, 0x6e, 0x6d, 0x6c, 0x67, 0x60)
private val SHOT_DECALS = listOf("{shot1", "{shot2", "{shot3", "{shot4", "{shot5")

/** Temporary effects built from server messages and client events. */
internal class Effects(private val state: EffectState = EffectState()) {
    private var viewEye = Vector3.Zero
    private var activeHull: Hull? = null
    private var activeModels: Map<Int, String> = emptyMap()
    private var activeEntities: List<EntityState> = emptyList()
    private var activeMaxClients = 0

    val sprites: List<SpriteEffect>
        get() = state.sprites

    val dots: List<DotEffect>
        get() = state.dots

    val beams: List<BeamEffect>
        get() = state.beams

    val trails: List<TrailEffect>
        get() = state.trails

    val streaks: List<StreakEffect>
        get() = state.streaks

    val modelEffects: List<ModelEffect>
        get() = state.modelEffects

    val decals: List<DecalEffect>
        get() = state.decals

    val decalRevision: Long
        get() = state.decalRevision

    fun lights(time: Double): List<DynamicLight> {
        val out = ArrayList<DynamicLight>()
        for ([light, born, die, decay] in state.lights) {
            if (time !in born..<die) continue

            val radius = light.radius - decay * (time - born).toFloat()
            if (radius > 0f) {
                out.add(
                    light.copy(
                        origin = light.origin.cpy(),
                        radius = radius,
                        color = light.color.cpy(),
                    ),
                )
            }
        }

        return out
    }

    fun clear() {
        state.clear()
        resetRuntime()
    }

    fun clearMap() {
        state.clearMap()
        resetRuntime()
    }

    fun tempEntity(
        kind: Int,
        body: ByteArray,
        time: Double,
        models: Map<Int, String>,
        entities: List<EntityState>,
        decalNames: Map<Int, String> = emptyMap(),
        spriteFrames: (String) -> Int? = { null },
        world: Hull? = null,
        eye: Vector3 = Vector3.Zero,
    ) {
        activeModels = models
        activeEntities = entities
        activeHull = world
        viewEye = eye.cpy()
        val random = Random(mix(mix(time.toRawBits(), state.nextId), 0x7e))
        when (kind) {
            TE_BEAM_POINTS -> beamPoints(body, time, models)
            TE_GUNSHOT -> gunshot(body, time, random)
            TE_EXPLOSION -> explosion(body, time, random, spriteFrames)
            TE_SMOKE -> smoke(body, time, random, spriteFrames)
            TE_TRACER -> tempTracer(body, time)
            TE_SPARKS -> sparks(body, time)
            TE_SPRITE -> spriteEntity(body, time, spriteFrames)
            TE_DLIGHT -> dlight(body, time)
            TE_ELIGHT -> elight(body, time)
            TE_MODEL -> modelEntity(body, time, random)
            TE_BREAK_MODEL -> breakModel(body, time, random, spriteFrames)
            TE_GUNSHOT_DECAL -> {
                tempDecal(kind, body, decalNames)
                gunshotDecalImpact(body, time, random)
            }
            TE_BSP_DECAL,
            TE_DECAL,
            TE_WORLD_DECAL,
            TE_WORLD_DECAL_HIGH,
            TE_DECAL_HIGH -> tempDecal(kind, body, decalNames)
            TE_SPRITE_SPRAY -> spriteSpray(body, time, spriteFrames)
            TE_ARMOR_RICOCHET -> armorRicochet(body, time, random)
            TE_BLOOD_SPRITE -> blood(body, time, models)
            TE_BEAM_FOLLOW -> follow(body, models, entities)
            TE_KILL_BEAM -> {
                val entity = body.shortAt(0)
                state.trails.removeAll { it.entity == entity }
            }
        }
    }

    fun clientEvent(
        name: String?,
        entity: Int,
        origin: Vector3,
        angles: Vector3,
        velocity: Vector3,
        ducking: Int,
        fparam1: Float,
        fparam2: Float,
        bparam1: Int,
        bparam2: Int,
        delay: Float?,
        time: Double,
        entities: List<EntityState>,
        maxClients: Int,
        firstPerson: Boolean,
        viewEye: Vector3,
        hull: Hull?,
        models: Map<Int, String>,
        seed: Long,
    ) {
        this.viewEye = viewEye.cpy()
        activeHull = hull
        activeModels = models
        activeEntities = entities
        activeMaxClients = maxClients
        val script = name?.replace('\\', '/')?.lowercase() ?: return
        val entityOrigin = entities.firstOrNull { [number] -> number == entity }?.origin()
        val entityAngles = entities.firstOrNull { [number] -> number == entity }?.angles()
        val source =
            if (origin.x == 0f && origin.y == 0f && origin.z == 0f) {
                entityOrigin ?: Vector3.Zero
            } else {
                origin
            }
        val aim =
            if (angles.x == 0f && angles.y == 0f && angles.z == 0f) {
                entityAngles ?: angles
            } else {
                angles
            }
        val eye = Vector3(source.x, source.y, source.z + if (ducking == 1) 12f else 28f)
        val forward = angleForward(aim)
        val right = angleRight(aim)
        val up = angleUp(aim)
        val born = time + (delay ?: 0f)
        val random = Random(seed)

        when (script) {
            "events/mp5.sc" -> {
                random.skip()
                ejectShell(
                    SHELL_MODEL,
                    velocity,
                    eye,
                    forward,
                    right,
                    up,
                    20f,
                    4f,
                    aim.y,
                    born,
                    random,
                )
                random.skip(2)
                fireBullets(
                    entity = entity,
                    source = eye,
                    forward = forward,
                    right = right,
                    up = up,
                    spreadX = fparam1,
                    spreadY = fparam2,
                    shots = 1,
                    distance = 8192f,
                    tracerEvery = 2,
                    mp5 = true,
                    buckshot = false,
                    born = born,
                    seed = random.next(),
                )
            }
            "events/glock1.sc",
            "events/glock2.sc" -> {
                ejectShell(
                    SHELL_MODEL,
                    velocity,
                    eye,
                    forward,
                    right,
                    up,
                    20f,
                    4f,
                    aim.y,
                    born,
                    random,
                )
                random.skip(2)
                fireBullets(
                    entity = entity,
                    source = eye,
                    forward = forward,
                    right = right,
                    up = up,
                    spreadX = fparam1,
                    spreadY = fparam2,
                    shots = 1,
                    distance = 8192f,
                    tracerEvery = 0,
                    mp5 = false,
                    buckshot = false,
                    born = born,
                    seed = random.next(),
                )
            }
            "events/shotgun1.sc" -> {
                ejectShell(
                    SHOTGUN_SHELL_MODEL,
                    velocity,
                    eye,
                    forward,
                    right,
                    up,
                    32f,
                    6f,
                    aim.y,
                    born,
                    random,
                )
                random.skip(2)
                val shots = if (maxClients > 1) 4 else 6
                val spreadX = 0.08716f
                val spreadY = if (maxClients > 1) 0.04362f else 0.08716f
                fireBullets(
                    entity = entity,
                    source = eye,
                    forward = forward,
                    right = right,
                    up = up,
                    spreadX = spreadX,
                    spreadY = spreadY,
                    shots = shots,
                    distance = 2048f,
                    tracerEvery = 0,
                    mp5 = false,
                    buckshot = true,
                    born = born,
                    seed = random.next(),
                )
            }
            "events/shotgun2.sc" -> {
                ejectShell(
                    SHOTGUN_SHELL_MODEL,
                    velocity,
                    eye,
                    forward,
                    right,
                    up,
                    32f,
                    6f,
                    aim.y,
                    born,
                    random,
                )
                ejectShell(
                    SHOTGUN_SHELL_MODEL,
                    velocity,
                    eye,
                    forward,
                    right,
                    up,
                    32f,
                    6f,
                    aim.y,
                    born,
                    random,
                )
                random.skip(2)
                val shots = if (maxClients > 1) 8 else 12
                val spreadX = if (maxClients > 1) 0.17365f else 0.08716f
                val spreadY = if (maxClients > 1) 0.04362f else 0.08716f
                fireBullets(
                    entity = entity,
                    source = eye,
                    forward = forward,
                    right = right,
                    up = up,
                    spreadX = spreadX,
                    spreadY = spreadY,
                    shots = shots,
                    distance = 2048f,
                    tracerEvery = 0,
                    mp5 = false,
                    buckshot = true,
                    born = born,
                    seed = random.next(),
                )
            }
            "events/python.sc" -> {
                random.skip(2)
                fireBullets(
                    entity = entity,
                    source = eye,
                    forward = forward,
                    right = right,
                    up = up,
                    spreadX = fparam1,
                    spreadY = fparam2,
                    shots = 1,
                    distance = 8192f,
                    tracerEvery = 0,
                    mp5 = false,
                    buckshot = false,
                    born = born,
                    seed = random.next(),
                )
            }
            "events/gauss.sc" -> {
                if (bparam2 != 0) return
                random.skip()
                val gaussRandom = Random(random.next())
                if (fparam1 <= 0f) return
                val primary = bparam1 != 0
                val width = if (primary) 1f else 2.5f
                val color =
                    if (primary) {
                        Vector3(1f, 1f, 0f)
                    } else {
                        Vector3(1f, 1f, 1f)
                    }
                val gunHolder = if (firstPerson) -1 else entity
                val world = activeHull
                var passed: Int? = null
                var damage = fparam1
                var direction = Vector3(forward)
                var sourcePos = Vector3(eye)
                var destPos = Vector3(eye).add(Vector3(direction).scl(8192f))
                var punched = false
                var first = true
                var hits = 10
                while (damage > 10f && hits > 0) {
                    hits--
                    if (world != null && world.trace(sourcePos, destPos).allSolid) break
                    val hit =
                        traceShot(
                            sourcePos,
                            destPos,
                            passed?.let { setOf(entity, it) } ?: setOf(entity),
                        )
                    val end = hit?.point ?: destPos
                    state.beams.add(
                        BeamEffect(
                            sprite = BEAM_SPRITE,
                            start = sourcePos,
                            end = end,
                            width = width,
                            color = color,
                            born = born,
                            life = 0.1,
                            gunHolder = if (first) gunHolder else null,
                        ),
                    )
                    first = false
                    if (hit == null) break
                    (
                        val point,
                        val hitNormal = normal,
                        val player,
                        val renderMode,
                        val hitEntity = entity) =
                        hit
                    if (player != null) {
                        sourcePos = Vector3(point).add(Vector3(direction).scl(1f))
                        passed = player
                        continue
                    }
                    passed = null
                    val n = -hitNormal.dot(direction)
                    if (n < 0.5f) {
                        direction = Vector3(direction).add(Vector3(hitNormal).scl(2f * n))
                        sourcePos = Vector3(point).add(Vector3(direction).scl(8f))
                        destPos = Vector3(sourcePos).add(Vector3(direction).scl(8192f))
                        addGlow(point, 0.2f, damage * n / 255f, damage * n * 0.5f * 0.1f, born)
                        addBalls(
                            gaussRandom,
                            point,
                            Vector3(point).add(hitNormal),
                            3,
                            0.1f,
                            100f,
                            100f,
                            born,
                        )
                        val loss = if (n == 0f) 0.1f else n
                        damage *= 1f - loss
                        continue
                    }
                    gunshotDecal(point, born, gaussRandom, renderMode, hitEntity)
                    addGlow(point, 1f, damage / 255f, 6f, born)
                    if (punched) break
                    punched = true
                    if (primary) {
                        addGlow(point, 0.2f, 200f / 255f, 0.3f, born)
                        addBalls(
                            gaussRandom,
                            point,
                            Vector3(point).add(hitNormal),
                            8,
                            0.6f,
                            100f,
                            200f,
                            born,
                        )
                        break
                    }
                    if (world == null) break
                    val start = Vector3(point).add(Vector3(direction).scl(8f))
                    (val beyondEnd = end, val beyondAllSolid = allSolid) =
                        world.trace(start, destPos)
                    if (beyondAllSolid) break
                    val exit = world.trace(beyondEnd, point).end
                    val thickness = exit.dst(point)
                    if (thickness < damage) {
                        val loss = max(thickness, 1f)
                        damage -= loss
                        addBalls(
                            gaussRandom,
                            point,
                            Vector3(point).sub(direction),
                            3,
                            0.1f,
                            100f,
                            100f,
                            born,
                        )
                        gunshotDecal(exit, born, gaussRandom, 0, 0)
                        addGlow(exit, 0.1f, damage / 255f, 6f, born)
                        val count = (damage * 0.3f).toInt()
                        addBalls(
                            gaussRandom,
                            exit,
                            Vector3(exit).sub(direction),
                            count,
                            0.1f,
                            200f,
                            40f,
                            born,
                        )
                        sourcePos = Vector3(exit).add(direction)
                    }
                }
            }
            "events/egon_fire.sc" -> {
                random.skip()
                if (bparam1 == 0 || !firstPerson) return
                if (state.beams.any { [sprite] -> sprite == EGON_SPRITE }) return
                state.egonShooter = entity
                val start = Vector3(eye)
                val far = Vector3(eye).add(Vector3(forward).scl(2048f))
                val end = traceShot(eye, far, setOf(entity))?.point ?: far
                val color = Vector3(0.35f, 0.35f, 1f)
                for ([width, scroll] in listOf(3.5f to 55f, 5f to 25f)) {
                    state.beams.add(
                        BeamEffect(
                            sprite = EGON_SPRITE,
                            start = start,
                            end = end,
                            width = width,
                            color = color,
                            born = born,
                            life = 0.1,
                            gunHolder = -1,
                            scroll = scroll,
                        ),
                    )
                }
            }
            "events/egon_stop.sc" -> {
                state.beams.removeAll { [sprite] -> sprite == EGON_SPRITE }
                state.egonShooter = null
            }
        }
    }

    fun step(
        time: Double,
        entities: List<EntityState>,
        camera: Camera,
        maxClients: Int,
        hull: Hull?,
        models: Map<Int, String>,
    ) {
        activeHull = hull
        activeModels = models
        activeEntities = entities
        activeMaxClients = maxClients
        val dt = state.lastStep?.let { (time - it).coerceIn(0.0, 1.0).toFloat() } ?: 0f
        state.lastStep = time
        if (dt <= 0f) return
        stepDots(time, dt)
        state.sprites.removeAll { it.expired(time) }
        for (index in state.sprites.indices) {
            val sprite = state.sprites[index]
            if (!sprite.collides || sprite.born > time) continue

            val velocity = Vector3(sprite.velocity)
            val pull = -dt * GRAVITY
            val from = sprite.origin
            val next = Vector3(from).add(Vector3(velocity).scl(dt))
            var origin = next

            var collides = true
            var gravity = true
            val hit = activeHull?.trace(from, next)?.takeIf { [fraction] -> fraction < 1f }
            if (hit != null) {
                (val fraction, val normal) = hit
                origin = Vector3(from).add(Vector3(velocity).scl(fraction * dt))

                var damp = 0.5f
                if (normal.z > 0.9f && velocity.z <= 0f && velocity.z >= pull * 3f) {
                    damp = 0f
                    collides = false
                    gravity = false
                }

                if (damp != 0f) {
                    val projection = velocity.dot(normal)
                    velocity.sub(Vector3(normal).scl(2f * projection)).scl(damp)
                } else {
                    velocity.setZero()
                }
            }
            if (gravity) velocity.z += pull * 0.5f

            state.sprites[index] =
                sprite.copy(
                    origin = origin,
                    velocity = velocity,
                    gravity = if (gravity) sprite.gravity else 0f,
                    collides = collides,
                )
        }
        state.beams.removeAll { it.expired(time) }
        state.streaks.removeAll { it.expired(time) }
        for (index in state.streaks.indices) {
            val streak = state.streaks[index]
            if (!streak.spark || streak.born > time) continue
            val slowing = (1f - dt * 0.9f).coerceAtLeast(0f)
            state.streaks[index] =
                streak.copy(
                    origin =
                        Vector3(
                            streak.origin.x + streak.velocity.x * dt,
                            streak.origin.y + streak.velocity.y * dt,
                            streak.origin.z + streak.velocity.z * dt,
                        ),
                    velocity =
                        Vector3(
                            streak.velocity.x * slowing,
                            streak.velocity.y * slowing,
                            streak.velocity.z - dt * GRAVITY,
                        ),
                    alpha = ((streak.die - time).toFloat() * 2f).coerceIn(0f, 1f),
                )
        }
        stepModelEffects(time, dt)
        stepSparkShowers(time, dt)
        state.lights.removeAll { it.die <= time }

        if (state.beams.any { [sprite] -> sprite == EGON_SPRITE }) {
            val forward = angleForward(camera.angles)
            val start = Vector3(camera.origin)
            val far = Vector3(camera.origin).add(Vector3(forward).scl(2048f))
            val end =
                traceShot(camera.origin, far, state.egonShooter?.let(::setOf) ?: emptySet())?.point
                    ?: far
            for (index in state.beams.indices) {
                val beam = state.beams[index]
                if (beam.sprite == EGON_SPRITE) {
                    state.beams[index] =
                        beam.copy(born = time, life = 0.1, start = start, end = end)
                }
            }
        }

        val origins = entities.associate { it.number to it.origin() }
        for (trail in state.trails) {
            while (trail.points.firstOrNull()?.expires?.let { it < time } == true) {
                trail.points.removeFirst()
            }
            val origin = origins[trail.entity]
            if (origin == null) {
                trail.head = null
                continue
            }
            trail.head = origin.cpy()
            val last = trail.points.lastOrNull()?.origin
            if (last == null || last.dst(origin) >= TRAIL_STEP) {
                trail.points.addLast(TrailPoint(origin.cpy(), time + trail.life))
                while (trail.points.size > MAX_TRAIL_POINTS) trail.points.removeFirst()
            }
        }
        state.trails.removeAll { it.head == null && it.points.isEmpty() }
    }

    fun snapshot(): EffectState = state.copy()

    private fun resetRuntime() {
        viewEye = Vector3.Zero
        activeHull = null
        activeModels = emptyMap()
        activeEntities = emptyList()
        activeMaxClients = 0
    }

    private fun stepDots(
        time: Double,
        dt: Float,
    ) {
        state.dots.removeAll { it.die < time }
        if (state.dots.isEmpty()) return
        val pull = dt * GRAVITY * 0.05f
        val kept = ArrayList<DotEffect>(state.dots.size)
        for (dot in state.dots) {
            val origin =
                Vector3(
                    dot.origin.x + dot.velocity.x * dt,
                    dot.origin.y + dot.velocity.y * dt,
                    dot.origin.z + dot.velocity.z * dt,
                )
            val velocity = Vector3(dot.velocity)
            var ramp = dot.ramp
            var color = dot.color
            var die = dot.die
            var hidden = dot.hidden
            var randomState = dot.randomState
            when (dot.motion) {
                DotMotion.Gravity -> velocity.z -= pull * 20f
                DotMotion.SlowGravity -> velocity.z -= pull
                DotMotion.Explode -> {
                    ramp += dt * 10f
                    val next = RAMP1.getOrNull(ramp.toInt())
                    if (next == null) die = time else color = next
                    velocity.x += velocity.x * dt * 4f
                    velocity.y += velocity.y * dt * 4f
                    velocity.z += velocity.z * dt * 4f
                    velocity.z -= pull
                }
                DotMotion.Explode2 -> {
                    ramp += dt * 15f
                    val next = RAMP2.getOrNull(ramp.toInt())
                    if (next == null) die = time else color = next
                    velocity.x -= velocity.x * dt
                    velocity.y -= velocity.y * dt
                    velocity.z -= velocity.z * dt
                    velocity.z -= pull
                }
                DotMotion.Flicker -> {
                    ramp += dt * 10f
                    if (ramp >= SPARK_RAMP.size) ramp = 0f
                    color = SPARK_RAMP[ramp.toInt().coerceIn(0, SPARK_RAMP.lastIndex)]
                    velocity.x -= velocity.x * dt * 0.5f
                    velocity.y -= velocity.y * dt * 0.5f
                    velocity.z -= velocity.z * dt * 0.5f
                    velocity.z -= pull * 5f
                    val random = Random(dot.randomState)
                    hidden = random.long(0, 3) != 0
                    randomState = random.state
                }
            }
            kept.add(
                dot.copy(
                    origin = origin,
                    velocity = velocity,
                    ramp = ramp,
                    color = color,
                    die = die,
                    hidden = hidden,
                    randomState = randomState,
                ),
            )
        }
        state.dots.clear()
        state.dots.addAll(kept)
    }

    private fun stepModelEffects(
        time: Double,
        dt: Float,
    ) {
        if (state.modelEffects.isEmpty()) return
        val kept = ArrayList<ModelEffect>(state.modelEffects.size)
        val pull = -dt * GRAVITY
        for (effect in state.modelEffects) {
            val remaining = (effect.born + effect.life - time).toFloat()
            var amount = effect.amount
            if (remaining < 0f) {
                if (!effect.fades) continue
                amount = effect.baseAmount * (1f + remaining * effect.fadeSpeed)
                if (amount <= 0f) continue
            }
            val from = effect.origin
            val velocity = Vector3(effect.velocity)
            var origin =
                Vector3(
                    from.x + velocity.x * dt,
                    from.y + velocity.y * dt,
                    from.z + velocity.z * dt,
                )
            val angles = Vector3(effect.angles)
            if (effect.rotates) {
                angles.x += effect.spin.x * dt
                angles.y += effect.spin.y * dt
                angles.z += effect.spin.z * dt
            }
            var collides = effect.collides
            var gravity = effect.gravity
            var slowGravity = effect.slowGravity
            var rotates = effect.rotates
            if (collides) {
                val hit = activeHull?.trace(from, origin)
                if (hit != null && hit.fraction < 1f) {
                    val f = hit.fraction * dt
                    origin =
                        Vector3(
                            from.x + velocity.x * f,
                            from.y + velocity.y * f,
                            from.z + velocity.z * f,
                        )
                    var damp = effect.bounceFactor
                    if (gravity || slowGravity) {
                        damp *= 0.5f
                        if (hit.normal.z > 0.9f && velocity.z <= 0f && velocity.z >= pull * 3f) {
                            damp = 0f
                            collides = false
                            gravity = false
                            slowGravity = false
                            rotates = false
                            angles.x = 0f
                            angles.z = 0f
                        }
                    }
                    if (damp != 0f) {
                        val projection = velocity.dot(hit.normal)
                        velocity.sub(Vector3(hit.normal).scl(2f * projection))
                        angles.y = -angles.y
                    }
                    if (damp != 1f) {
                        velocity.scl(damp)
                        angles.scl(0.9f)
                    }
                }
            }
            if (gravity) {
                velocity.z += pull
            } else if (slowGravity) {
                velocity.z += pull * 0.5f
            }
            kept.add(
                effect.copy(
                    origin = origin,
                    velocity = velocity,
                    angles = angles,
                    collides = collides,
                    gravity = gravity,
                    slowGravity = slowGravity,
                    rotates = rotates,
                    amount = amount,
                ),
            )
        }
        state.modelEffects.clear()
        state.modelEffects.addAll(kept)
    }

    private fun stepSparkShowers(
        time: Double,
        dt: Float,
    ) {
        if (state.sparkShowers.isEmpty()) return
        val glints = ArrayList<Vector3>()
        val kept = ArrayList<SparkShowerEffect>(state.sparkShowers.size)
        val pull = -dt * GRAVITY
        for (shower in state.sparkShowers) {
            var die = shower.die
            if (die < time) continue
            val from = shower.origin
            val velocity = Vector3(shower.velocity)
            var collides = shower.collides
            var slowGravity = shower.slowGravity
            var nextGlint = shower.nextGlint
            var remaining = shower.remaining
            if (time >= nextGlint) {
                glints.add(from.cpy())
                remaining -= 0.1f
                if (remaining <= 0f) {
                    die = time
                } else {
                    die = time + 0.5
                    nextGlint = time + 0.1
                }
            }
            var origin =
                Vector3(
                    from.x + velocity.x * dt,
                    from.y + velocity.y * dt,
                    from.z + velocity.z * dt,
                )
            if (collides) {
                val hit = activeHull?.trace(from, origin)
                if (hit != null && hit.fraction < 1f) {
                    val f = hit.fraction * dt
                    origin =
                        Vector3(
                            from.x + velocity.x * f,
                            from.y + velocity.y * f,
                            from.z + velocity.z * f,
                        )
                    var damp = 0.5f
                    if (hit.normal.z > 0.9f && velocity.z <= 0f && velocity.z >= pull * 3f) {
                        damp = 0f
                        collides = false
                        slowGravity = false
                    }
                    if (damp != 0f) {
                        val projection = velocity.dot(hit.normal)
                        velocity.sub(Vector3(hit.normal).scl(2f * projection))
                    }
                    if (damp != 1f) velocity.scl(damp)
                }
            }
            if (slowGravity) velocity.z += pull * 0.5f
            kept.add(
                shower.copy(
                    origin = origin,
                    velocity = velocity,
                    die = die,
                    remaining = remaining,
                    nextGlint = nextGlint,
                    collides = collides,
                    slowGravity = slowGravity,
                ),
            )
        }
        state.sparkShowers.clear()
        state.sparkShowers.addAll(kept)
        for (origin in glints) {
            val random = Random(mix(time.toRawBits(), state.nextId))
            val scale = random.float(0.5f, 1f)
            addRicochetSprite(origin, scale, time)
            addSparkStreaks(origin, 8, -200f, 200f, time, random.next())
        }
    }

    private fun traceShot(
        start: Vector3,
        end: Vector3,
        skip: Set<Int>,
    ): ShotHit? {
        var best: ShotHit? = null
        fun offer(hit: ShotHit) {
            val fraction = hit.fraction
            if (fraction < 1f && (best?.fraction?.let { fraction < it } ?: true)) {
                best = hit
            }
        }
        val world = activeHull
        if (world != null) {
            (val fraction, val point = end, val normal) = world.trace(start, end)
            offer(
                ShotHit(
                    fraction = fraction,
                    point = point,
                    normal = normal,
                    brush = true,
                    player = null,
                    material = world.material(0, start, end),
                    renderMode = 0,
                    entity = 0,
                ),
            )
        }
        for (entity in activeEntities) {
            val number = entity.number
            val player = number in 1..activeMaxClients
            if (player) {
                if (
                    number in skip ||
                        entity.intField("solid") == 0 ||
                        entity.intField("iuser1") != 0
                ) {
                    continue
                }
                val origin = entity.origin()
                val min =
                    floatArrayOf(
                        origin.x - 16f,
                        origin.y - 16f,
                        origin.z - 36f,
                    )
                val max =
                    floatArrayOf(
                        origin.x + 16f,
                        origin.y + 16f,
                        origin.z + 36f,
                    )
                val fraction = enterBox(start, end, min, max)
                if (fraction != null) {
                    val at =
                        Vector3(
                            start.x + (end.x - start.x) * fraction,
                            start.y + (end.y - start.y) * fraction,
                            start.z + (end.z - start.z) * fraction,
                        )
                    offer(
                        ShotHit(
                            fraction = fraction,
                            point = at,
                            normal = Vector3.Zero,
                            brush = false,
                            player = number,
                            material = 'F'.code,
                            renderMode = 0,
                            entity = 0,
                        ),
                    )
                }
            } else if (entity.intField("solid") == SOLID_BSP && world != null) {
                val modelName = activeModels[entity.intField("modelindex")]?.replace('\\', '/')
                val model = modelName?.takeIf { it.startsWith("*") }?.substring(1)?.toIntOrNull()
                if (model != null) {
                    val origin = entity.origin()
                    val localStart = Vector3(start).sub(origin)
                    val localEnd = Vector3(end).sub(origin)
                    (val fraction, val endPoint = end, val normal) =
                        world.trace(localStart, localEnd, model)
                    val at = Vector3(endPoint).add(origin)
                    offer(
                        ShotHit(
                            fraction = fraction,
                            point = at,
                            normal = normal,
                            brush = true,
                            player = null,
                            material = null,
                            renderMode = entity.intField("rendermode"),
                            entity = number,
                        ),
                    )
                }
            }
        }
        return best
    }

    private fun enterBox(
        start: Vector3,
        end: Vector3,
        min: FloatArray,
        max: FloatArray,
    ): Float? {
        var near = 0f
        var far = 1f
        val from = floatArrayOf(start.x, start.y, start.z)
        val to = floatArrayOf(end.x, end.y, end.z)
        for (axis in 0..2) {
            val d = to[axis] - from[axis]
            if (abs(d) < 1e-9f) {
                if (from[axis] < min[axis] || from[axis] > max[axis]) return null
                continue
            }
            val a = (min[axis] - from[axis]) / d
            val b = (max[axis] - from[axis]) / d
            near = max(near, min(a, b))
            far = min(far, max(a, b))
            if (near > far) return null
        }
        return near
    }

    private fun fireBullets(
        entity: Int,
        source: Vector3,
        forward: Vector3,
        right: Vector3,
        up: Vector3,
        spreadX: Float,
        spreadY: Float,
        shots: Int,
        distance: Float,
        tracerEvery: Int,
        mp5: Boolean,
        buckshot: Boolean,
        born: Double,
        seed: Long,
    ) {
        val random = Random(seed)
        repeat(shots) {
            var x = 1f
            var y = 1f
            if (buckshot) {
                do {
                    x = random.float(-0.5f, 0.5f) + random.float(-0.5f, 0.5f)
                    y = random.float(-0.5f, 0.5f) + random.float(-0.5f, 0.5f)
                } while (x * x + y * y > 1f)
            }
            val direction =
                Vector3(forward)
                    .add(Vector3(right).scl(spreadX * x))
                    .add(Vector3(up).scl(spreadY * y))
            val far = Vector3(source).add(Vector3(direction).scl(distance))
            val hitShot = traceShot(source, far, setOf(entity))
            val reached = hitShot?.point ?: far
            val drawn =
                if (tracerEvery > 0) {
                    val count = state.tracerCounts[entity] ?: 0
                    state.tracerCounts[entity] = count + 1
                    count % tracerEvery == 0
                } else {
                    false
                }
            val tracer = drawn && tracerEvery != 1
            if (drawn) {
                val tracerSeed = random.next()
                val baseStart =
                    if (entity in 1..activeMaxClients) {
                        Vector3(
                            source.x + right.x * 2f + forward.x * 16f,
                            source.y + right.y * 2f + forward.y * 16f,
                            source.z - 4f + right.z * 2f + forward.z * 16f,
                        )
                    } else {
                        Vector3(source)
                    }
                addTracer(baseStart, reached, born, tracerSeed)
            }

            if (hitShot != null) {
                (val point, val brush, val material, val renderMode, val hitEntity = entity) =
                    hitShot
                val materialCode =
                    if (buckshot || (mp5 && tracer)) {
                        null
                    } else {
                        material ?: 'C'.code
                    }
                if (materialCode != null) random.skip(2)
                if (brush && !(mp5 && tracer)) {
                    gunshotDecal(point, born, random, renderMode, hitEntity)
                }
            }
        }
    }

    private fun shootDecal(
        number: Int,
        decalName: String?,
        entity: Int,
        origin: Vector3,
        modelName: String?,
        map: Boolean,
    ) {
        var model: Int? = null
        var localOrigin = Vector3(origin)
        if (entity != 0) {
            val target =
                activeEntities.firstOrNull { [entityNumber] -> entityNumber == entity } ?: return

            val modelPath =
                (modelName ?: activeModels[target.intField("modelindex")]?.replace('\\', '/'))
                    ?.takeIf { it.startsWith("*") } ?: return
            val modelIndex = modelPath.substring(1).toIntOrNull() ?: return

            model = modelIndex
            localOrigin = Vector3(origin).sub(target.origin())
        }

        if (state.decals.size >= MAX_DECALS) state.decals.removeAt(0)
        state.decals.add(
            DecalEffect(
                id = state.nextDecalId++,
                number = number,
                name = decalName,
                model = model,
                entity = entity,
                origin = localOrigin,
                map = map,
            ),
        )
        state.decalRevision++
    }

    private fun tempDecal(
        kind: Int,
        body: ByteArray,
        decalNames: Map<Int, String>,
    ) {
        val origin = body.vectorAt(0)
        var number = 0
        var entity = 0
        var modelName: String? = null
        when (kind) {
            TE_WORLD_DECAL -> number = body.byteAt(6)
            TE_WORLD_DECAL_HIGH -> number = body.byteAt(6) + 256
            TE_DECAL -> {
                number = body.byteAt(6)
                entity = body.shortAt(7)
            }
            TE_DECAL_HIGH -> {
                number = body.byteAt(6) + 256
                entity = body.shortAt(7)
            }
            TE_GUNSHOT_DECAL -> {
                number = body.byteAt(8)
                entity = body.shortAt(6)
            }
            TE_BSP_DECAL -> {
                val rawEntity = body.shortAt(8)
                if (rawEntity != 0) {
                    modelName = activeModels[body.shortAt(10)]?.replace('\\', '/')
                }
                number = body.shortAt(6) and 0xFFFF
                entity = rawEntity
            }
        }

        val targetEntity = if (entity < 0) 0 else entity
        shootDecal(
            number,
            decalNames[number],
            targetEntity,
            origin,
            modelName,
            kind == TE_BSP_DECAL,
        )
    }

    private fun addTracer(
        start: Vector3,
        end: Vector3,
        born: Double,
        seed: Long,
    ) {
        val delta = Vector3(end).sub(start)
        val length = delta.len()
        if (length <= 0f) return
        val direction = Vector3(delta).scl(1f / length)
        val offset = 30f + Random(seed).float(-10f, 9f)
        val origin = Vector3(start).add(Vector3(direction).scl(offset))
        state.streaks.add(
            StreakEffect(
                origin = origin,
                velocity = Vector3(direction).scl(TRACER_SPEED),
                color = Vector3(0.4f, 0.4f, 0.2f),
                width = 1.5f,
                alpha = 1f,
                lengthFactor = TRACER_LENGTH,
                born = born,
                die = born + length / TRACER_SPEED,
            ),
        )
    }

    private fun gunshotDecal(
        hit: Vector3,
        born: Double,
        random: Random,
        renderMode: Int,
        entity: Int,
    ) {
        val seed = mix(random.state, 0xd5)
        val decalName = if (renderMode != 0) "{bproof1" else SHOT_DECALS[random.long(0, 4)]

        random.skip()
        bulletImpact(hit, born, seed)
        shootDecal(0, decalName, entity, hit, null, false)
    }

    private fun bulletImpact(
        hit: Vector3,
        born: Double,
        seed: Long,
    ) {
        val random = Random(seed)
        val distance = viewEye.dst(hit).coerceAtMost(1000f)
        val quantity = ((1000f - distance) / 100f).toInt().coerceAtLeast(1)
        val color = (30 * quantity / 100) and 0xFF
        addSparkStreaks(hit, 2, -200f, 200f, born, random.next())
        val die = born + 0.5
        repeat(quantity * 4) {
            if (particlesFull()) return
            val heading =
                Vector3(
                    random.float(-1f, 1f),
                    random.float(-1f, 1f),
                    random.float(-1f, 1f),
                )
            val speed = random.float(50f, 100f)
            val dotSeed = random.next()
            state.dots.add(
                DotEffect(
                    origin = hit.cpy(),
                    color = color,
                    velocity = Vector3(heading).scl(speed),
                    motion = DotMotion.Gravity,
                    ramp = 0f,
                    die = die,
                    hidden = false,
                    randomState = dotSeed,
                ),
            )
        }
    }

    private fun addGlow(
        origin: Vector3,
        scale: Float,
        brightness: Float,
        life: Float,
        born: Double,
    ) {
        state.nextId++
        state.sprites.add(
            SpriteEffect(
                sprite = GLOW_SPRITE,
                origin = origin.cpy(),
                born = born,
                life = life.toDouble(),
                scale = scale,
                alpha = brightness.coerceIn(0f, 1f),
                additive = true,
                fadeDuration = 2f,
                glow = true,
                steady = true,
            ),
        )
    }

    private fun addBalls(
        random: Random,
        start: Vector3,
        toward: Vector3,
        count: Int,
        life: Float,
        spread: Float,
        speed: Float,
        born: Double,
    ) {
        val size = random.float(10f, 20f) / 100f
        val seed = random.next()
        addSpriteTrail(start, toward, count, life, size, spread, speed, born, seed)
    }

    private fun addSpriteTrail(
        start: Vector3,
        toward: Vector3,
        count: Int,
        life: Float,
        size: Float,
        spread: Float,
        speed: Float,
        born: Double,
        seed: Long,
    ) {
        if (count <= 0) return
        val delta = Vector3(toward).sub(start)
        val length = delta.len()
        val direction = if (length > 0f) Vector3(delta).scl(1f / length) else Vector3.Zero
        val spreadScale = spread / 256f
        val random = Random(seed)
        for (index in 0 until count) {
            state.nextId++
            val along = if (index == 0) 0f else index.toFloat() / (count - 1)
            val origin = Vector3(start).add(Vector3(delta).scl(along))
            val velocity =
                Vector3(direction)
                    .scl(speed)
                    .add(
                        Vector3(
                                random.float(-127f, 128f),
                                random.float(-127f, 128f),
                                random.float(-127f, 128f),
                            )
                            .scl(spreadScale),
                    )
            val frame = random.next().toFloat()
            val ballLife = life + random.float(0f, 4f)
            state.sprites.add(
                SpriteEffect(
                    sprite = GLOW_SPRITE,
                    origin = origin,
                    born = born,
                    life = ballLife.toDouble(),
                    velocity = velocity,
                    scale = size,
                    additive = true,
                    frame = frame,
                    gravity = 400f,
                    randomFrame = true,
                    fadeDuration = 2f,
                    glow = true,
                    steady = true,
                    collides = true,
                    stepped = true,
                ),
            )
        }
    }

    private fun ejectShell(
        model: String,
        velocity: Vector3,
        eye: Vector3,
        forward: Vector3,
        right: Vector3,
        up: Vector3,
        forwardScale: Float,
        rightScale: Float,
        yaw: Float,
        born: Double,
        random: Random,
    ) {
        val across = random.float(50f, 70f)
        val lift = random.float(100f, 150f)
        val seed = random.next()
        val spinRandom = Random(seed)
        state.nextId++
        val origin =
            Vector3(eye)
                .add(Vector3(up).scl(-12f))
                .add(Vector3(forward).scl(forwardScale))
                .add(Vector3(right).scl(rightScale))
        val shellVelocity =
            Vector3(velocity)
                .add(Vector3(right).scl(across))
                .add(Vector3(up).scl(lift))
                .add(Vector3(forward).scl(25f))
        state.modelEffects.add(
            ModelEffect(
                model = model,
                origin = origin,
                velocity = shellVelocity,
                angles = Vector3(0f, yaw, 0f),
                spin =
                    Vector3(
                        spinRandom.float(-255f, 255f),
                        spinRandom.float(-255f, 255f),
                        spinRandom.float(-255f, 255f),
                    ),
                born = born,
                life = 2.5,
            ),
        )
    }

    private fun blood(
        body: ByteArray,
        time: Double,
        models: Map<Int, String>,
    ) {
        val origin = body.vectorAt(0)
        val spray = spritePath(models, body.shortAt(6))
        val drop = spritePath(models, body.shortAt(8))
        val color = body.byteAt(10)
        val size = body.byteAt(11).toFloat()
        val random = Random(mix(mix(time.toRawBits(), state.nextId), 0x7e))
        val impact = (color + random.long(1, 3)) and 0xFF

        if (spray != null) {
            val lift = random.float(2f, 4f)
            val id = state.nextId++
            val entityRandom = Random(mix(time.toRawBits(), id))
            val scale = entityRandom.float(size / 25f, size / 35f)
            entityRandom.skip()
            state.sprites.add(
                SpriteEffect(
                    sprite = spray,
                    origin = Vector3(origin.x, origin.y, origin.z + lift),
                    born = time,
                    life = 0.25,
                    scale = scale,
                    alpha = 250f / 255f,
                    paletteColor = impact,
                    animate = true,
                ),
            )
        }

        if (drop != null) {
            val splatter = size.toInt() + random.long(1, 8) + random.long(1, 8)
            repeat(splatter) {
                val id = state.nextId++
                val entityRandom = Random(mix(time.toRawBits(), id))
                val scale = entityRandom.float(size / 15f, size / 25f)
                val velocity =
                    Vector3(
                        entityRandom.float(-96f, 95f),
                        entityRandom.float(-96f, 95f),
                        entityRandom.float(-32f, 95f),
                    )
                entityRandom.skip(3)
                val frame = entityRandom.next().toFloat()
                val life = entityRandom.float(1f, 3f)
                entityRandom.skip()
                state.sprites.add(
                    SpriteEffect(
                        sprite = drop,
                        origin = origin.cpy(),
                        born = time,
                        life = life.toDouble(),
                        velocity = velocity,
                        scale = scale,
                        alpha = 250f / 255f,
                        paletteColor = (impact - 1) and 0xFF,
                        frame = frame,
                        gravity = 400f,
                        randomFrame = true,
                    ),
                )
            }
        }
    }

    private fun gunshot(
        body: ByteArray,
        time: Double,
        random: Random,
    ) {
        val origin = body.vectorAt(0)
        random.long(0, 4)
        val seed = random.next()
        addEffectDots(origin, Vector3.Zero, 0, 20, time, seed)
    }

    private fun explosion(
        body: ByteArray,
        time: Double,
        random: Random,
        spriteFrames: (String) -> Int?,
    ) {
        val origin = body.vectorAt(0)
        val info = spriteInfo(activeModels, spriteFrames, body.shortAt(6))
        val scale = body.byteAt(8) * 0.1f
        val framerate = body.byteAt(9).toFloat()
        val flags = body.byteAt(10)
        if (info != null) {
            val rate = if (framerate == 0f) 10f else framerate
            val life = ((info.frames - 1).coerceAtLeast(0) / rate).toDouble()
            state.nextId++
            state.sprites.add(
                SpriteEffect(
                    sprite = info.model,
                    origin = Vector3(origin.x, origin.y, origin.z + 10f),
                    born = time,
                    life = life,
                    velocity = Vector3(0f, 0f, 8f),
                    scale = scale,
                    alpha = if ((flags and NO_ADDITIVE) != 0) 1f else 180f / 255f,
                    additive = (flags and NO_ADDITIVE) == 0,
                    frameRate = rate,
                ),
            )
        }

        if (scale != 0f && (flags and NO_PARTICLES) == 0) {
            addFlickerDots(origin, time, random.next())
        }

        if ((flags and NO_LIGHTS) == 0) {
            addLight(
                DynamicLight(
                    origin = origin,
                    radius = 200f,
                    color = Vector3(250f, 250f, 150f),
                    modelsOnly = false,
                ),
                time,
                0.01,
                800f,
            )
            addLight(
                DynamicLight(
                    origin = origin.cpy(),
                    radius = 150f,
                    color = Vector3(255f, 190f, 40f),
                    modelsOnly = false,
                ),
                time,
                1.0,
                200f,
            )
        }

        if ((flags and NO_SOUND) == 0) random.long(0, 2)
    }

    private fun smoke(
        body: ByteArray,
        time: Double,
        random: Random,
        spriteFrames: (String) -> Int?,
    ) {
        val origin = body.vectorAt(0)
        val info = spriteInfo(activeModels, spriteFrames, body.shortAt(6)) ?: return
        val scale = body.byteAt(8) * 0.1f
        val framerate = body.byteAt(9)
        val rate = if (framerate == 0) 10f else framerate.toFloat()
        val grey = random.long(20, 35)

        state.nextId++
        state.sprites.add(
            SpriteEffect(
                sprite = info.model,
                origin = Vector3(origin.x, origin.y, origin.z + 20f),
                born = time,
                life = ((info.frames - 1).coerceAtLeast(0) / rate).toDouble(),
                velocity = Vector3(0f, 0f, 30f),
                scale = scale,
                color = Vector3(grey / 255f, grey / 255f, grey / 255f),
                frameRate = rate,
            ),
        )
    }

    private fun spriteEntity(
        body: ByteArray,
        time: Double,
        spriteFrames: (String) -> Int?,
    ) {
        val origin = body.vectorAt(0)
        val info = spriteInfo(activeModels, spriteFrames, body.shortAt(6)) ?: return
        val scale = body.byteAt(8) * 0.1f
        val brightness = body.byteAt(9)
        val rate = 10f

        state.nextId++
        state.sprites.add(
            SpriteEffect(
                sprite = info.model,
                origin = origin,
                born = time,
                life = ((info.frames - 1).coerceAtLeast(0) / rate).toDouble(),
                scale = scale,
                alpha = brightness / 255f,
                additive = true,
                frameRate = rate,
            ),
        )
    }

    private fun modelEntity(
        body: ByteArray,
        time: Double,
        random: Random,
    ) {
        val origin = body.vectorAt(0)
        val velocity = body.vectorAt(6)
        val yaw = body.byteAt(12) * 360f / 256f
        val model = activeModels[body.shortAt(13)] ?: return
        val life = body.byteAt(16) * 0.1f
        val spinRandom = Random(random.next())
        val spin =
            Vector3(
                spinRandom.float(-255f, 255f),
                spinRandom.float(-255f, 255f),
                spinRandom.float(-255f, 255f),
            )
        state.nextId++
        state.modelEffects.add(
            ModelEffect(
                model = model,
                origin = origin,
                velocity = velocity,
                angles = Vector3(0f, yaw, 0f),
                spin = spin,
                born = time,
                life = life.toDouble(),
            ),
        )
    }

    private fun breakModel(
        body: ByteArray,
        time: Double,
        random: Random,
        spriteFrames: (String) -> Int?,
    ) {
        val origin = body.vectorAt(0)
        val size = body.vectorAt(6)
        val velocity = body.vectorAt(12)
        val spread = body.byteAt(18) * 10f
        val model = activeModels[body.shortAt(19)] ?: return
        val countRaw = body.byteAt(21)
        val life = body.byteAt(22) * 0.1f
        val flags = body.byteAt(23)
        val frames = spriteFrames(model) ?: 1
        val count =
            if (countRaw == 0) {
                    ((size.x * size.y + size.y * size.z + size.z * size.x) /
                            (3f * SHARD_SIZE * SHARD_SIZE))
                        .toInt()
                } else {
                    countRaw
                }
                .coerceIn(0, 100)
        val kind = flags and 0x4f
        val seeThrough = kind == 0x01 || (flags and 0x20) != 0
        val world = activeHull
        val breakRandom = Random(random.next())

        repeat(count) {
            var spot: Vector3? = null
            repeat(4) {
                if (spot == null) {
                    val candidate =
                        Vector3(
                            origin.x + breakRandom.float(-0.5f, 0.5f) * size.x,
                            origin.y + breakRandom.float(-0.5f, 0.5f) * size.y,
                            origin.z + breakRandom.float(-0.5f, 0.5f) * size.z,
                        )
                    if (world == null || world.contents(candidate) != SOLID) {
                        spot = candidate
                    }
                }
            }
            val at = spot ?: return@repeat
            breakRandom.long(0, (frames - 1).coerceAtLeast(0))
            val gibBody = breakRandom.long(0, 255)
            val rotate = breakRandom.long(0, 255) < 200
            val spin =
                if (rotate) {
                    Vector3(
                        breakRandom.float(-256f, 255f),
                        breakRandom.float(-256f, 255f),
                        breakRandom.float(-256f, 255f),
                    )
                } else {
                    Vector3.Zero.cpy()
                }
            val amount = if (seeThrough) 128f / 255f else 1f
            val gibVelocity =
                Vector3(
                    velocity.x + breakRandom.float(-spread, spread),
                    velocity.y + breakRandom.float(-spread, spread),
                    velocity.z + breakRandom.float(0f, spread),
                )
            val gibLife = life + breakRandom.float(0f, 1f)
            breakRandom.next()
            state.nextId++
            state.modelEffects.add(
                ModelEffect(
                    model = model,
                    origin = at,
                    velocity = gibVelocity,
                    angles = Vector3.Zero.cpy(),
                    spin = spin,
                    born = time,
                    life = gibLife.toDouble(),
                    body = gibBody,
                    collides = true,
                    gravity = false,
                    slowGravity = true,
                    rotates = rotate,
                    fades = true,
                    fadeSpeed = 0.5f,
                    amount = amount,
                    baseAmount = amount,
                ),
            )
        }
    }

    private fun spriteSpray(
        body: ByteArray,
        time: Double,
        spriteFrames: (String) -> Int?,
    ) {
        val origin = body.vectorAt(0)
        val direction = body.vectorAt(6)
        val info = spriteInfo(activeModels, spriteFrames, body.shortAt(12)) ?: return
        val count = body.byteAt(14)
        val speed = body.byteAt(15).toFloat()
        val noise = (body.byteAt(16) / 100f).coerceAtMost(1f)
        repeat(count) {
            val random = Random(mix(time.toRawBits(), state.nextId++))
            val heading =
                Vector3(
                    direction.x + random.float(-noise, noise),
                    direction.y + random.float(-noise, noise),
                    direction.z + random.float(0f, noise),
                )
            val velocity = Vector3(heading).scl(random.float(speed * 0.8f, speed * 1.2f))
            val frame = random.long(0, (info.frames - 1).coerceAtLeast(0)).coerceAtLeast(0)
            state.sprites.add(
                SpriteEffect(
                    sprite = info.model,
                    origin = origin.cpy(),
                    born = time,
                    life = 0.35,
                    velocity = velocity,
                    scale = 0.5f,
                    frame = frame.toFloat(),
                    gravity = GRAVITY * 0.5f,
                    fadeDuration = 0.5f,
                    steady = true,
                ),
            )
        }
    }

    private fun sparks(
        body: ByteArray,
        time: Double,
    ) {
        val origin = body.vectorAt(0)
        val random = Random(mix(time.toRawBits(), state.nextId++))
        val velocity =
            Vector3(
                random.float(-300f, 300f),
                random.float(-300f, 300f),
                random.float(-200f, 200f),
            )
        val life = random.float(0.5f, 1.5f)
        state.sparkShowers.add(
            SparkShowerEffect(
                origin = origin,
                velocity = velocity,
                die = time + 0.5,
                remaining = life,
                nextGlint = time,
            ),
        )
    }

    private fun armorRicochet(
        body: ByteArray,
        time: Double,
        random: Random,
    ) {
        val origin = body.vectorAt(0)
        val scale = body.byteAt(6) * 0.1f
        addRicochetSprite(origin, scale, time)
        random.long(0, 4)
    }

    private fun gunshotDecalImpact(
        body: ByteArray,
        time: Double,
        random: Random,
    ) {
        val origin = body.vectorAt(0)
        val seed = random.next()
        bulletImpact(origin, time, seed)
        if (random.long(0, 0x7fff) < 0x3fff) {
            random.long(0, 4)
        }
    }

    private fun spriteInfo(
        models: Map<Int, String>,
        spriteFrames: (String) -> Int?,
        index: Int,
    ): SpriteInfo? {
        val model = spritePath(models, index) ?: return null
        val frames = spriteFrames(model) ?: return null
        return SpriteInfo(model, frames)
    }

    private fun addEffectDots(
        origin: Vector3,
        direction: Vector3,
        color: Int,
        count: Int,
        time: Double,
        seed: Long,
    ) {
        val random = Random(seed)
        repeat(count) {
            if (particlesFull()) return
            val shade = (color and 7.inv()) + random.long(0, 7)
            val die = time + random.float(0.1f, 0.4f)
            val at =
                Vector3(
                    origin.x + random.float(-8f, 8f),
                    origin.y + random.float(-8f, 8f),
                    origin.z + random.float(-8f, 8f),
                )
            val dotSeed = random.next()
            state.dots.add(
                DotEffect(
                    origin = at,
                    color = shade and 0xFF,
                    velocity = Vector3(direction).scl(15f),
                    motion = DotMotion.SlowGravity,
                    ramp = 0f,
                    die = die,
                    hidden = false,
                    randomState = dotSeed,
                ),
            )
        }
    }

    private fun addFlickerDots(
        origin: Vector3,
        time: Double,
        seed: Long,
    ) {
        val random = Random(seed)
        val die = time + 2.0
        repeat(15) {
            if (particlesFull()) return
            val velocity =
                Vector3(
                    random.float(-32f, 32f),
                    random.float(-32f, 32f),
                    random.float(80f, 143f),
                )
            val dotSeed = random.next()
            state.dots.add(
                DotEffect(
                    origin = origin.cpy(),
                    color = 254,
                    velocity = velocity,
                    motion = DotMotion.Flicker,
                    ramp = 0f,
                    die = die,
                    hidden = false,
                    randomState = dotSeed,
                ),
            )
        }
    }

    private fun addSparkStreaks(
        origin: Vector3,
        count: Int,
        low: Float,
        high: Float,
        time: Double,
        seed: Long,
    ) {
        val random = Random(seed)
        repeat(count) {
            if (particlesFull()) return
            val velocity =
                Vector3(
                    random.float(low, high),
                    random.float(low, high),
                    random.float(low, high),
                )
            val life = random.float(0.1f, 0.5f)
            state.streaks.add(
                StreakEffect(
                    origin = origin.cpy(),
                    velocity = velocity,
                    color = Vector3(STREAK_RED / 255f, STREAK_GREEN / 255f, STREAK_BLUE / 255f),
                    width = 0.5f,
                    alpha = 1f,
                    lengthFactor = 0.5f,
                    born = time,
                    die = time + life,
                    spark = true,
                ),
            )
        }
    }

    private fun addRicochetSprite(
        origin: Vector3,
        scale: Float,
        time: Double,
    ) {
        val random = Random(mix(time.toRawBits(), state.nextId++))
        val roll = 45f * random.long(0, 7)
        state.sprites.add(
            SpriteEffect(
                sprite = RICOCHET_SPRITE,
                origin = origin.cpy(),
                born = time,
                life = 0.0,
                scale = scale,
                alpha = 200f / 255f,
                additive = true,
                fadeDuration = 0.125f,
                glow = true,
                steady = true,
                roll = roll,
            ),
        )
    }

    private fun particlesFull(): Boolean =
        state.dots.size + state.streaks.count { it.spark } >= MAX_PARTICLES

    private fun dlight(
        body: ByteArray,
        time: Double,
    ) {
        val origin = body.vectorAt(0)
        val radius = body.byteAt(6) * 10f
        val color =
            Vector3(
                body.byteAt(7).toFloat(),
                body.byteAt(8).toFloat(),
                body.byteAt(9).toFloat(),
            )
        val life = body.byteAt(10) * 0.1
        val decay = body.byteAt(11) * 10f
        addLight(
            DynamicLight(origin, radius, color, modelsOnly = false),
            time,
            life,
            decay,
        )
    }

    private fun elight(
        body: ByteArray,
        time: Double,
    ) {
        val origin = body.vectorAt(2)
        val radius = body.shortAt(8) / 8f
        val color =
            Vector3(
                body.byteAt(10).toFloat(),
                body.byteAt(11).toFloat(),
                body.byteAt(12).toFloat(),
            )
        val life = body.byteAt(13) * 0.1
        val decay = body.shortAt(14) / 8f
        addLight(
            DynamicLight(origin, radius, color, modelsOnly = true),
            time,
            life,
            decay,
        )
    }

    private fun addLight(
        light: DynamicLight,
        time: Double,
        life: Double,
        decay: Float,
    ) {
        state.lights.add(TimedLight(light, time, time + life, decay))
    }

    private fun beamPoints(
        body: ByteArray,
        time: Double,
        models: Map<Int, String>,
    ) {
        val start = body.vectorAt(0)
        val end = body.vectorAt(6)
        val sprite = spritePath(models, body.shortAt(12)) ?: return
        val life = body.byteAt(16) * 0.1
        val width = body.byteAt(17) * 0.1f
        val brightness = body.byteAt(22) / 255f
        val color =
            Vector3(
                body.byteAt(19) / 255f * brightness,
                body.byteAt(20) / 255f * brightness,
                body.byteAt(21) / 255f * brightness,
            )
        state.beams.add(
            BeamEffect(
                sprite = sprite,
                start = start,
                end = end,
                width = width,
                color = color,
                born = time,
                life = life,
                scroll = body.byteAt(23) * 0.1f,
                startFrame = body.byteAt(14).toFloat(),
                frameRate = body.byteAt(15).toFloat(),
            ),
        )
    }

    private fun tempTracer(
        body: ByteArray,
        time: Double,
    ) {
        val start = body.vectorAt(0)
        val end = body.vectorAt(6)
        val seed = mix(time.toRawBits(), state.beamMade)
        state.beamMade++
        addTracer(start, end, time, seed)
    }

    private fun follow(
        body: ByteArray,
        models: Map<Int, String>,
        entities: List<EntityState>,
    ) {
        val entity = body.shortAt(0) and 0x0FFF
        val sprite = spritePath(models, body.shortAt(2)) ?: return
        val life = body.byteAt(4) * 0.1
        val width = body.byteAt(5).toFloat()
        val brightness = body.byteAt(9) / 255f
        val color =
            Vector3(
                body.byteAt(6) / 255f * brightness,
                body.byteAt(7) / 255f * brightness,
                body.byteAt(8) / 255f * brightness,
            )
        val origin = entities.firstOrNull { [number] -> number == entity }?.origin()
        state.trails.add(
            TrailEffect(
                sprite = sprite,
                entity = entity,
                width = width,
                color = color,
                life = life,
                head = origin?.cpy(),
            ),
        )
    }
}

private fun ByteArray.byteAt(at: Int): Int = getOrNull(at)?.toInt()?.and(0xFF) ?: 0

private fun ByteArray.shortAt(at: Int): Int {
    val low = byteAt(at)
    val high = byteAt(at + 1)
    return (low or (high shl 8)).toShort().toInt()
}

private fun ByteArray.vectorAt(at: Int): Vector3 =
    Vector3(shortAt(at) / 8f, shortAt(at + 2) / 8f, shortAt(at + 4) / 8f)

private fun spritePath(
    models: Map<Int, String>,
    index: Int,
): String? = models[index]?.replace('\\', '/')?.lowercase()?.takeIf { it.endsWith(".spr") }

private fun angleForward(angles: Vector3): Vector3 {
    val pitch = angles.x * PI.toFloat() / 180f
    val yaw = angles.y * PI.toFloat() / 180f
    val cp = cos(pitch)
    return Vector3(cp * cos(yaw), cp * sin(yaw), -sin(pitch))
}

private fun angleRight(angles: Vector3): Vector3 {
    val pitch = angles.x * PI.toFloat() / 180f
    val yaw = angles.y * PI.toFloat() / 180f
    val roll = angles.z * PI.toFloat() / 180f
    val sp = sin(pitch)
    val cp = cos(pitch)
    val sy = sin(yaw)
    val cy = cos(yaw)
    val sr = sin(roll)
    val cr = cos(roll)
    return Vector3(-sr * sp * cy + cr * sy, -sr * sp * sy - cr * cy, -sr * cp)
}

private fun angleUp(angles: Vector3): Vector3 {
    val pitch = angles.x * PI.toFloat() / 180f
    val yaw = angles.y * PI.toFloat() / 180f
    val roll = angles.z * PI.toFloat() / 180f
    val sp = sin(pitch)
    val cp = cos(pitch)
    val sy = sin(yaw)
    val cy = cos(yaw)
    val sr = sin(roll)
    val cr = cos(roll)
    return Vector3(cr * sp * cy + sr * sy, cr * sp * sy - sr * cy, cr * cp)
}

private data class ShotHit(
    val fraction: Float,
    val point: Vector3,
    val normal: Vector3,
    val brush: Boolean,
    val player: Int?,
    val material: Int?,
    val renderMode: Int,
    val entity: Int,
)

private data class SpriteInfo(
    val model: String,
    val frames: Int,
)
