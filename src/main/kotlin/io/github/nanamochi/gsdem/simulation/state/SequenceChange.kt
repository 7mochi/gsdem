package io.github.nanamochi.gsdem.simulation.state

/** Old sequence state blended out after a sequence change. */
data class SequenceChange(
    val sequence: Int,
    val frame: Float,
    val framerate: Float,
    val animtime: Float,
    val blending: List<Float>,
    val heldAt: Double,
    val at: Float,
)
