package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.SimulationException
import io.github.nanamochi.gsdem.dem.demo.DemoReader
import io.github.nanamochi.gsdem.dem.demo.types.ClientData
import io.github.nanamochi.gsdem.dem.demo.types.Header
import io.github.nanamochi.gsdem.dem.demo.types.LegacyNetwork
import io.github.nanamochi.gsdem.dem.demo.types.LegacyRefParams
import io.github.nanamochi.gsdem.dem.demo.types.NetworkMessage
import io.github.nanamochi.gsdem.dem.message.LegacySvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcLightStyle
import io.github.nanamochi.gsdem.dem.message.SvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcSetView
import io.github.nanamochi.gsdem.dem.message.types.ParsedMessage
import io.github.nanamochi.gsdem.dem.protocol.Protocols
import io.github.nanamochi.gsdem.simulation.state.Camera
import io.github.nanamochi.gsdem.simulation.state.ClientState
import io.github.nanamochi.gsdem.simulation.state.NetworkDecoder
import io.github.nanamochi.gsdem.simulation.state.ScoreRow
import io.github.nanamochi.gsdem.simulation.state.ScoreboardState
import io.github.nanamochi.gsdem.simulation.state.Status
import java.nio.file.Files
import java.nio.file.Path
import java.util.TreeMap
import kotlin.math.truncate
import kotlinx.io.bytestring.ByteString
import kotlinx.io.bytestring.decodeToString

private const val DEFAULT_FOV = 90f
private const val CHECKPOINT_INTERVAL = 10.0
private const val CAMERA_INTERPOLATION = 0.1
private const val CAMERA_TELEPORT = 128f
private const val CAMERA_RECENT = 64

/** Sequential simulation of one demo. Moving back restarts from the first group. */
class Simulation(bytes: ByteArray) {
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
    private var legacyViewHeight = 0f
    private var legacyPunchAngle = Vector3.Zero.cpy()
    private var clientState = initialState()
    private val recentCameras = ArrayDeque<CameraSample>()
    private val checkpoints = TreeMap<Double, Checkpoint>()

    init {
        checkpoints[0.0] = captureCheckpoint(0.0)
    }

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

