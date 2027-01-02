package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.SimulationException
import io.github.nanamochi.gsdem.dem.demo.DemoReader
import io.github.nanamochi.gsdem.dem.demo.types.ClientData
import io.github.nanamochi.gsdem.dem.demo.types.Event
import io.github.nanamochi.gsdem.dem.demo.types.Header
import io.github.nanamochi.gsdem.dem.demo.types.LegacyNetwork
import io.github.nanamochi.gsdem.dem.demo.types.LegacyRefParams
import io.github.nanamochi.gsdem.dem.demo.types.NetworkMessage
import io.github.nanamochi.gsdem.dem.demo.types.WeaponAnimation
import io.github.nanamochi.gsdem.dem.message.LegacySvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcLightStyle
import io.github.nanamochi.gsdem.dem.message.SvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcSetView
import io.github.nanamochi.gsdem.dem.message.SvcTempEntity
import io.github.nanamochi.gsdem.dem.message.SvcWeaponAnim
import io.github.nanamochi.gsdem.dem.message.types.ParsedMessage
import io.github.nanamochi.gsdem.dem.protocol.Protocols
import io.github.nanamochi.gsdem.simulation.state.AgHud
import io.github.nanamochi.gsdem.simulation.state.Camera
import io.github.nanamochi.gsdem.simulation.state.ClientState
import io.github.nanamochi.gsdem.simulation.state.DynamicLight
import io.github.nanamochi.gsdem.simulation.state.EntityState
import io.github.nanamochi.gsdem.simulation.state.EventSource
import io.github.nanamochi.gsdem.simulation.state.Gait
import io.github.nanamochi.gsdem.simulation.state.GaitTrack
import io.github.nanamochi.gsdem.simulation.state.GameEvent
import io.github.nanamochi.gsdem.simulation.state.NetworkDecoder
import io.github.nanamochi.gsdem.simulation.state.ScoreRow
import io.github.nanamochi.gsdem.simulation.state.ScoreboardState
import io.github.nanamochi.gsdem.simulation.state.SequenceChange
import io.github.nanamochi.gsdem.simulation.state.Snapshot
import io.github.nanamochi.gsdem.simulation.state.Status
import io.github.nanamochi.gsdem.simulation.state.TextMessages
import io.github.nanamochi.gsdem.simulation.state.ViewModelAnimation
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.truncate
import kotlinx.io.bytestring.ByteString
import kotlinx.io.bytestring.decodeToString

private const val DEFAULT_FOV = 90f
private const val INTERPOLATION = 0.1
private const val TELEPORT = 128f
private const val CAMERA_RECENT = 64
private const val EF_MUZZLEFLASH = 2
private const val EF_BRIGHTLIGHT = 4
private const val EF_DIMLIGHT = 8
private const val EF_LIGHT = 64
private const val EF_NO_DRAW = 128
private const val EYE_STANDING = 28f
private const val EYE_CROUCHED = 12f
private const val MUZZLE_LIGHT = 0.1
private const val MUZZLE_RADIUS = 200f
private const val MUZZLE_AHEAD = 18f
private const val MUZZLE_COLOR = 100f
private const val LIGHT_RAISE = 16f
private const val BRIGHTLIGHT_RADIUS = 400f
private const val BRIGHTLIGHT_COLOR = 250f
private const val DIMLIGHT_RADIUS = 200f
private const val DIMLIGHT_COLOR = 100f
private const val ENTITY_LIGHT_RADIUS = 200f
private const val ENTITY_LIGHT_COLOR = 100f

