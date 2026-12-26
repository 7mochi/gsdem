package io.github.nanamochi.gsdem.simulation

import io.github.nanamochi.gsdem.dem.demo.DemoReader
import io.github.nanamochi.gsdem.dem.demo.FrameCursor
import io.github.nanamochi.gsdem.dem.demo.LocatedFrame
import io.github.nanamochi.gsdem.dem.demo.types.FrameData
import io.github.nanamochi.gsdem.dem.demo.types.NextSection

/** Position of a record in the demo file. */
data class FrameLocation(
    val entry: Int,
    val ordinal: Long,
    val offset: Int,
    val timeBits: Int,
    val frameNumber: Int,
) {
    /** Record time from the directory entry clock in seconds. */
    fun time(): Float = Float.fromBits(timeBits)

    /**
     * Record time on the simulation clock in seconds. Records in the LOADING entry count as zero.
     */
    fun simulationTime(): Double = if (entry == 0) 0.0 else time().toDouble()
}

/** Demo record and location in the file. */
data class Record(val location: FrameLocation, val body: FrameData)

/** Demo records written for one frame. */
data class FrameGroup(
    val number: Long,
    val entry: Int,
    val frameNumber: Int,
    val time: Double,
    val records: List<Record>,
)

/** Reads demo records grouped by directory entry and frame number. */
class FrameReader(private val reader: DemoReader) {
    internal class State(
        internal val at: FrameCursor?,
        internal val ahead: AheadRecord?,
        internal val nextGroupNumber: Long,
    )

    private var at: FrameCursor? = entryStart(0)
    private var ahead: AheadRecord? = null
    private var nextGroupNumber: Long = 0

    internal fun state(): State = State(at, ahead, nextGroupNumber)

    internal fun restore(state: State) {
        at = state.at
        ahead = state.ahead
        nextGroupNumber = state.nextGroupNumber
    }

    private fun entryStart(entry: Int): FrameCursor? =
        if (entry >= reader.entries.size) null else reader.frameCursor(entry)

    /** Returns the next group, or null at the end. */
    fun nextGroup(): FrameGroup? {
        val building = Building()
        ahead?.let { [entry, frame] ->
            building.add(entry, frame)
            ahead = null
        }

        while (true) {
            val current = at ?: break
            var cursor = reader.frameCursor(current.entry, current)
            var ended = true
            while (true) {
                val [frame, nextCursor] = reader.nextFrame(cursor) ?: break
                cursor = nextCursor
                val past = building.add(current.entry, frame)
                if (past != null) {
                    ahead = AheadRecord(current.entry, past)
                    ended = false
                    break
                }
            }

            if (!ended) {
                at = cursor
                break
            }
            at = entryStart(current.entry + 1)
        }

        val [entry, frameNumber] = building.key ?: return null
        val group =
            FrameGroup(
                number = nextGroupNumber,
                entry = entry,
                frameNumber = frameNumber,
                time = building.time,
                records = building.records.toList(),
            )
        nextGroupNumber++
        return group
    }
}

internal data class AheadRecord(val entry: Int, val frame: LocatedFrame)

private data class GroupKey(val entry: Int, val frameNumber: Int)

private class Building {
    var key: GroupKey? = null
    var time: Double = 0.0
    val records = ArrayList<Record>()

    /** Adds a record and returns it if it belongs to the next group. */
    fun add(entry: Int, frame: LocatedFrame): LocatedFrame? {
        val key = GroupKey(entry, frame.frame.frame)
        val current = this.key
        if (current != null && current != key) return frame
        if (frame.frame.frameData === NextSection) return null

        val location =
            FrameLocation(
                entry = entry,
                ordinal = frame.ordinal,
                offset = frame.offset,
                timeBits = frame.frame.timeBits,
                frameNumber = frame.frame.frame,
            )
        if (current == null) {
            this.key = key
            time = location.simulationTime()
        }

        records.add(Record(location, frame.frame.frameData))

        return null
    }
}