    fun presentedCamera(seconds: Double): Camera {
        if (recentCameras.isEmpty()) return clientState.camera

        val render = seconds - CAMERA_INTERPOLATION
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

    val atEnd: Boolean
        get() = exhausted

    /** Applies the next group. Returns false at the end or after an error. */
    fun step(): Boolean {
        if (stoppedState != null) return false
        return applyNext()
    }

    /** Applies every group up to [seconds]. A lower value restarts from the first group. */
    fun advanceTo(seconds: Double) {
        val target = seconds.coerceAtLeast(0.0)
        if (target < reached) {
            restoreCheckpoint(target)
        } else {
            val checkpoint = checkpoints.floorEntry(target)?.value
            if (checkpoint != null && checkpoint.time > reached) restoreCheckpoint(checkpoint.time)
        }
        while (true) {
            val group = peek() ?: break
            if (group.time > target) break
            applyNext()
            if (stoppedState != null) break
        }
    }

    /** Applies groups up to [group], or until the demo ends. */
    fun seekGroup(group: Long) {
        if ((positionState?.group ?: -1L) > group) reset()
        while (true) {
            val current = positionState
            if (current != null && current.group >= group) break
            if (!step()) break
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
            status = Status(),
            chat = emptyList(),
            kills = emptyList(),
            events = emptyList(),
            scoreRows = emptyList(),
            scoreboard = ScoreboardState(),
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
        legacyViewHeight = 0f
        legacyPunchAngle = Vector3.Zero.cpy()
        clientState = initialState()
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
        positionState = Position(group.number, networkDecoder.segment, group.time)
        if (group.time > reached) reached = group.time
        saveCheckpoint(group.time)
    }

    private fun saveCheckpoint(time: Double) {
        if (checkpoints.containsKey(time)) return

        val previous = checkpoints.floorEntry(time)
        if (previous != null) {
            val checkpoint = previous.value
            if (time - checkpoint.time < CHECKPOINT_INTERVAL) return
        }

        checkpoints[time] = captureCheckpoint(time)
    }

    private fun restoreCheckpoint(target: Double) {
        val checkpoint = checkpoints.floorEntry(target)?.value ?: return

        frameReader.restore(checkpoint.frameReader)
        networkDecoder = checkpoint.decoder.copy()
        legacySimOrigin = checkpoint.legacySimOrigin.cpy()
        legacyViewHeight = checkpoint.legacyViewHeight
        legacyPunchAngle = checkpoint.legacyPunchAngle.cpy()
        clientState = checkpoint.clientState
        recentCameras.clear()
        recentCameras.addAll(checkpoint.recentCameras)
        positionState = checkpoint.position
        reached = checkpoint.reach
        exhausted = checkpoint.exhausted
        stoppedState = checkpoint.stopped
        next = null
    }

    private fun captureCheckpoint(time: Double): Checkpoint =
        Checkpoint(
            time = time,
            decoder = networkDecoder.copy(),
            frameReader = frameReader.state(),
            legacySimOrigin = legacySimOrigin.cpy(),
            legacyViewHeight = legacyViewHeight,
            legacyPunchAngle = legacyPunchAngle.cpy(),
            clientState = clientState,
            recentCameras = recentCameras.toList(),
            position = positionState,
            reach = reached,
            exhausted = exhausted,
            stopped = stoppedState,
        )

    private data class Checkpoint(
        val time: Double,
        val decoder: NetworkDecoder,
        val frameReader: FrameReader.State,
        val legacySimOrigin: Vector3,
        val legacyViewHeight: Float,
        val legacyPunchAngle: Vector3,
        val clientState: ClientState,
        val recentCameras: List<CameraSample>,
        val position: Position?,
        val reach: Double,
        val exhausted: Boolean,
        val stopped: SimulationException?,
    )

    private fun dispatch(
        record: Record,
        time: Double,
    ) {
        when (val body = record.body) {
            is NetworkMessage -> {
                networkDecoder.networkFrame(
                    body.sequence[0].toLong() and 0xFFFF_FFFFL,
                    body.message.toByteArray(),
                    ::onMessage,
                )
                refreshState()
                val origin = body.viewOrg()
                val angles = body.viewAngles()
                val aim = body.clViewAngles()
                updateCamera(clientState.camera.copy(origin = origin, angles = angles, aim = aim))
                recordCamera(time)
            }
            is LegacyNetwork -> {
                networkDecoder.legacyNetworkFrame(body.message.toByteArray(), ::onMessage)
                refreshState()
                legacySimOrigin = body.viewOrigin.cpy()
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
                    )
                )
                recordCamera(time)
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
                    )
                )
                recordCamera(time)
            }
            else -> Unit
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
            else -> Unit
        }
    }

    private fun updateMap(value: ByteString) {
        clientState = initialState(value.decodeToString())
        recentCameras.clear()
        legacySimOrigin = Vector3.Zero.cpy()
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
            )
        )

        while (recentCameras.size > CAMERA_RECENT) recentCameras.removeFirst()
    }

    private fun cameraPath(
        before: CameraSample,
        after: CameraSample,
    ): Boolean {
        if (before.viewEntity != after.viewEntity) return false

        val dx = after.camera.origin.x - before.camera.origin.x
        val dy = after.camera.origin.y - before.camera.origin.y
        val dz = after.camera.origin.z - before.camera.origin.z

        return dx * dx + dy * dy + dz * dz <= CAMERA_TELEPORT * CAMERA_TELEPORT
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
        val entities = networkDecoder.latestSnapshot()?.entities ?: clientState.entities
        val players = networkDecoder.players
        val status = networkDecoder.status
        val chat = networkDecoder.chat
        val kills = networkDecoder.killFeed
        val events = networkDecoder.gameEvents
        val scoreRows: List<ScoreRow> = networkDecoder.scoreRows
        val scoreboard = networkDecoder.scoreboard
        if (
            entities !== clientState.entities ||
                players != clientState.players ||
                status != clientState.status ||
                chat != clientState.chat ||
                kills != clientState.kills ||
                events != clientState.events ||
                scoreRows != clientState.scoreRows ||
                scoreboard != clientState.scoreboard
        ) {
            clientState =
                clientState.copy(
                    entities = entities,
                    players = players,
                    status = status,
                    chat = chat,
                    kills = kills,
                    events = events,
                    scoreRows = scoreRows,
                    scoreboard = scoreboard,
                )
        }
    }
}

private data class CameraSample(
    val time: Double,
    val camera: Camera,
    val viewEntity: Int,
)

/** Last applied group, session number and simulation time. */
data class Position(val group: Long, val segment: Int, val time: Double)
