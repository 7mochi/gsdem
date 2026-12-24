package io.github.nanamochi.gsdem.dem.message.types

import com.badlogic.gdx.math.Vector3

internal const val FL_CLIENT: Int = 1 shl 3
internal const val FL_WATERJUMP: Int = 1 shl 11
internal const val FL_FROZEN: Int = 1 shl 12
internal const val FL_DUCKING: Int = 1 shl 14
internal const val FL_ONTRAIN: Int = 1 shl 24
internal const val FL_SPECTATOR: Int = 1 shl 26

/** Decoded legacy baseline or static entity struct. */
data class LegacyBaselineState(
    val custom: Boolean,
    val fields: Delta,
)

/**
 * Converted legacy `svc_clientdata` state (demo protocol 4 protocols 27, 35, 38, 39 and 40).
 *
 * The common mask layout is evidenced by the WON client handlers (build 0676
 * `0x100743cf`..`0x1007455c` and protocol 38 `0x10073e80`..`0x100740e4`). The layout has a view
 * offset byte at bit 0, punch angles at bits 2..4, velocity bytes at bits 5..7, weapons at bit 8,
 * viewmodel at bit 9 (bit 14 in protocol 27) and health as the trailing unsigned short.
 */
data class LegacyClientData(
    val mask: Int,
    /** `view_ofs[2]`, defaulting to the engine's 22.0 when mask bit 0 is clear. */
    val viewOfsZ: Float,
    /** `punchangle[0..2]` in degrees from signed 16-bit 360/65536 turns (zero when absent). */
    val punchAngle: Vector3,
    /** `velocity[0..2]` from signed bytes scaled by 16 (zero when absent). */
    val velocity: Vector3,
    /** `weapons` bitmask, or null when absent (the engine retains the previous bitmask). */
    val weapons: Long?,
    /** `viewmodel` model index (zero when absent). */
    val viewmodel: Int,
    /** `health` from the always-present trailing unsigned short. */
    val health: Int,
)

/**
 * Fields decoded from legacy `svc_playerinfo` state beyond the slot, mask and origin.
 *
 * The layout and default values follow the protocol 38 client handler at `0x1003c5b0` (used
 * unchanged by protocols 39 and 40 apart from the origin and velocity widths described on
 * [LegacyPlayerState]). `viewAngles` is the state's command pitch/yaw/roll, wrapped to -180..180.
 * [physFlags] is the reconstructed `FL_*` bitmask (`FL_CLIENT` plus the five transmitted flags).
 * [modelIndex], [sequence] and [animTimeRaw] are null when the mask branch is absent and the
 * previous entity state is kept. [animTimeRaw] is the 100 Hz time-window byte, resolved against the
 * decoder's current `svc_time` when applied to the entity.
 */
data class LegacyPlayerDetails(
    val physFlags: Int,
    val frame: Int,
    val viewAngles: Vector3,
    val modelIndex: Int?,
    val skin: Int,
    val effects: Int,
    val weaponModel: Int,
    val moveType: Int,
    val sequence: Int?,
    val animTimeRaw: Int?,
    val renderMode: Int,
    val renderAmount: Int,
    val renderColorR: Int,
    val renderColorG: Int,
    val renderColorB: Int,
    val renderFx: Int,
    val frameRate: Float,
    val body: Int,
    val controllers: List<Int>,
    val blending: List<Int>,
    val baseVelocity: Vector3,
    val friction: Float,
    val gaitSequence: Int,
) {}

/**
 * Structured legacy `svc_playerinfo` state.
 *
 * [playerNum] is the 0-based player slot (P38+ first 6 bits, P27/P35 first byte low 7 bits). The
 * engine indexes the player-state array by it and copies the state into entity `playerNum + 1`.
 * [origin] is the three signed-magnitude (P38 16-bit, P39/40 18-bit) or signed 16-bit (P27/P35)
 * coordinates scaled by 1/8 or 1/32, matching the handler's `origin * (1/8)` or `*(1/32)` stores.
 * [details] is present for the bit-packed P38/P39/P40 layout and null for the byte-oriented P27/P35
 * layout, whose branches beyond origin are not mapped yet.
 */
data class LegacyPlayerState(
    val playerNum: Int,
    val mask: Int,
    val origin: Vector3,
    val details: LegacyPlayerDetails? = null,
)

/**
 * Structured body of legacy `svc_sound` (network protocols 27, 35, 38, 39 and 40).
 *
 * [volume], [attenuation], [soundIndex] and [pitch] are raw values. Playback applies the engine's
 * 255/64 scales and default pitch/sound handling, matching `Sound`. [origin] is a triple of signed
 * coordinates already scaled by 1/8 world units. Optional fields are `null` when the flags are
 * clear.
 */
data class LegacySound(
    val flags: Int,
    val volume: Int?,
    val attenuation: Int?,
    val channel: Int,
    val entity: Int,
    val soundIndex: Int,
    val origin: List<Float>,
    val pitch: Int?,
)

/** Bit-coordinate as sent (`MSG_ReadBitCoord`). */
data class OriginCoord(val negative: Boolean, val int: Int?, val frac: Int?) {
    /** DeltaValue in world units: `int + frac/8`, negated when [negative]. */
    fun value(): Float {
        val magnitude = (int ?: 0).toFloat() + (frac ?: 0).toFloat() / 8f
        return if (negative) -magnitude else magnitude
    }
}
