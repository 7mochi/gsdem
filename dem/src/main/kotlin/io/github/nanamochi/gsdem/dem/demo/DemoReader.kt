package io.github.nanamochi.gsdem.dem.demo

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.DemoFormatException
import io.github.nanamochi.gsdem.dem.MAX_DEMO_BUFFER
import io.github.nanamochi.gsdem.dem.MAX_DIRECTORY_ENTRIES
import io.github.nanamochi.gsdem.dem.MAX_NETWORK_MESSAGE
import io.github.nanamochi.gsdem.dem.MAX_SOUND_SAMPLE
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.demo.types.*
import kotlinx.io.EOFException

/**
 * Reads the header, directory, and frame records of a GoldSrc demo file. This layer treats network
 * message payloads as unparsed bytes.
 *
 * ```kotlin
 * val demo = DemoReader(bytes)
 * val header = demo.header
 * // Header(demoProtocol = 5, networkProtocol = 48, mapName = "crossfire",
 * //     gameDirectory = "valve", mapChecksum = 1234567890L, directoryOffset = 544)
 *
 * val protocol = Protocols.select(header.demoProtocol, header.networkProtocol)
 * for (located in demo.readFrames(0)) {
 *     val data = located.frame.frameData as? NetworkMessage ?: continue
 *     val messages = protocol.decodeAll(data.message, DemoState())
 *     // ParsedMessage(opcode = 11, start = 0, end = 245, message = SvcServerInfo(...))
 * }
 * ```
 */
class DemoReader(private val bytes: ByteArray) {
    val fileLength: Int
        get() = bytes.size

    val header: Header
    val headerLength: Int
    val entries: List<DirectoryEntry>
    val demoInfoLength: Int

    init {
        header = parseDemoHeader(bytes, fileLength)
        headerLength = header.headerSize
        demoInfoLength = selectDemoInfoLength(header)
        entries = parseDirectory()
    }

    /** Returns the cursor at the start of directory entry [entryIndex]. */
    fun frameCursor(entryIndex: Int): FrameCursor {
        val entry =
            entries.getOrNull(entryIndex)
                ?: throw DemoFormatException("directory entry $entryIndex of ${entries.size}")

        entry.validateRegion(fileLength, headerLength)

        return FrameCursor(entryIndex, entry.frameOffset, 0, 0, 0)
    }

    /** Validates and returns [cursor] for directory entry [entryIndex]. */
    fun frameCursor(entryIndex: Int, cursor: FrameCursor): FrameCursor {
        val entry =
            entries.getOrNull(entryIndex)
                ?: throw DemoFormatException("directory entry $entryIndex of ${entries.size}")

        entry.validateRegion(fileLength, headerLength)
        val start = entry.frameOffset
        val end = start + entry.fileLength
        if (cursor.entry != entryIndex) {
            throw DemoFormatException(
                "cursor entry ${cursor.entry} does not match directory entry $entryIndex"
            )
        }
        if (cursor.position !in start..end) {
            throw DemoFormatException(
                "cursor position ${cursor.position} is outside entry $entryIndex " +
                    "region $start..$end"
            )
        }
        if (cursor.ordinal < 0 || cursor.terminalRecords < 0 || cursor.recordsAfterTerminal < 0) {
            throw DemoFormatException("cursor counters must not be negative")
        }

        return cursor
    }

