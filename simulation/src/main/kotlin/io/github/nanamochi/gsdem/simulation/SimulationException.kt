package io.github.nanamochi.gsdem.simulation

/** Error while opening or advancing a demo. */
class SimulationException(message: String, cause: Throwable? = null) : Exception(message, cause)
