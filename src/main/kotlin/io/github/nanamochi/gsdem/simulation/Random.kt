package io.github.nanamochi.gsdem.simulation

import io.github.nanamochi.gsdem.simulation.state.EventSource

private const val GOLDEN_GAMMA = -7046029254386353131L
private const val MIX_1 = -4658895280553007687L
private const val MIX_2 = -7723592293110705685L

/** Random draws from one seed. */
internal class Random(var state: Long) {
    fun next(): Long {
        state += GOLDEN_GAMMA
        return mix(state, 0L)
    }

    fun long(
        low: Int,
        high: Int,
    ): Int {
        val span = (high.toLong() - low.toLong() + 1L).coerceAtLeast(1L).toULong()
        return (low.toLong() + (next().toULong() % span).toLong()).toInt()
    }

    fun float(
        low: Float,
        high: Float,
    ): Float {
        val unit = (next() ushr 40).toFloat() / 16_777_216f
        return low + (high - low) * unit
    }

    fun skip(count: Int = 1) {
        repeat(count) { next() }
    }
}

/** SplitMix64 mix of two seeds. */
internal fun mix(
    a: Long,
    b: Long,
): Long {
    var z = a xor (b + GOLDEN_GAMMA + (a shl 6))
    z = (z xor (z ushr 30)) * MIX_1
    z = (z xor (z ushr 27)) * MIX_2

    return z xor (z ushr 31)
}

/** Stable seed of one recorded event. */
internal fun eventSeed(
    ordinal: Long,
    index: Int,
    source: EventSource,
    messageOrdinal: Int?,
): Long =
    mix(
        mix(
            mix(ordinal, index.toLong() and 0xFFFFL),
            source.id.toLong(),
        ),
        messageOrdinal?.toLong()?.and(0xFFFF_FFFFL) ?: 0xFFFF_FFFFL,
    )