    /** Reads the frame at [cursor]. Returns the frame and the cursor for the next read, or null. */
    fun nextFrame(cursor: FrameCursor): FrameStep? {
        val entry = entries[cursor.entry]
        val end = entry.frameOffset + entry.fileLength
        val offset = cursor.position
        if (offset == end) {
            if (cursor.terminalRecords == 0L) {
                throw DemoFormatException(
                    "entry ${cursor.entry}, frame ${cursor.ordinal} at byte $offset: " +
                        "entry ended without a NextSection record"
                )
            }
            return null
        }

        val reader = BinaryReader(bytes, start = offset, limit = end)
        val frame =
            try {
                parseFrame(reader)
            } catch (cause: EOFException) {
                throw DemoFormatException(
                    "entry ${cursor.entry}, frame ${cursor.ordinal} at byte $offset: ${cause.message}",
                    cause,
                )
            } catch (cause: IllegalArgumentException) {
                throw DemoFormatException(
                    "entry ${cursor.entry}, frame ${cursor.ordinal} at byte $offset: ${cause.message}",
                    cause,
                )
            } catch (cause: DemoFormatException) {
                throw DemoFormatException(
                    "entry ${cursor.entry}, frame ${cursor.ordinal} at byte $offset: ${cause.message}",
                    cause,
                )
            }

        var terminalRecords = cursor.terminalRecords
        var recordsAfterTerminal = cursor.recordsAfterTerminal
        if (frame.frameData === NextSection) {
            terminalRecords++
        } else if (terminalRecords > 0) {
            recordsAfterTerminal++
        }

        val located = LocatedFrame(cursor.ordinal, offset, frame)
        val next =
            cursor.copy(
                position = reader.position,
                ordinal = cursor.ordinal + 1,
                terminalRecords = terminalRecords,
                recordsAfterTerminal = recordsAfterTerminal,
            )

        return FrameStep(located, next)
    }

    /** Streams the frames of directory entry [entryIndex]. */
    fun frames(entryIndex: Int): Sequence<LocatedFrame> = sequence {
        var cursor = frameCursor(entryIndex)
        while (true) {
            val step = nextFrame(cursor) ?: break
            yield(step.frame)
            cursor = step.cursor
        }
    }

    /** Reads every frame of directory entry [entryIndex] into memory. */
    fun readFrames(entryIndex: Int): List<LocatedFrame> = frames(entryIndex).toList()

    private fun selectDemoInfoLength(header: Header): Int =
        when {
            header.demoProtocol == 4 -> 0
            header.networkProtocol < 45 -> PRE_45_DEMO_INFO_SIZE
            else -> DEMO_INFO_SIZE
        }

    private fun readCString(reader: BinaryReader, length: Int): String {
        val raw = reader.readBytes(length)
        val end = raw.indexOf(0.toByte())

        return raw.copyOfRange(0, if (end == -1) raw.size else end).decodeToString()
    }

    private fun parseDirectory(): List<DirectoryEntry> {
        val offset = header.directoryOffset
        if (offset == 0) {
            throw DemoFormatException(
                "directory offset is zero: the recording is probably incomplete " +
                    "(sequential recovery is not implemented)"
            )
        }

        if (offset < headerLength || offset.toLong() + 4 > fileLength) {
            throw DemoFormatException(
                "directory offset $offset is outside $headerLength..$fileLength"
            )
        }

        val reader = BinaryReader(bytes)
        reader.seek(offset)

        val count = reader.readInt()
        if (count !in 0..MAX_DIRECTORY_ENTRIES) {
            throw DemoFormatException("directory entry count $count (limit $MAX_DIRECTORY_ENTRIES)")
        }

        val tableEnd = offset.toLong() + 4 + count.toLong() * DIRECTORY_ENTRY_SIZE
        if (tableEnd > fileLength) {
            throw DemoFormatException(
                "directory table ends at $tableEnd, file is $fileLength bytes"
            )
        }

        val entries = ArrayList<DirectoryEntry>(count)
        repeat(count) {
            val entryType = reader.readInt()
            val description = readCString(reader, DESCRIPTION_SIZE)
            val flags = reader.readInt()
            val cdTrack = reader.readInt()
            val trackTimeBits = reader.readInt()
            val frameCount = reader.readInt()
            val entryOffset = reader.readInt()
            val length = reader.readInt()

            entries.add(
                DirectoryEntry(
                    entryType,
                    description,
                    flags,
                    cdTrack,
                    trackTimeBits,
                    frameCount,
                    entryOffset,
                    length,
                )
            )
        }

        return entries
    }

    private fun parseFrame(reader: BinaryReader): Frame {
        val type = reader.readUByte()
        val timeBits = reader.readInt()
        val frameNumber = reader.readInt()
        if (!Float.fromBits(timeBits).isFinite()) {
            throw DemoFormatException(
                "non-finite frame time (bits ${timeBits.toUInt().toString(16)})"
            )
        }

        val body: FrameData =
            if (header.demoProtocol == 4) parseLegacyBody(type, reader) else parseBody(type, reader)

        return Frame(type, timeBits, frameNumber, body)
    }

