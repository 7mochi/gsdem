package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.simulation.state.BeamEffect
import io.github.nanamochi.gsdem.simulation.state.Camera
import io.github.nanamochi.gsdem.simulation.state.EffectState
import io.github.nanamochi.gsdem.simulation.state.EntityState
import io.github.nanamochi.gsdem.simulation.state.ShellEffect
import io.github.nanamochi.gsdem.simulation.state.SpriteEffect
import io.github.nanamochi.gsdem.simulation.state.StreakEffect
import io.github.nanamochi.gsdem.simulation.state.TrailEffect
import io.github.nanamochi.gsdem.simulation.state.TrailPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private const val TE_BLOOD_SPRITE = 115
private const val TE_BEAM_FOLLOW = 22
private const val TE_KILL_BEAM = 99
private const val BEAM_SPRITE = "sprites/smoke.spr"
private const val GLOW_SPRITE = "sprites/hotglow.spr"
private const val EGON_SPRITE = "sprites/xbeam1.spr"
private const val SHELL_MODEL = "models/shell.mdl"
private const val SHOTGUN_SHELL_MODEL = "models/shotgunshell.mdl"
private const val SOLID_BSP = 4
private const val TRAIL_STEP = 32f
private const val MAX_TRAIL_POINTS = 512
private const val TRACER_SPEED = 6000f
private const val TRACER_LENGTH = 0.8f
private const val GRAVITY = 800f

/** Temporary effects built from server messages and client events. */
internal class Effects(private val state: EffectState = EffectState()) {
    private var lastStep: Double? = null
    private var viewEye = Vector3.Zero
    private var activeHull: Hull? = null
    private var activeModels: Map<Int, String> = emptyMap()
    private var activeEntities: List<EntityState> = emptyList()
    private var activeMaxClients = 0
    private var egonShooter: Int? = null

    val sprites: List<SpriteEffect>
        get() = state.sprites

    val beams: List<BeamEffect>
        get() = state.beams

    val trails: List<TrailEffect>
        get() = state.trails

    val streaks: List<StreakEffect>
        get() = state.streaks

    val shells: List<ShellEffect>
        get() = state.shells

    fun clear() {
        state.clear()
        lastStep = null
        viewEye = Vector3.Zero
        activeHull = null
        activeModels = emptyMap()
        activeEntities = emptyList()
        activeMaxClients = 0
        egonShooter = null
    }

