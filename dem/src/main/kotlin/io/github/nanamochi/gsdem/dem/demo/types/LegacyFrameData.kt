package io.github.nanamochi.gsdem.dem.demo.types

import com.badlogic.gdx.math.Vector3
import kotlinx.io.bytestring.ByteString

internal const val LEGACY_SEQUENCE_SIZE = 7
internal const val LEGACY_REF_PARAMS_SIZE = 64
internal const val LEGACY_BUFFER_SIZE = 128

/** Empty record for [LegacyFrameType.EmptyRecord] (4), written for each client frame. */
data object LegacyEmptyRecord : FrameData

/**
 * Demo protocol 4 network record for [LegacyFrameType.NetworkStart] (0) and
 * [LegacyFrameType.Network] (1). Contains interleaved view angles and view origin.
 */
data class LegacyNetwork(
    val viewAngles: Vector3,
    val viewOrigin: Vector3,
    val message: ByteString,
) : FrameData {
    constructor(
        viewAngles: Vector3,
        viewOrigin: Vector3,
        message: ByteArray,
    ) : this(viewAngles, viewOrigin, ByteString(message))
}

/** Demo protocol 4 network sequence record for [LegacyFrameType.NetworkSequence] (3). */
data class LegacySequence(val sequence: List<Int>) : FrameData {
    init {
        require(sequence.size == LEGACY_SEQUENCE_SIZE) {
            "legacy sequence has ${sequence.size} fields"
        }
    }
}

/**
 * Demo protocol 4 64-byte ref-params snapshot for [LegacyFrameType.RefParams] (6). Fields without
 * evidence stay unexposed and the raw bytes are preserved.
 */
data class LegacyRefParams(val snapshot: ByteString) : FrameData {
    constructor(snapshot: ByteArray) : this(ByteString(snapshot))

    init {
        require(snapshot.size == LEGACY_REF_PARAMS_SIZE) {
            "ref params is ${snapshot.size} bytes"
        }
    }

    /** Player origin from floats 0..8. */
    fun playerOrigin(): Vector3 = readVec3Le(snapshot, 0)

    /**
     * Eye height above [playerOrigin] from float 12. The WON client uses 28 when standing and 12
     * when crouched.
     */
    fun viewHeight(): Float = readFloatLe(snapshot, 12)

    /** Aim angles from floats 20..28, before view punch is applied. */
    fun viewAngles(): Vector3 = readVec3Le(snapshot, 20)

    /** View punch angles from floats 32..40. */
    fun punchAngle(): Vector3 = readVec3Le(snapshot, 32)

    /** Field of view from float 52, or null when unset. */
    fun fov(): Float? = readFloatLe(snapshot, 52).takeIf { it.isFinite() && it > 0f }
}

/** Demo protocol 4 128-byte buffer record for [LegacyFrameType.Buffer] (7). */
data class LegacyBuffer(val buffer: ByteString) : FrameData {
    constructor(buffer: ByteArray) : this(ByteString(buffer))

    init {
        require(buffer.size == LEGACY_BUFFER_SIZE) {
            "legacy buffer is ${buffer.size} bytes"
        }
    }
}
