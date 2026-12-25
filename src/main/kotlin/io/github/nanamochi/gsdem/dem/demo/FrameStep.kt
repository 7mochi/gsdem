package io.github.nanamochi.gsdem.dem.demo

/** Result of [DemoReader.nextFrame]. */
data class FrameStep(
    /** The frame that was read. */
    val frame: LocatedFrame,
    /** Cursor for the next read. */
    val cursor: FrameCursor,
)