    fun tempEntity(
        kind: Int,
        body: ByteArray,
        time: Double,
        models: Map<Int, String>,
        entities: List<EntityState>,
    ) {
        when (kind) {
            TE_BLOOD_SPRITE -> blood(body, time, models)
            TE_BEAM_FOLLOW -> follow(body, time, models, entities)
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
    ) {
        this.viewEye = viewEye.cpy()
        activeHull = hull
        activeModels = models
        activeEntities = entities
        activeMaxClients = maxClients
        val script = name?.replace('\\', '/')?.lowercase() ?: return
        val entityOrigin = entities.firstOrNull { it.number == entity }?.origin()
        val entityAngles = entities.firstOrNull { it.number == entity }?.angles()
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
        val random = Random((time.hashCode() xor entity xor script.hashCode()) * 31)

        when (script) {
            "events/mp5.sc" -> {
                ejectShell(
                    SHELL_MODEL,
                    velocity,
                    eye,
                    forward,
                    right,
                    up,
                    20f,
                    -12f,
                    4f,
                    aim.y,
                    born,
                    random,
                )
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
                    random = random,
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
                    -12f,
                    4f,
                    aim.y,
                    born,
                    random,
                )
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
                    random = random,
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
                    -12f,
                    6f,
                    aim.y,
                    born,
                    random,
                )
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
                    random = random,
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
                    -12f,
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
                    -12f,
                    6f,
                    aim.y,
                    born,
                    random,
                )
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
                    random = random,
                )
            }
            "events/python.sc" -> {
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
                    random = random,
                )
            }
            "events/gauss.sc" -> {
                if (bparam2 != 0 || fparam1 <= 0f) return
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
                        )
                    )
                    first = false
                    if (hit == null) break
                    if (hit.player != null) {
                        sourcePos = Vector3(hit.point).add(Vector3(direction).scl(1f))
                        passed = hit.player
                        continue
                    }
                    passed = null
                    val at = hit.point
                    val normal = hit.normal
                    val n = -normal.dot(direction)
                    if (n < 0.5f) {
                        direction = Vector3(direction).add(Vector3(normal).scl(2f * n))
                        sourcePos = Vector3(at).add(Vector3(direction).scl(8f))
                        destPos = Vector3(sourcePos).add(Vector3(direction).scl(8192f))
                        addGlow(at, 0.2f, damage * n / 255f, damage * n * 0.5f * 0.1f, born)
                        addSpriteTrail(
                            at,
                            Vector3(at).add(normal),
                            3,
                            0.1f,
                            100f,
                            255f,
                            100f,
                            born,
                            random,
                        )
                        val loss = if (n == 0f) 0.1f else n
                        damage *= 1f - loss
                        continue
                    }
                    bulletImpact(at, born, random)
                    addGlow(at, 1f, damage / 255f, 6f, born)
                    if (punched) break
                    punched = true
                    if (primary) {
                        addGlow(at, 0.2f, 200f / 255f, 0.3f, born)
                        addSpriteTrail(
                            at,
                            Vector3(at).add(normal),
                            8,
                            0.6f,
                            100f,
                            255f,
                            200f,
                            born,
                            random,
                        )
                        break
                    }
                    if (world == null) break
                    val start = Vector3(at).add(Vector3(direction).scl(8f))
                    val beyond = world.trace(start, destPos)
                    if (beyond.allSolid) break
                    val exit = world.trace(beyond.end, at).end
                    val thickness = exit.dst(at)
                    if (thickness < damage) {
                        val loss = max(thickness, 1f)
                        damage -= loss
                        addSpriteTrail(
                            at,
                            Vector3(at).sub(direction),
                            3,
                            0.1f,
                            100f,
                            255f,
                            100f,
                            born,
                            random,
                        )
                        bulletImpact(exit, born, random)
                        addGlow(exit, 0.1f, damage / 255f, 6f, born)
                        val count = (damage * 0.3f).toInt()
                        addSpriteTrail(
                            exit,
                            Vector3(exit).sub(direction),
                            count,
                            0.1f,
                            200f,
                            255f,
                            40f,
                            born,
                            random,
                        )
                        sourcePos = Vector3(exit).add(direction)
                    }
                }
            }
            "events/egon_fire.sc" -> {
                if (bparam1 == 0 || !firstPerson) return
                if (state.beams.any { it.sprite == EGON_SPRITE }) return
                egonShooter = entity
                val start = Vector3(eye)
                val far = Vector3(eye).add(Vector3(forward).scl(2048f))
                val end = traceShot(eye, far, setOf(entity))?.point ?: far
                val color = Vector3(0.35f, 0.35f, 1f)
                for ((width, scroll) in listOf(3.5f to 55f, 5f to 25f)) {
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
                        )
                    )
                }
            }
            "events/egon_stop.sc" -> {
                state.beams.removeAll { it.sprite == EGON_SPRITE }
                egonShooter = null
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
        val dt = lastStep?.let { (time - it).coerceIn(0.0, 1.0).toFloat() } ?: 0f
        lastStep = time
        state.sprites.removeAll { it.born + it.life + it.fadeDuration < time }
        state.beams.removeAll { it.born + it.life < time }
        state.streaks.removeAll { it.die < time }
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
        state.shells.removeAll { it.born + it.life < time }
        for (index in state.shells.indices) {
            val shell = state.shells[index]
            if (shell.born > time || shell.stopped) continue
            val velocity = Vector3(shell.velocity)
            val pull = -dt * GRAVITY
            val from = shell.origin
            val next = Vector3(from).add(Vector3(velocity).scl(dt))
            var angles =
                Vector3(
                    shell.angles.x + shell.spin.x * dt,
                    shell.angles.y + shell.spin.y * dt,
                    shell.angles.z + shell.spin.z * dt,
                )
            val hit = activeHull?.trace(from, next)?.takeIf { it.fraction < 1f }
            var origin = next
            var stopped = false
            if (hit != null) {
                origin = hit.end
                val normal = hit.normal
                var damp = 0.5f
                if (normal.z > 0.9f && velocity.z <= 0f && velocity.z >= pull * 3f) {
                    damp = 0f
                    stopped = true
                    angles =
                        Vector3(
                            0f,
                            angles.y,
                            0f,
                        )
                }
                if (damp != 0f) {
                    val projection = velocity.dot(normal)
                    velocity.sub(Vector3(normal).scl(2f * projection))
                    angles.y = -angles.y
                }
                velocity.scl(damp)
                angles.scl(0.9f)
            } else {
                velocity.z += pull
            }
            state.shells[index] =
                shell.copy(
                    origin = origin,
                    velocity = velocity,
                    angles = angles,
                    stopped = stopped,
                )
        }

        if (state.beams.any { it.sprite == EGON_SPRITE }) {
            val forward = angleForward(camera.angles)
            val start = Vector3(camera.origin)
            val far = Vector3(camera.origin).add(Vector3(forward).scl(2048f))
            val end =
                traceShot(camera.origin, far, egonShooter?.let(::setOf) ?: emptySet())?.point ?: far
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

    private fun traceShot(
        start: Vector3,
        end: Vector3,
        skip: Set<Int>,
    ): ShotHit? {
        var best: ShotHit? = null
        fun offer(hit: ShotHit) {
            val current = best
            if (hit.fraction < 1f && (current == null || hit.fraction < current.fraction)) {
                best = hit
            }
        }
        val world = activeHull
        if (world != null) {
            val trace = world.trace(start, end)
            offer(
                ShotHit(
                    fraction = trace.fraction,
                    point = trace.end,
                    normal = trace.normal,
                    brush = true,
                    player = null,
                )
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
                        )
                    )
                }
            } else if (entity.intField("solid") == SOLID_BSP && world != null) {
                val modelName = activeModels[entity.intField("modelindex")]?.replace('\\', '/')
                val model = modelName?.takeIf { it.startsWith("*") }?.substring(1)?.toIntOrNull()
                if (model != null) {
                    val origin = entity.origin()
                    val localStart = Vector3(start).sub(origin)
                    val localEnd = Vector3(end).sub(origin)
                    val trace = world.trace(localStart, localEnd, model)
                    val at = Vector3(trace.end).add(origin)
                    offer(
                        ShotHit(
                            fraction = trace.fraction,
                            point = at,
                            normal = trace.normal,
                            brush = true,
                            player = null,
                        )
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
        random: Random,
    ) {
        repeat(shots) {
            var x = 1f
            var y = 1f
            if (buckshot) {
                do {
                    x = random.nextFloat() - 0.5f + random.nextFloat() - 0.5f
                    y = random.nextFloat() - 0.5f + random.nextFloat() - 0.5f
                } while (x * x + y * y > 1f)
            }
            val direction =
                Vector3(forward)
                    .add(Vector3(right).scl(spreadX * x))
                    .add(Vector3(up).scl(spreadY * y))
            val far = Vector3(source).add(Vector3(direction).scl(distance))
            val hitShot = traceShot(source, far, setOf(entity))
            val hit =
                hitShot
                    ?.takeIf {
                        it.fraction < 1f && it.point.dst2(source) < far.dst2(source) - 1e-3f
                    }
                    ?.point

            val tracer =
                if (tracerEvery > 0) {
                    val count = state.tracerCounts[entity] ?: 0
                    state.tracerCounts[entity] = count + 1
                    count % tracerEvery == 0
                } else {
                    false
                }
            if (tracer) {
                val reached = hit ?: far
                val baseStart =
                    Vector3(
                        source.x + right.x * 2f + forward.x * 16f,
                        source.y + right.y * 2f + forward.y * 16f,
                        source.z - 4f + right.z * 2f + forward.z * 16f,
                    )
                val dir = Vector3(reached).sub(baseStart)
                val length = dir.len()
                if (length > 0.001f) {
                    dir.scl(1f / length)
                    val offset = 30f + random.nextFloat() * 19f - 10f
                    val start = Vector3(baseStart).add(Vector3(dir).scl(offset))
                    state.streaks.add(
                        StreakEffect(
                            origin = start,
                            velocity = Vector3(dir).scl(TRACER_SPEED),
                            color = Vector3(0.4f, 0.4f, 0.2f),
                            width = 1.5f,
                            alpha = 1f,
                            lengthFactor = TRACER_LENGTH,
                            born = born,
                            die = born + length / TRACER_SPEED,
                        )
                    )
                }
            }
            if (hitShot != null && hitShot.brush && !(mp5 && tracer)) {
                bulletImpact(hitShot.point, born, random)
            }
        }
    }

    private fun bulletImpact(
        hit: Vector3,
        born: Double,
        random: Random,
    ) {
        val distance = viewEye.dst(hit).coerceAtMost(1000f)
        val quantity = max(1, ((1000f - distance) / 100f).toInt())
        val color = (30 * quantity / 100) and 0xFF
        repeat(2) {
            val velocity =
                Vector3(
                    random.nextFloat() * 400f - 200f,
                    random.nextFloat() * 400f - 200f,
                    random.nextFloat() * 400f - 200f,
                )
            val life = 0.1 + random.nextFloat() * 0.4
            state.streaks.add(
                StreakEffect(
                    origin = hit.cpy(),
                    velocity = velocity,
                    color = Vector3(1f, 167f / 255f, 17f / 255f),
                    width = 0.5f,
                    alpha = 1f,
                    lengthFactor = 0.5f,
                    born = born,
                    die = born + life,
                    spark = true,
                )
            )
        }
        repeat(quantity * 4) {
            val heading =
                Vector3(
                    random.nextFloat() * 2f - 1f,
                    random.nextFloat() * 2f - 1f,
                    random.nextFloat() * 2f - 1f,
                )
            val speed = 50f + random.nextFloat() * 50f
            state.sprites.add(
                SpriteEffect(
                    sprite = "@dot",
                    origin = hit.cpy(),
                    born = born,
                    life = 0.5,
                    velocity = Vector3(heading).scl(speed),
                    paletteColor = color,
                    gravity = GRAVITY,
                    fadeOut = true,
                )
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
            )
        )
    }

    private fun addSpriteTrail(
        start: Vector3,
        toward: Vector3,
        count: Int,
        life: Float,
        spread: Float,
        brightness: Float,
        speed: Float,
        born: Double,
        random: Random,
    ) {
        if (count <= 0) return
        val delta = Vector3(toward).sub(start)
        val length = delta.len()
        val direction = if (length > 0f) Vector3(delta).scl(1f / length) else Vector3.Zero
        val spreadScale = spread / 256f
        val alpha = (brightness / 255f).coerceIn(0f, 1f)
        val scale = (10f + random.nextFloat() * 10f) / 100f
        for (index in 0 until count) {
            val along = if (index == 0) 0f else index.toFloat() / (count - 1)
            val origin = Vector3(start).add(Vector3(delta).scl(along))
            val velocity =
                Vector3(direction)
                    .scl(speed)
                    .add(
                        Vector3(
                                random.nextFloat() * 255f - 127f,
                                random.nextFloat() * 255f - 127f,
                                random.nextFloat() * 255f - 127f,
                            )
                            .scl(spreadScale)
                    )
            val frame = random.nextInt().toFloat()
            val ballLife = life + random.nextFloat() * 4f
            state.sprites.add(
                SpriteEffect(
                    sprite = GLOW_SPRITE,
                    origin = origin,
                    born = born,
                    life = ballLife.toDouble(),
                    velocity = velocity,
                    scale = scale,
                    alpha = alpha,
                    additive = true,
                    frame = frame,
                    gravity = 400f,
                    randomFrame = true,
                    fadeDuration = 2f,
                )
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
        upScale: Float,
        rightScale: Float,
        yaw: Float,
        born: Double,
        random: Random,
    ) {
        val across = 50f + random.nextFloat() * 20f
        val lift = 100f + random.nextFloat() * 50f
        val origin =
            Vector3(eye)
                .add(Vector3(up).scl(upScale))
                .add(Vector3(forward).scl(forwardScale))
                .add(Vector3(right).scl(rightScale))
        val shellVelocity =
            Vector3(velocity)
                .add(Vector3(right).scl(across))
                .add(Vector3(up).scl(lift))
                .add(Vector3(forward).scl(25f))
        state.shells.add(
            ShellEffect(
                model = model,
                origin = origin,
                velocity = shellVelocity,
                angles = Vector3(0f, yaw, 0f),
                spin =
                    Vector3(
                        random.nextFloat() * 510f - 255f,
                        random.nextFloat() * 510f - 255f,
                        random.nextFloat() * 510f - 255f,
                    ),
                born = born,
                life = 2.5,
            )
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
        val random = Random((time.hashCode() xor body.contentHashCode()) * 31)
        val impact = (color + random.nextInt(1, 4)) and 0xFF

        if (spray != null) {
            val lift = 2f + random.nextFloat() * 2f
            state.sprites.add(
                SpriteEffect(
                    sprite = spray,
                    origin = Vector3(origin.x, origin.y, origin.z + lift),
                    born = time,
                    life = 0.25,
                    scale = (size / 35f) + random.nextFloat() * (size / 25f - size / 35f),
                    alpha = 250f / 255f,
                    paletteColor = impact,
                    animate = true,
                )
            )
        }

        if (drop != null) {
            val splatter = size.toInt() + random.nextInt(1, 9) + random.nextInt(1, 9)
            repeat(splatter) {
                val velocity =
                    Vector3(
                        random.nextFloat() * 191f - 96f,
                        random.nextFloat() * 191f - 96f,
                        random.nextFloat() * 127f - 32f,
                    )
                state.sprites.add(
                    SpriteEffect(
                        sprite = drop,
                        origin = origin.cpy(),
                        born = time,
                        life = (1f + random.nextFloat() * 2f).toDouble(),
                        velocity = velocity,
                        scale = (size / 25f) + random.nextFloat() * (size / 15f - size / 25f),
                        alpha = 250f / 255f,
                        paletteColor = (impact - 1) and 0xFF,
                        frame = random.nextInt().toFloat(),
                        gravity = 400f,
                        randomFrame = true,
                    )
                )
            }
        }
    }

    private fun follow(
        body: ByteArray,
        time: Double,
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
        val origin = entities.firstOrNull { it.number == entity }?.origin()
        state.trails.add(
            TrailEffect(
                sprite = sprite,
                entity = entity,
                width = width,
                color = color,
                life = life,
                head = origin?.cpy(),
            )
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
)
