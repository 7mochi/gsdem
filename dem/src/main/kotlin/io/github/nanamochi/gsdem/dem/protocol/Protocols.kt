package io.github.nanamochi.gsdem.dem.protocol

import io.github.nanamochi.gsdem.dem.UnsupportedProtocolException
import io.github.nanamochi.gsdem.dem.protocol.versions.P27
import io.github.nanamochi.gsdem.dem.protocol.versions.P35
import io.github.nanamochi.gsdem.dem.protocol.versions.P38
import io.github.nanamochi.gsdem.dem.protocol.versions.P39
import io.github.nanamochi.gsdem.dem.protocol.versions.P40
import io.github.nanamochi.gsdem.dem.protocol.versions.P41
import io.github.nanamochi.gsdem.dem.protocol.versions.P42
import io.github.nanamochi.gsdem.dem.protocol.versions.P43
import io.github.nanamochi.gsdem.dem.protocol.versions.P45
import io.github.nanamochi.gsdem.dem.protocol.versions.P46
import io.github.nanamochi.gsdem.dem.protocol.versions.P47
import io.github.nanamochi.gsdem.dem.protocol.versions.P48

/** Maps a `(demo protocol, network protocol)` pair to the matching protocol profile. */
object Protocols {
    /**
     * Returns the protocol profile for the exact `(demo protocol, network protocol)` pair and
     * throws [UnsupportedProtocolException] for any other pair.
     */
    fun select(demoProtocol: Int, networkProtocol: Int): Protocol =
        find(demoProtocol, networkProtocol)
            ?: throw UnsupportedProtocolException(demoProtocol, networkProtocol)

    private val registry: Map<Pair<Int, Int>, Protocol> =
        listOf(P27, P35, P38, P39, P40, P41, P42, P43, P45, P46, P47, P48).associateBy {
            it.demoProtocol to it.version
        }

    /** Returns the protocol profile for the exact pair, or null when it is not implemented. */
    private fun find(demoProtocol: Int, networkProtocol: Int): Protocol? =
        registry[demoProtocol to networkProtocol]
}
