package io.github.nanamochi.gsdem.dem.binary

/**
 * Bit order inside a byte for packed fields.
 * - Protocols 27 to 43 use [MsbFirst].
 * - Protocols 45 and later use [LsbFirst].
 */
enum class BitOrder {
    /** Fields start at the high bit of the byte. */
    MsbFirst,

    /** Fields start at the low bit of the byte. */
    LsbFirst,
}
