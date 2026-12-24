package io.github.nanamochi.gsdem.dem.demo

import io.github.nanamochi.gsdem.dem.demo.types.*

/** Frame read from a directory entry. */
data class LocatedFrame(
    /** Index of this frame in the entry. */
    val ordinal: Long,
    /** Byte offset in the file where this frame starts. */
    val offset: Int,
    val frame: Frame,
)
