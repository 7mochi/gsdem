package io.github.nanamochi.gsdem.dem.demo.types

/** A demo frame stores a type byte, float time bits, a frame number and a type-specific body. */
data class Frame(
    /**
     * Original type byte. [FrameType.NetworkStart] and [FrameType.Network] are both network
     * records.
     */
    val type: Int,
    val timeBits: Int,
    val frame: Int,
    val frameData: FrameData,
) {
    val time: Float
        get() = Float.fromBits(timeBits)
}