/** Sequential simulation of one demo. Moving back restarts from the nearest checkpoint. */
class Simulation
private constructor(
    private val bytes: ByteArray,
    private val checkpoints: Checkpoints,
) {
    constructor(bytes: ByteArray) : this(bytes, Checkpoints())

    constructor(path: Path) : this(Files.readAllBytes(path))

    private val reader = DemoReader(bytes)
    private val protocol =
        Protocols.select(reader.header.demoProtocol, reader.header.networkProtocol)
    private var frameReader = FrameReader(reader)
    private var networkDecoder = NetworkDecoder(protocol)
    private var next: FrameGroup? = null
    private var positionState: Position? = null
    private var reached = 0.0
    private var exhausted = false
    private var stoppedState: SimulationException? = null
    private var legacySimOrigin = Vector3.Zero.cpy()
    private var playerOrigin = Vector3.Zero.cpy()
    private var legacyViewHeight = 0f
    private var legacyPunchAngle = Vector3.Zero.cpy()
    private var clientState = initialState()
    private var messageTime = 0.0
    private var snapshotSequence = -1L
    private var snapshotServerTime = 0
    private var snapshotTime = 0.0
    private var gaitTracks = HashMap<Int, GaitTrack>()
    private var lastGaitTime: Double? = null
    private var sequenceChanges = HashMap<Int, SequenceChange>()
    private var effects = Effects()
    private val recentCameras = ArrayDeque<CameraSample>()

    val header: Header
        get() = reader.header

    /** Playback length from the demo directory entry. */
    val duration: Double =
        reader.entries.maxOfOrNull { entry ->
            val time = entry.trackTime.toDouble()
            if (time.isFinite() && time > 0.0) time else 0.0
        } ?: 0.0

    val position: Position?
        get() = positionState

    /** Time of the latest applied group in seconds. */
    val reach: Double
        get() = reached

    val state: ClientState
        get() = clientState

    val localEntity: Int
        get() = networkDecoder.playerNum + 1

    val hltv: Boolean
        get() = networkDecoder.hltv

    fun presentedCamera(seconds: Double): Camera {
        if (recentCameras.isEmpty()) return clientState.camera

        val render = seconds - INTERPOLATION
        var later = 0
        while (later < recentCameras.size && recentCameras[later].time <= render) {
            later++
        }
        if (later >= recentCameras.size) return clientState.camera

        val after = recentCameras[later]
        if (later == 0) return after.camera

        val before = recentCameras[later - 1]
        if (after.time <= before.time || !cameraPath(before, after)) return before.camera

        val fraction =
            ((render - before.time) / (after.time - before.time)).coerceIn(0.0, 1.0).toFloat()

        return before.camera.copy(
            origin = lerp(before.camera.origin, after.camera.origin, fraction),
            angles = lerpAngles(before.camera.angles, after.camera.angles, fraction),
            aim = lerpAngles(before.camera.aim, after.camera.aim, fraction),
        )
    }

    /** Error that stopped the simulation, or null while it can continue. */
    val stopped: SimulationException?
        get() = stoppedState

    val serverTime: Float
        get() = Float.fromBits(networkDecoder.timeBits)

    var hull: Hull? = null

    internal var spriteFrames: (String) -> Int? = { null }

    private var crowbarSwings = 0

    val atEnd: Boolean
        get() = exhausted

    /** Applies the next group. Returns false at the end or after an error. */
    fun step(): Boolean {
        if (stoppedState != null) return false
        return applyNext()
    }

    /** Applies every group up to [seconds]. A lower value restarts from the nearest checkpoint. */
    fun advanceTo(
        seconds: Double,
        interrupt: () -> Boolean = { false },
    ) {
        val target = seconds.coerceAtLeast(0.0)
        val liveCan = reached <= target
        val live = positionState?.group
        val nearest = checkpoints.forTime(target)
        when {
            nearest != null && (!liveCan || live == null || nearest.position.group > live) ->
                restoreCheckpoint(nearest)
            nearest == null && !liveCan -> restoreCheckpoint(null)
        }

        while (true) {
            val group = peek() ?: break
            if (group.time > target) break
            if (interrupt()) break
            applyNext()
            if (stoppedState != null) break
        }
    }

    /** Simulation sharing this demo's checkpoints. */
    internal fun fork(): Simulation =
        Simulation(bytes, checkpoints).also { copy ->
            copy.spriteFrames = spriteFrames
        }

    /** Advances from the furthest checkpoint by up to [groups] groups for indexing. */
    internal fun index(groups: Int): Boolean {
        val furthest = checkpoints.last()
        val current = positionState?.group
        if (furthest != null && (current == null || furthest.position.group > current)) {
            restoreCheckpoint(furthest)
        }

        repeat(groups) { if (!applyNext()) return peek() == null }

        return peek() == null
    }

    fun presentedScene(
        seconds: Double,
        camera: Camera = presentedCamera(seconds),
        followedEntity: Int? = null,
    ): PresentedScene {
        val clientTime = clientTime(seconds)
        val renderTime = clientTime - INTERPOLATION
        val snapshots = networkDecoder.snapshots()
        val entities =
            clientState.entities.map { entity ->
                val [origin, angles] =
                    positionAt(entity, renderTime, snapshots)
                        ?: (entity.origin() to entity.angles())
                val player = clientState.players.any { it.slot + 1 == entity.number }
                val gaitSequence = entity.intField("gaitsequence")
                val gait =
                    if (player && gaitSequence != 0) gaitTracks[entity.number]?.gait else null
                PresentedEntity(entity, origin, angles, gait, sequenceChanges[entity.number])
            }
        val followed = followedEntity?.let { number ->
            entities.firstOrNull { it.entity.number == number }?.takeIf(::followable)
        }
        val modelNames = networkDecoder.modelNames()

        return PresentedScene(
            camera = followed?.let { playerCamera(it, camera.fov) } ?: camera,
            time = seconds,
            clientTime = clientTime,
            viewEntity = followed?.entity?.number ?: clientState.viewEntity,
            entities = entities,
            players = clientState.players,
            status = if (followed != null) Status() else clientState.status,
            viewModelAnimation = if (followed != null) null else clientState.viewModelAnimation,
            modelNames = modelNames,
            sprites = effects.sprites,
            dots = effects.dots,
            beams = effects.beams,
            trails = effects.trails,
            streaks = effects.streaks,
            modelEffects = effects.modelEffects,
            lights = dynamicLights(clientTime, entities, effects.lights(seconds)),
            decals = effects.decals,
            decalRevision = effects.decalRevision,
            povEntity = followed?.entity?.number,
            viewModelPath = followed?.let { viewModelPath(it.entity, modelNames) },
        )
    }

    private fun followable(entity: PresentedEntity): Boolean {
        val state = entity.entity
        if ((state.intField("effects") and EF_NO_DRAW) != 0) return false
        if (state.intField("iuser1") != 0) return false
        val player = clientState.players.firstOrNull { it.slot + 1 == state.number } ?: return false

        return !player.hltv && player.name.isNotBlank()
    }

    private fun playerCamera(
        entity: PresentedEntity,
        fov: Float,
    ): Camera {
        val eye = if (entity.entity.intField("usehull") == 1) EYE_CROUCHED else EYE_STANDING
        val angles = Vector3(-3f * entity.angles.x, entity.angles.y, 0f)
        val origin = Vector3(entity.origin.x, entity.origin.y, entity.origin.z + eye)

        return Camera(origin, angles, angles.cpy(), if (fov > 0f) fov else DEFAULT_FOV)
    }

    private fun viewModelPath(
        entity: EntityState,
        modelNames: Map<Int, String>,
    ): String? {
        val model = modelNames[entity.intField("weaponmodel")] ?: return null
        val path = model.replace('\\', '/')
        val nameStart = path.lastIndexOf('/') + 1
        val name = path.substring(nameStart)
        if (!name.startsWith("p_", ignoreCase = true)) return null

        return path.substring(0, nameStart) + "v_" + name.substring(2)
    }

    private fun dynamicLights(
        clientTime: Float,
        entities: List<PresentedEntity>,
        messageLights: List<DynamicLight>,
    ): List<DynamicLight> {
        val lights = ArrayList<DynamicLight>(messageLights)
        val since = clientTime.toDouble() - Float.fromBits(snapshotServerTime).toDouble()
        val local = localEntity
        for (presented in entities) {
            val entity = presented.entity
            val number = entity.number
            if (number == 0) continue
            val flags = entity.intField("effects")
            if (flags == 0) continue
            val origin = if (number == local) playerOrigin.cpy() else presented.origin.cpy()
            val raised = Vector3(origin.x, origin.y, origin.z + LIGHT_RAISE)
            if ((flags and EF_MUZZLEFLASH) != 0 && since < MUZZLE_LIGHT) {
                val yaw = Math.toRadians(presented.angles.y.toDouble())
                lights.add(
                    DynamicLight(
                        origin =
                            Vector3(
                                raised.x + (cos(yaw) * MUZZLE_AHEAD).toFloat(),
                                raised.y + (sin(yaw) * MUZZLE_AHEAD).toFloat(),
                                raised.z,
                            ),
                        radius = MUZZLE_RADIUS,
                        color = Vector3(MUZZLE_COLOR, MUZZLE_COLOR, MUZZLE_COLOR),
                        modelsOnly = false,
                    ),
                )
            }
            if ((flags and EF_BRIGHTLIGHT) != 0) {
                lights.add(
                    DynamicLight(
                        raised.cpy(),
                        BRIGHTLIGHT_RADIUS,
                        Vector3(BRIGHTLIGHT_COLOR, BRIGHTLIGHT_COLOR, BRIGHTLIGHT_COLOR),
                        modelsOnly = false,
                    ),
                )
            }
            if ((flags and EF_DIMLIGHT) != 0) {
                lights.add(
                    DynamicLight(
                        origin.cpy(),
                        DIMLIGHT_RADIUS,
                        Vector3(DIMLIGHT_COLOR, DIMLIGHT_COLOR, DIMLIGHT_COLOR),
                        modelsOnly = false,
                    ),
                )
            }
            if ((flags and EF_LIGHT) != 0) {
                lights.add(
                    DynamicLight(
                        origin,
                        ENTITY_LIGHT_RADIUS,
                        Vector3(ENTITY_LIGHT_COLOR, ENTITY_LIGHT_COLOR, ENTITY_LIGHT_COLOR),
                        modelsOnly = false,
                    ),
                )
            }
        }
        return lights
    }

    private fun clientTime(time: Double): Float = serverTime + (time - snapshotTime).toFloat()

    private fun positionAt(
        entity: EntityState,
        renderTime: Double,
        history: List<Snapshot>,
    ): Pair<Vector3, Vector3>? {
        val later = history.indexOfFirst {
            Float.fromBits(it.serverTimeBits).toDouble() > renderTime
        }
        if (later < 0) return null

        (val afterTimeBits = serverTimeBits, val afterEntities = entities) = history[later]
        val after = matchingEntity(afterEntities, entity) ?: return null

        val afterOrigin = after.origin()
        val afterAngles = after.angles()
        if (later == 0) return afterOrigin to afterAngles

        (val beforeTimeBits = serverTimeBits, val beforeEntities = entities) = history[later - 1]
        val before = matchingEntity(beforeEntities, entity) ?: return afterOrigin to afterAngles
        val beforeOrigin = before.origin()
        val beforeAngles = before.angles()
        val dx = afterOrigin.x - beforeOrigin.x
        val dy = afterOrigin.y - beforeOrigin.y
        val dz = afterOrigin.z - beforeOrigin.z
        val afterTime = Float.fromBits(afterTimeBits).toDouble()
        val beforeTime = Float.fromBits(beforeTimeBits).toDouble()
        if (dx * dx + dy * dy + dz * dz > TELEPORT * TELEPORT || afterTime <= beforeTime) {
            return afterOrigin to afterAngles
        }

        val fraction =
            ((renderTime - beforeTime) / (afterTime - beforeTime)).coerceIn(0.0, 1.0).toFloat()
        val origin =
            Vector3(
                beforeOrigin.x + dx * fraction,
                beforeOrigin.y + dy * fraction,
                beforeOrigin.z + dz * fraction,
            )
        val angles =
            Vector3(
                beforeAngles.x + halfTurn(afterAngles.x - beforeAngles.x) * fraction,
                beforeAngles.y + halfTurn(afterAngles.y - beforeAngles.y) * fraction,
                beforeAngles.z + halfTurn(afterAngles.z - beforeAngles.z) * fraction,
            )

        return origin to angles
    }

    private fun matchingEntity(
        entities: List<EntityState>,
        reference: EntityState,
    ): EntityState? {
        val modelIndex = reference.intField("modelindex")

        return entities.firstOrNull {
            it.number == reference.number && it.intField("modelindex") == modelIndex
        }
    }

    private fun initialState(map: String? = reader.header.mapName): ClientState =
        ClientState(
            map = map,
            camera =
                Camera(
                    origin = Vector3.Zero.cpy(),
                    angles = Vector3.Zero.cpy(),
                    aim = Vector3.Zero.cpy(),
                    fov = DEFAULT_FOV,
                ),
            viewEntity = 0,
            lightStyles = emptyMap(),
            entities = emptyList(),
            players = emptyList(),
            spectatorEntities = emptySet(),
            status = Status(),
            chat = emptyList(),
            kills = emptyList(),
            events = emptyList(),
            scoreRows = emptyList(),
            scoreboard = ScoreboardState(),
            textMessages = TextMessages(),
            agHud = AgHud(),
        )

    private fun reset() {
        frameReader = FrameReader(reader)
        networkDecoder = NetworkDecoder(protocol)
        next = null
        positionState = null
        reached = 0.0
        exhausted = false
        stoppedState = null
        legacySimOrigin = Vector3.Zero.cpy()
        playerOrigin = Vector3.Zero.cpy()
        legacyViewHeight = 0f
        legacyPunchAngle = Vector3.Zero.cpy()
        clientState = initialState()
        snapshotSequence = -1L
        snapshotServerTime = 0
        snapshotTime = 0.0
        gaitTracks = HashMap()
        lastGaitTime = null
        sequenceChanges = HashMap()
        effects.clear()
        crowbarSwings = 0
        recentCameras.clear()
    }

    private fun peek(): FrameGroup? {
        if (next == null && !exhausted && stoppedState == null) {
            try {
                val group = frameReader.nextGroup()
                if (group != null) {
                    next = group
                } else {
                    exhausted = true
                }
            } catch (cause: Exception) {
                stoppedState = SimulationException(cause.message ?: cause.toString(), cause)
            }
        }
        return next
    }

    private fun applyNext(): Boolean {
        val group = peek() ?: return false
        next = null
        applyGroup(group)
        return true
    }

    private fun applyGroup(group: FrameGroup) {
        for (record in group.records) {
            try {
                dispatch(record, group.time)
            } catch (cause: Exception) {
                stoppedState = SimulationException(cause.message ?: cause.toString(), cause)
                break
            }
        }
        val position = Position(group.number, networkDecoder.segment, group.time)
        positionState = position
        stepGaits(group.time)
        effects.step(
            group.time,
            clientState.entities,
            clientState.camera,
            networkDecoder.maxClients,
            hull,
            networkDecoder.modelNames(),
        )
        if (group.time > reached) reached = group.time
        saveCheckpoint(position)
    }

    private fun stepGaits(time: Double) {
        val dt = lastGaitTime?.let { (time - it).coerceIn(0.0, 1.0).toFloat() } ?: 0f
        lastGaitTime = time

        val next = HashMap<Int, GaitTrack>()
        val renderTime = clientTime(time) - INTERPOLATION
        val snapshots = networkDecoder.snapshots()

        for (entity in clientState.entities) {
            val isPlayer = clientState.players.any { it.slot + 1 == entity.number }
            val gaitSequence = entity.intField("gaitsequence")
            if (!isPlayer || gaitSequence == 0) continue

            val modelIndex = entity.intField("modelindex")
            val [origin, angles] =
                positionAt(entity, renderTime, snapshots) ?: (entity.origin() to entity.angles())
            val yaw = angles.y
            val existing = gaitTracks[entity.number]
            val track =
                if (existing != null && existing.modelIndex == modelIndex) {
                    existing
                } else {
                    GaitTrack(modelIndex, Gait(yaw = yaw), origin.cpy())
                }
            next[entity.number] = track.step(origin, yaw, dt)
        }

        gaitTracks = next
    }

    private fun saveCheckpoint(position: Position) {
        if (!checkpoints.due(position)) return
        checkpoints.insert(captureCheckpoint(position))
    }

    private fun restoreCheckpoint(checkpoint: Checkpoint?) {
        if (checkpoint == null) {
            reset()
            return
        }

        frameReader.restore(checkpoint.frameReader)
        networkDecoder = checkpoint.decoder.copy()
        legacySimOrigin = checkpoint.legacySimOrigin.cpy()
        playerOrigin = checkpoint.playerOrigin.cpy()
        legacyViewHeight = checkpoint.legacyViewHeight
        legacyPunchAngle = checkpoint.legacyPunchAngle.cpy()
        clientState = checkpoint.clientState
        snapshotSequence = checkpoint.snapshotSequence
        snapshotServerTime = checkpoint.snapshotServerTime
        snapshotTime = checkpoint.snapshotTime
        gaitTracks = HashMap(checkpoint.gaitTracks)
        lastGaitTime = checkpoint.lastGaitTime
        sequenceChanges = HashMap(checkpoint.sequenceChanges)
        effects = Effects(checkpoint.effects.copy())
        crowbarSwings = checkpoint.crowbarSwings
        recentCameras.clear()
        recentCameras.addAll(checkpoint.recentCameras)
        positionState = checkpoint.position
        reached = checkpoint.reach
        exhausted = checkpoint.exhausted
        stoppedState = checkpoint.stopped
        next = null
    }

    private fun captureCheckpoint(position: Position): Checkpoint {
        val decoder = networkDecoder.copy()
        val effectsState = effects.snapshot()
        val gait = gaitTracks.toMap()
        val sequences = sequenceChanges.toMap()
        val cameras = recentCameras.toList()
        val bytes =
            checkpointBytes(
                decoder,
                effectsState,
                clientState,
                cameras,
                gait,
                sequences,
            )

        return Checkpoint(
            time = position.time,
            position = position,
            reach = reached,
            bytes = bytes,
            decoder = decoder,
            frameReader = frameReader.state(),
            legacySimOrigin = legacySimOrigin.cpy(),
            playerOrigin = playerOrigin.cpy(),
            legacyViewHeight = legacyViewHeight,
            legacyPunchAngle = legacyPunchAngle.cpy(),
            clientState = clientState,
            snapshotSequence = snapshotSequence,
            snapshotServerTime = snapshotServerTime,
            snapshotTime = snapshotTime,
            gaitTracks = gait,
            lastGaitTime = lastGaitTime,
            sequenceChanges = sequences,
            effects = effectsState,
            crowbarSwings = crowbarSwings,
            recentCameras = cameras,
            exhausted = exhausted,
            stopped = stoppedState,
        )
    }

    private fun dispatch(
        record: Record,
        time: Double,
    ) {
        messageTime = time
        when (val body = record.body) {
            is NetworkMessage -> {
                val previousEvents = clientState.events
                networkDecoder.networkFrame(
                    body.sequence[0].toLong() and 0xFFFF_FFFFL,
                    body.message.toByteArray(),
                    ordinal = record.location.ordinal,
                    time = messageTime.toFloat(),
                    onMessage = ::onMessage,
                )
                refreshState()
                val origin = body.viewOrg()
                val angles = body.viewAngles()
                val aim = body.clViewAngles()
                playerOrigin = body.simOrg().cpy()
                updateCamera(clientState.camera.copy(origin = origin, angles = angles, aim = aim))
                recordCamera(time)
                processNewEvents(previousEvents, networkDecoder.gameEvents)
                recordSnapshot(time)
            }
            is WeaponAnimation ->
                clientState =
                    clientState.copy(
                        viewModelAnimation = ViewModelAnimation(body.sequence, body.body, time),
                    )
            is LegacyNetwork -> {
                val previousEvents = clientState.events
                networkDecoder.legacyNetworkFrame(
                    body.message.toByteArray(),
                    ordinal = record.location.ordinal,
                    time = messageTime.toFloat(),
                    onMessage = ::onMessage,
                )
                refreshState()
                legacySimOrigin = body.viewOrigin.cpy()
                playerOrigin = body.viewOrigin.cpy()
                val origin =
                    Vector3(
                        body.viewOrigin.x,
                        body.viewOrigin.y,
                        body.viewOrigin.z + legacyViewHeight,
                    )
                val angles = body.viewAngles.cpy().add(legacyPunchAngle)
                updateCamera(
                    clientState.camera.copy(
                        origin = origin,
                        angles = angles,
                        aim = body.viewAngles.cpy(),
                    ),
                )
                recordCamera(time)
                processNewEvents(previousEvents, networkDecoder.gameEvents)
                recordSnapshot(time)
            }
            is ClientData -> {
                if (clientState.camera.fov != body.fov) {
                    updateCamera(clientState.camera.copy(fov = body.fov))
                    recordCamera(time)
                }
            }
            is LegacyRefParams -> {
                legacyViewHeight = body.viewHeight()
                legacyPunchAngle = body.punchAngle()
                val viewAngles = body.viewAngles()
                val origin =
                    Vector3(
                        legacySimOrigin.x,
                        legacySimOrigin.y,
                        legacySimOrigin.z + legacyViewHeight,
                    )
                val angles = viewAngles.cpy().add(legacyPunchAngle)
                val fov = body.fov() ?: clientState.camera.fov
                updateCamera(
                    clientState.camera.copy(
                        origin = origin,
                        angles = angles,
                        aim = viewAngles,
                        fov = fov,
                    ),
                )
                recordCamera(time)
            }
            is Event -> {
                val entity = body.args.entityIndex
                val [source, angles] =
                    placeEvent(entity, body.args.origin, body.args.angles, network = false)
                val eventTime = messageTime + body.delay
                val seed = eventSeed(record.location.ordinal, body.index, EventSource.Demo, null)
                effects.clientEvent(
                    networkDecoder.eventName(body.index),
                    entity,
                    source,
                    angles,
                    body.args.velocity,
                    body.args.ducking,
                    body.args.fparam1,
                    body.args.fparam2,
                    body.args.bparam1,
                    body.args.bparam2,
                    body.delay,
                    messageTime,
                    clientState.entities,
                    networkDecoder.maxClients,
                    entity == viewEntity(),
                    clientState.camera.origin,
                    hull,
                    networkDecoder.modelNames(),
                    seed,
                )
                animateWeapon(
                    networkDecoder.eventName(body.index),
                    entity,
                    body.args.iparam1,
                    body.args.iparam2,
                    body.args.bparam1,
                    body.args.bparam2,
                    eventTime,
                    seed,
                )
            }
            else -> Unit
        }
    }

    private fun processNewEvents(
        previous: List<GameEvent>,
        current: List<GameEvent>,
    ) {
        for (event in current) {
            if (previous.any { it === event }) continue
            val args = event.args
            val [source, angles] = placeEvent(args.entity, args.origin, args.angles, network = true)
            val eventTime = messageTime + (event.delay ?: 0f)
            val seed = eventSeed(event.ordinal, event.index, event.source, event.messageOrdinal)
            effects.clientEvent(
                event.name,
                args.entity,
                source,
                angles,
                args.velocity,
                args.ducking,
                args.fparam1,
                args.fparam2,
                args.bparam1,
                args.bparam2,
                event.delay,
                messageTime,
                clientState.entities,
                networkDecoder.maxClients,
                args.entity == viewEntity(),
                clientState.camera.origin,
                hull,
                networkDecoder.modelNames(),
                seed,
            )
            animateWeapon(
                event.name,
                args.entity,
                args.iparam1,
                args.iparam2,
                args.bparam1,
                args.bparam2,
                eventTime,
                seed,
            )
        }
    }

    private fun viewEntity(): Int = clientState.viewEntity.takeIf { it > 0 } ?: localEntity

    private fun placeEvent(
        entity: Int,
        origin: Vector3,
        angles: Vector3,
        network: Boolean,
    ): Pair<Vector3, Vector3> {
        val local = entity == viewEntity()
        val player = entity in 1..networkDecoder.maxClients
        val zeroOrigin = origin.x == 0f && origin.y == 0f && origin.z == 0f
        val zeroAngles = angles.x == 0f && angles.y == 0f && angles.z == 0f
        val source =
            if (!zeroOrigin) {
                origin
            } else if (local) {
                val eye = clientState.camera.origin
                Vector3(eye.x, eye.y, eye.z - 28f)
            } else {
                clientState.entities.firstOrNull { it.number == entity }?.origin() ?: origin
            }
        var aim =
            if (network && player) {
                Vector3(angles.x * -3f, angles.y, angles.z)
            } else {
                angles
            }
        if (zeroAngles) {
            aim =
                if (local) {
                    clientState.camera.angles.cpy()
                } else {
                    val raw = clientState.entities.firstOrNull { it.number == entity }?.angles()
                    if (raw != null && player) {
                        Vector3(raw.x * -3f, raw.y, raw.z)
                    } else {
                        raw ?: aim
                    }
                }
        }
        return source to aim
    }

    private fun animateWeapon(
        name: String?,
        entity: Int,
        iparam1: Int,
        iparam2: Int,
        bparam1: Int,
        bparam2: Int,
        time: Double,
        seed: Long,
    ) {
        val script = name?.replace('\\', '/')?.lowercase() ?: return
        val crowbar = script == "events/crowbar.sc"
        val crowbarSequence =
            if (crowbar) {
                intArrayOf(4, 5, 7)[crowbarSwings % 3].also { crowbarSwings++ }
            } else {
                null
            }
        if (entity != viewEntity()) return
        val animation =
            when (script) {
                "events/glock1.sc",
                "events/glock2.sc" -> (if (bparam1 != 0) 4 else 3) to 2
                "events/shotgun1.sc" -> 1 to 2
                "events/shotgun2.sc" -> 2 to 2
                "events/mp5.sc" -> (5 + Random(seed).long(0, 2)) to 2
                "events/mp52.sc" -> 2 to 2
                "events/python.sc" -> 2 to if (networkDecoder.maxClients > 1) 1 else 0
                "events/crowbar.sc" -> crowbarSequence?.let { it to 1 }
                "events/crossbow1.sc",
                "events/crossbow2.sc" ->
                    when {
                        iparam1 != 0 -> 4 to 1
                        iparam2 != 0 -> 6 to 1
                        else -> null
                    }
                "events/rpg.sc" -> 3 to 1
                "events/firehornet.sc" -> 6 to 1
                "events/gauss.sc" -> if (bparam2 != 0) null else 6 to 2
                "events/egon_fire.sc" -> (5 + Random(seed).long(0, 3)) to 1
                else -> null
            }
        if (animation != null) {
            clientState =
                clientState.copy(
                    viewModelAnimation =
                        ViewModelAnimation(animation.first, animation.second, time),
                )
        }
    }

    private fun onMessage(parsed: ParsedMessage) {
        when (val message = parsed.message) {
            is SvcServerInfo -> updateMap(message.mapName)
            is LegacySvcServerInfo -> updateMap(message.mapName)
            is SvcLightStyle -> {
                val styles = LinkedHashMap(clientState.lightStyles)
                styles[message.index] = message.style.toByteArray().copyOf()
                clientState = clientState.copy(lightStyles = styles)
            }
            is SvcSetView -> clientState = clientState.copy(viewEntity = message.entity)
            is SvcTempEntity ->
                effects.tempEntity(
                    message.kind,
                    message.body.toByteArray(),
                    messageTime,
                    networkDecoder.modelNames(),
                    networkDecoder.latestSnapshot()?.entities ?: clientState.entities,
                    networkDecoder.decalNames(),
                    spriteFrames,
                    hull,
                    clientState.camera.origin,
                )
            is SvcWeaponAnim ->
                clientState =
                    clientState.copy(
                        viewModelAnimation =
                            ViewModelAnimation(message.sequence, message.body, messageTime),
                    )
            else -> Unit
        }
    }

    private fun updateMap(value: ByteString) {
        clientState = initialState(value.decodeToString())
        snapshotSequence = -1L
        snapshotServerTime = 0
        snapshotTime = 0.0
        gaitTracks = HashMap()
        lastGaitTime = null
        sequenceChanges = HashMap()
        effects.clearMap()
        recentCameras.clear()
        legacySimOrigin = Vector3.Zero.cpy()
        playerOrigin = Vector3.Zero.cpy()
        legacyViewHeight = 0f
        legacyPunchAngle = Vector3.Zero.cpy()
    }

    private fun updateCamera(camera: Camera) {
        if (camera != clientState.camera) {
            clientState = clientState.copy(camera = camera)
        }
    }

    private fun recordCamera(time: Double) {
        val last = recentCameras.lastOrNull()
        if (last != null && last.time >= time) {
            recentCameras.removeLast()
        }

        val previous = recentCameras.lastOrNull()
        if (
            previous != null &&
                previous.viewEntity == clientState.viewEntity &&
                previous.camera == clientState.camera
        ) {
            return
        }

        val camera = clientState.camera
        recentCameras.addLast(
            CameraSample(
                time = time,
                camera =
                    camera.copy(
                        origin = camera.origin.cpy(),
                        angles = camera.angles.cpy(),
                        aim = camera.aim.cpy(),
                    ),
                viewEntity = clientState.viewEntity,
            ),
        )

        while (recentCameras.size > CAMERA_RECENT) recentCameras.removeFirst()
    }

    private fun recordSnapshot(time: Double) {
        (val sequence, val serverTimeBits) = networkDecoder.latestSnapshot() ?: return
        if (sequence != snapshotSequence || serverTimeBits != snapshotServerTime) {
            snapshotSequence = sequence
            snapshotServerTime = serverTimeBits
            snapshotTime = time
        }
    }

    private fun cameraPath(
        before: CameraSample,
        after: CameraSample,
    ): Boolean {
        if (before.viewEntity != after.viewEntity) return false

        val dx = after.camera.origin.x - before.camera.origin.x
        val dy = after.camera.origin.y - before.camera.origin.y
        val dz = after.camera.origin.z - before.camera.origin.z

        return dx * dx + dy * dy + dz * dz <= TELEPORT * TELEPORT
    }

    private fun lerp(
        before: Vector3,
        after: Vector3,
        fraction: Float,
    ): Vector3 =
        Vector3(
            before.x + (after.x - before.x) * fraction,
            before.y + (after.y - before.y) * fraction,
            before.z + (after.z - before.z) * fraction,
        )

    private fun lerpAngles(
        before: Vector3,
        after: Vector3,
        fraction: Float,
    ): Vector3 =
        Vector3(
            before.x + (after.x - before.x) * fraction,
            before.y + halfTurn(after.y - before.y) * fraction,
            before.z + (after.z - before.z) * fraction,
        )

    private fun halfTurn(angle: Float): Float {
        var wrapped = angle - truncate(angle / 360f) * 360f
        if (wrapped > 180f) wrapped -= 360f else if (wrapped < -180f) wrapped += 360f
        return wrapped
    }

    private fun refreshState() {
        val latest = networkDecoder.latestSnapshot()
        val entities = latest?.entities ?: clientState.entities
        updateSequenceChanges(entities, latest?.serverTimeBits)
        val players = networkDecoder.players
        val spectatorEntities = networkDecoder.spectatorEntities
        val status = networkDecoder.status
        val chat = networkDecoder.chat
        val kills = networkDecoder.killFeed
        val events = networkDecoder.gameEvents
        val scoreRows: List<ScoreRow> = networkDecoder.scoreRows
        val scoreboard = networkDecoder.scoreboard
        val textMessages = networkDecoder.textMessages
        val agHud = networkDecoder.agHud
        if (
            entities !== clientState.entities ||
                players != clientState.players ||
                spectatorEntities != clientState.spectatorEntities ||
                status != clientState.status ||
                chat != clientState.chat ||
                kills != clientState.kills ||
                events != clientState.events ||
                scoreRows != clientState.scoreRows ||
                scoreboard != clientState.scoreboard ||
                textMessages != clientState.textMessages ||
                agHud != clientState.agHud
        ) {
            clientState =
                clientState.copy(
                    entities = entities,
                    players = players,
                    spectatorEntities = spectatorEntities,
                    status = status,
                    chat = chat,
                    kills = kills,
                    events = events,
                    scoreRows = scoreRows,
                    scoreboard = scoreboard,
                    textMessages = textMessages,
                    agHud = agHud,
                )
        }
    }

    private fun updateSequenceChanges(
        entities: List<EntityState>,
        serverTimeBits: Int?,
    ) {
        val previous = clientState.entities.associateBy { it.number }
        val heldAt = Float.fromBits(serverTimeBits ?: 0).toDouble()
        val next = HashMap<Int, SequenceChange>()
        for (entity in entities) {
            val old = previous[entity.number] ?: continue

            val modelIndex = entity.intField("modelindex")
            if (old.intField("modelindex") != modelIndex) continue

            val sequence = entity.intField("sequence")
            val change =
                if (old.intField("sequence") != sequence) {
                    SequenceChange(
                        sequence = old.intField("sequence"),
                        frame = old.floatField("frame"),
                        framerate = old.floatField("framerate"),
                        animtime = old.floatField("animtime"),
                        blending = List(2) { old.floatField("blending[$it]") },
                        heldAt = heldAt,
                        at = entity.floatField("animtime"),
                    )
                } else {
                    sequenceChanges[entity.number]
                }
            if (change != null) next[entity.number] = change
        }

        sequenceChanges = next
    }
}

/** Last applied group, session number and simulation time. */
data class Position(val group: Long, val segment: Int, val time: Double)
