package io.github.nanamochi.gsdem.dem.demo

/**
 * Position in a directory entry's frames. [DemoReader.nextFrame] returns a new cursor after each
 * frame, passing it back resumes from that byte.
 */
data class FrameCursor(
    /** Directory entry being read. */
    val entry: Int,
    /** Byte offset in the file where the next frame starts. */
    val position: Int,
    /** Frames read from this entry so far. */
    val ordinal: Long,
    /** `NextSection` records seen so far. */
    val terminalRecords: Long,
    /** Frames read after the first `NextSection`. */
    val recordsAfterTerminal: Long,
)
