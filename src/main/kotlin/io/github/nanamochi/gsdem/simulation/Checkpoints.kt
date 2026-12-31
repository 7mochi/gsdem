package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.SimulationException
import io.github.nanamochi.gsdem.simulation.state.Camera
import io.github.nanamochi.gsdem.simulation.state.ClientState
import io.github.nanamochi.gsdem.simulation.state.EffectState
import io.github.nanamochi.gsdem.simulation.state.GaitTrack
import io.github.nanamochi.gsdem.simulation.state.NetworkDecoder
import io.github.nanamochi.gsdem.simulation.state.SequenceChange

private const val CHECKPOINT_INTERVAL = 2.0
private const val CHECKPOINT_BUDGET = 256L * 1024 * 1024

/** Saved checkpoints ordered by group. */
internal class Checkpoints(
    private var spacing: Double = CHECKPOINT_INTERVAL,
    private val budget: Long = CHECKPOINT_BUDGET,
) {
    private val checkpoints = ArrayList<Checkpoint>()
    private var bytes = 0L

    @Synchronized
    fun due(position: Position): Boolean {
        val at = partitionPoint { it.position.group <= position.group }
        val before = checkpoints.getOrNull(at - 1) ?: return true
        if (before.position.group == position.group) return false

        return before.position.segment != position.segment || position.time - before.time >= spacing
    }

    @Synchronized
    fun insert(checkpoint: Checkpoint) {
        val at = partitionPoint { it.position.group < checkpoint.position.group }
        if (checkpoints.getOrNull(at)?.position?.group == checkpoint.position.group) return

        bytes += checkpoint.bytes
        checkpoints.add(at, checkpoint)

        while (bytes > budget && checkpoints.size > 1) {
            val kept = checkpoints.filterIndexed { index, _ -> index % 2 == 0 }
            checkpoints.clear()
            checkpoints.addAll(kept)
            bytes = checkpoints.sumOf { it.bytes }
            spacing *= 2.0
        }
    }

    @Synchronized fun last(): Checkpoint? = checkpoints.lastOrNull()

    @Synchronized
    fun forTime(time: Double): Checkpoint? {
        val at = partitionPoint { it.reach <= time }

        return checkpoints.getOrNull(at - 1)
    }

    private inline fun partitionPoint(predicate: (Checkpoint) -> Boolean): Int {
        var low = 0
        var high = checkpoints.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (predicate(checkpoints[mid])) low = mid + 1 else high = mid
        }

        return low
    }
}

internal data class Checkpoint(
    val time: Double,
    val position: Position,
    val reach: Double,
    val bytes: Long,
    val decoder: NetworkDecoder,
    val frameReader: FrameReader.State,
    val legacySimOrigin: Vector3,
    val playerOrigin: Vector3,
    val legacyViewHeight: Float,
    val legacyPunchAngle: Vector3,
    val clientState: ClientState,
    val snapshotSequence: Long,
    val snapshotServerTime: Int,
    val snapshotTime: Double,
    val gaitTracks: Map<Int, GaitTrack>,
    val lastGaitTime: Double?,
    val sequenceChanges: Map<Int, SequenceChange>,
    val effects: EffectState,
    val crowbarSwings: Int,
    val recentCameras: List<CameraSample>,
    val exhausted: Boolean,
    val stopped: SimulationException?,
)

internal data class CameraSample(
    val time: Double,
    val camera: Camera,
    val viewEntity: Int,
)

internal fun checkpointBytes(
    decoder: NetworkDecoder,
    effects: EffectState,
    clientState: ClientState,
    cameras: List<CameraSample>,
    gaitTracks: Map<Int, GaitTrack>,
    sequenceChanges: Map<Int, SequenceChange>,
): Long {
    var bytes = 512L
    bytes += decoder.retainedBytes()
    bytes += effects.retainedBytes()
    bytes += clientState.entities.size * 32L
    bytes += cameras.size * 96L
    bytes += gaitTracks.size * 96L
    bytes += sequenceChanges.size * 96L

    return bytes
}
