package io.github.nanamochi.gsdem.dem.demo

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.demo.types.*

/**
 * Writes a demo header, frame records and directory entries through an internal [BinaryWriter].
 * Header names are zero-padded to the width of the demo protocol.
 *
 * ```kotlin
 * val demo = DemoReader(bytes)
 * val writer = DemoWriter()
 * writer.writeHeader(demo.header)
 * for (index in demo.entries.indices) {
 *     for (located in demo.readFrames(index)) {
 *         writer.writeFrame(located.frame)
 *     }
 * }
 * writer.writeDirectory(demo.entries)
 * val copy = writer.toByteArray()
 * ```
 */
class DemoWriter {
    private val writer = BinaryWriter()

    /** Writes the demo header. */
    fun writeHeader(header: Header) {
        val nameLength =
            if (header.headerSize == LEGACY_HEADER_SIZE) LEGACY_MAP_NAME_SIZE else MAP_NAME_SIZE

        writer.writeBytes(DEMO_MAGIC)
        writer.writeInt(header.demoProtocol)
        writer.writeInt(header.networkProtocol)
        writeCString(header.mapName, nameLength)
        writeCString(header.gameDirectory, nameLength)
        writer.writeUInt(header.mapChecksum)
        writer.writeInt(header.directoryOffset)
    }

    /** Writes the directory entries. */
    fun writeDirectory(entries: List<DirectoryEntry>) {
        writer.writeInt(entries.size)

        for ((entryType, description, flags, cdTrack, trackTimeBits, frameCount, offset, length) in
            entries) {
            writer.writeInt(entryType)
            writeCString(description, DESCRIPTION_SIZE)
            writer.writeInt(flags)
            writer.writeInt(cdTrack)
            writer.writeInt(trackTimeBits)
            writer.writeInt(frameCount)
            writer.writeInt(offset)
            writer.writeInt(length)
        }
    }

    /** Writes one frame. */
    fun writeFrame(frame: Frame) {
        writer.writeUByte(frame.type)
        writer.writeInt(frame.timeBits)
        writer.writeInt(frame.frame)

        when (val body = frame.frameData) {
            is NetworkMessage -> {
                writer.writeBytes(body.demoInfo)
                body.sequence.forEach(writer::writeInt)
                writer.writeInt(body.message.size)
                writer.writeBytes(body.message)
            }
            DemoStart,
            NextSection -> Unit
            is ConsoleCommand -> writeCString(body.command, CONSOLE_COMMAND_SIZE)
            is ClientData -> {
                writeVec3(body.origin)
                writeVec3(body.viewAngles)
                writer.writeInt(body.weaponBits)
                writer.writeFloat(body.fov)
            }
            is Event -> {
                writer.writeInt(body.flags)
                writer.writeInt(body.index)
                writer.writeFloat(body.delay)
                val args = body.args
                writer.writeInt(args.flags)
                writer.writeInt(args.entityIndex)
                writeVec3(args.origin)
                writeVec3(args.angles)
                writeVec3(args.velocity)
                writer.writeInt(args.ducking)
                writer.writeFloat(args.fparam1)
                writer.writeFloat(args.fparam2)
                writer.writeInt(args.iparam1)
                writer.writeInt(args.iparam2)
                writer.writeInt(args.bparam1)
                writer.writeInt(args.bparam2)
            }
            is WeaponAnimation -> {
                writer.writeInt(body.sequence)
                writer.writeInt(body.body)
            }
            is Sound -> {
                writer.writeInt(body.channel)
                writer.writeInt(body.sample.size)
                writer.writeBytes(body.sample)
                writer.writeFloat(body.attenuation)
                writer.writeFloat(body.volume)
                writer.writeInt(body.flags)
                writer.writeInt(body.pitch)
            }
            is DemoBuffer -> {
                writer.writeInt(body.buffer.size)
                writer.writeBytes(body.buffer)
            }
            is LegacyNetwork -> {
                writer.writeFloat(body.viewAngles.x)
                writer.writeFloat(body.viewOrigin.x)
                writer.writeFloat(body.viewAngles.y)
                writer.writeFloat(body.viewOrigin.y)
                writer.writeFloat(body.viewAngles.z)
                writer.writeFloat(body.viewOrigin.z)
                writer.writeInt(body.message.size)
                writer.writeBytes(body.message)
            }
            is LegacySequence -> body.sequence.forEach(writer::writeInt)
            LegacyEmptyRecord -> Unit
            is LegacyRefParams -> writer.writeBytes(body.snapshot)
            is LegacyBuffer -> writer.writeBytes(body.buffer)
        }
    }

    /** Returns the written demo bytes. */
    fun toByteArray(): ByteArray = writer.toByteArray()

    private fun writeVec3(vector: Vector3) {
        writer.writeFloat(vector.x)
        writer.writeFloat(vector.y)
        writer.writeFloat(vector.z)
    }

    private fun writeCString(value: String, length: Int) {
        val encoded = value.encodeToByteArray()

        require(encoded.size <= length) { "string exceeds $length bytes" }

        val out = ByteArray(length)
        encoded.copyInto(out)
        writer.writeBytes(out)
    }
}