    private fun parseLegacyBody(type: Int, reader: BinaryReader): FrameData =
        when (LegacyFrameType.from(type)) {
            LegacyFrameType.NetworkStart,
            LegacyFrameType.Network -> {
                val viewAngles = FloatArray(3)
                val viewOrigin = FloatArray(3)
                for (i in 0 until 3) {
                    viewAngles[i] = reader.readFloat()
                    viewOrigin[i] = reader.readFloat()
                }
                val message = readSized(reader, "network message", MAX_NETWORK_MESSAGE)
                LegacyNetwork(
                    Vector3(viewAngles[0], viewAngles[1], viewAngles[2]),
                    Vector3(viewOrigin[0], viewOrigin[1], viewOrigin[2]),
                    message,
                )
            }
            LegacyFrameType.DemoStart -> DemoStart
            LegacyFrameType.NetworkSequence ->
                LegacySequence(List(LEGACY_SEQUENCE_SIZE) { reader.readInt() })
            LegacyFrameType.EmptyRecord -> LegacyEmptyRecord
            LegacyFrameType.ConsoleCommand -> ConsoleCommand(readCommand(reader))
            LegacyFrameType.RefParams -> LegacyRefParams(reader.readBytes(LEGACY_REF_PARAMS_SIZE))
            LegacyFrameType.Buffer -> LegacyBuffer(reader.readBytes(LEGACY_BUFFER_SIZE))
            LegacyFrameType.NextSection -> NextSection
            null -> throw DemoFormatException("unknown demo protocol 4 frame type $type")
        }

    private fun parseBody(type: Int, reader: BinaryReader): FrameData =
        when (FrameType.from(type)) {
            FrameType.NetworkStart,
            FrameType.Network -> {
                val demoInfo = reader.readBytes(demoInfoLength)
                val sequence = List(7) { reader.readInt() }
                val message = readSized(reader, "network message", MAX_NETWORK_MESSAGE)
                NetworkMessage(demoInfo, sequence, message)
            }
            FrameType.DemoStart -> DemoStart
            FrameType.ConsoleCommand -> ConsoleCommand(readCommand(reader))
            FrameType.ClientData ->
                ClientData(
                    readVec3(reader),
                    readVec3(reader),
                    reader.readInt(),
                    reader.readFloat(),
                )
            FrameType.NextSection -> NextSection
            FrameType.Event ->
                Event(
                    reader.readInt(),
                    reader.readInt(),
                    reader.readFloat(),
                    EventArgs(
                        reader.readInt(),
                        reader.readInt(),
                        readVec3(reader),
                        readVec3(reader),
                        readVec3(reader),
                        reader.readInt(),
                        reader.readFloat(),
                        reader.readFloat(),
                        reader.readInt(),
                        reader.readInt(),
                        reader.readInt(),
                        reader.readInt(),
                    ),
                )
            FrameType.WeaponAnim -> WeaponAnimation(reader.readInt(), reader.readInt())
            FrameType.Sound -> {
                val channel = reader.readInt()
                val sample = readSized(reader, "sound sample", MAX_SOUND_SAMPLE)
                val attenuation = reader.readFloat()
                val volume = reader.readFloat()
                val flags = reader.readInt()
                val pitch = reader.readInt()
                Sound(channel, sample, attenuation, volume, flags, pitch)
            }
            FrameType.DemoBuffer -> DemoBuffer(readSized(reader, "demo buffer", MAX_DEMO_BUFFER))
            null -> throw DemoFormatException("unknown frame type $type")
        }

    private fun readVec3(reader: BinaryReader): Vector3 =
        Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())

    private fun readCommand(reader: BinaryReader): String {
        val raw = reader.readBytes(CONSOLE_COMMAND_SIZE)
        val end = raw.indexOf(0.toByte())
        return raw.copyOfRange(0, if (end == -1) raw.size else end).decodeToString()
    }

    private fun readSized(reader: BinaryReader, field: String, limit: Int): ByteArray {
        val length = reader.readInt()
        if (length < 0) throw DemoFormatException("negative $field length $length")
        if (length > limit) throw DemoFormatException("$field length $length exceeds limit $limit")
        return reader.readBytes(length)
    }
}
