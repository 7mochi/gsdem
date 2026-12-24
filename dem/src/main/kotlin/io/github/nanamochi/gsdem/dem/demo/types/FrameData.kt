package io.github.nanamochi.gsdem.dem.demo.types

import com.badlogic.gdx.math.Vector3
import kotlinx.io.bytestring.ByteString

internal const val DEMO_INFO_SIZE = 436
internal const val PRE_45_DEMO_INFO_SIZE = 532
internal const val CONSOLE_COMMAND_SIZE = 64

/**
 * Body of a demo frame. The frame's type byte selects the variant. Empty records such as
 * [DemoStart] end at the frame header, while other variants store the record's decoded fields or
 * payload bytes.
 */
sealed interface FrameData

/** Empty record for [FrameType.DemoStart] (2) that starts a playback section. */
data object DemoStart : FrameData

/** Empty record for [FrameType.NextSection] (5) that ends a directory entry's frame stream. */
data object NextSection : FrameData

/**
 * Network frame for [FrameType.NetworkStart] (0) and [FrameType.Network] (1). Contains recorded
 * demo info, sequence state and the network message payload as unparsed bytes.
 *
 * The demo info block is 436 bytes for network protocol 45 and later, and 532 bytes for protocols
 * 41–44.
 */
data class NetworkMessage(
    /** Recorded demo info block. */
    val demoInfo: ByteString,
    val sequence: List<Int>,
    val message: ByteString,
) : FrameData {
    constructor(
        demoInfo: ByteArray,
        sequence: List<Int>,
        message: ByteArray,
    ) : this(ByteString(demoInfo), sequence, ByteString(message))

    init {
        require(demoInfo.size == DEMO_INFO_SIZE || demoInfo.size == PRE_45_DEMO_INFO_SIZE) {
            "demo info is ${demoInfo.size} bytes"
        }
        require(sequence.size == 7) { "sequence info has ${sequence.size} fields" }
    }

    fun timestamp(): Float = readFloatLe(demoInfo, 0)

    fun viewOrg(): Vector3 = readVec3Le(demoInfo, 4)

    fun viewAngles(): Vector3 = readVec3Le(demoInfo, 16)

    fun frameTime(): Float = readFloatLe(demoInfo, 64)

    fun buttons(): Int {
        val bytes = demoInfo
        // Buttons are at byte 266 in the 436-byte block and byte 242 in the 532-byte block.
        val offset = if (bytes.size == DEMO_INFO_SIZE) 266 else 242
        return readUShortLe(bytes, offset)
    }

    fun intermission(): Int = readIntLe(demoInfo, 72)

    fun paused(): Int = readIntLe(demoInfo, 76)

    fun spectator(): Int = readIntLe(demoInfo, 80)

    fun onGround(): Int = readIntLe(demoInfo, 84)

    fun waterLevel(): Int = readIntLe(demoInfo, 88)

    fun simVel(): Vector3 = readVec3Le(demoInfo, 92)

    fun simOrg(): Vector3 = readVec3Le(demoInfo, 104)

    fun viewHeight(): Vector3 = readVec3Le(demoInfo, 116)

    fun clViewAngles(): Vector3 = readVec3Le(demoInfo, 132)

    fun health(): Int = readIntLe(demoInfo, 144)

    fun maxClients(): Int = readIntLe(demoInfo, 176)

    fun viewEntity(): Int = readIntLe(demoInfo, 180)

    fun playerNum(): Int = readIntLe(demoInfo, 184)

    fun moveVars(): ByteArray {
        val bytes = demoInfo
        // Move vars start at offset 288 in the 436-byte block and offset 264 in the 532-byte block,
        // and run for 132 bytes.
        val offset = if (bytes.size == DEMO_INFO_SIZE) 288 else 264

        return bytes.toByteArray().copyOfRange(offset, offset + 132)
    }
}

/**
 * Console command record for [FrameType.ConsoleCommand] (3). The command is a fixed-size NUL-padded
 * string.
 */
data class ConsoleCommand(val command: String) : FrameData {
    init {
        require(command.encodeToByteArray().size <= CONSOLE_COMMAND_SIZE) {
            "console command exceeds $CONSOLE_COMMAND_SIZE bytes"
        }
    }
}

/**
 * Client data record for [FrameType.ClientData] (4). Contains the recorder's view state and weapon
 * bits.
 */
data class ClientData(
    val origin: Vector3,
    val viewAngles: Vector3,
    val weaponBits: Int,
    val fov: Float,
) : FrameData

/**
 * Event record for [FrameType.Event] (6). Contains dispatch fields, delay in seconds and parsed
 * event arguments.
 */
data class Event(
    val flags: Int,
    val index: Int,
    val delay: Float,
    val args: EventArgs,
) : FrameData

/** Parsed arguments of an [Event] record. */
data class EventArgs(
    val flags: Int,
    val entityIndex: Int,
    val origin: Vector3,
    val angles: Vector3,
    val velocity: Vector3,
    val ducking: Int,
    val fparam1: Float,
    val fparam2: Float,
    val iparam1: Int,
    val iparam2: Int,
    val bparam1: Int,
    val bparam2: Int,
)

/**
 * Weapon animation record for [FrameType.WeaponAnim] (7). Contains the animation sequence and body
 * state.
 */
data class WeaponAnimation(val sequence: Int, val body: Int) : FrameData

/**
 * Sound record for [FrameType.Sound] (8). Contains channel, sample bytes, attenuation, volume,
 * flags and pitch.
 */
data class Sound(
    val channel: Int,
    val sample: ByteString,
    val attenuation: Float,
    val volume: Float,
    val flags: Int,
    val pitch: Int,
) : FrameData {
    constructor(
        channel: Int,
        sample: ByteArray,
        attenuation: Float,
        volume: Float,
        flags: Int,
        pitch: Int,
    ) : this(channel, ByteString(sample), attenuation, volume, flags, pitch)
}

/** Demo buffer record for [FrameType.DemoBuffer] (9). Contains a length-prefixed byte buffer. */
data class DemoBuffer(val buffer: ByteString) : FrameData {
    constructor(buffer: ByteArray) : this(ByteString(buffer))
}

private fun readUShortLe(bytes: ByteString, at: Int): Int =
    (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

internal fun readIntLe(bytes: ByteString, at: Int): Int =
    (bytes[at].toInt() and 0xFF) or
        ((bytes[at + 1].toInt() and 0xFF) shl 8) or
        ((bytes[at + 2].toInt() and 0xFF) shl 16) or
        (bytes[at + 3].toInt() shl 24)

internal fun readFloatLe(bytes: ByteString, at: Int): Float = Float.fromBits(readIntLe(bytes, at))

internal fun readVec3Le(bytes: ByteString, at: Int): Vector3 =
    Vector3(readFloatLe(bytes, at), readFloatLe(bytes, at + 4), readFloatLe(bytes, at + 8))
