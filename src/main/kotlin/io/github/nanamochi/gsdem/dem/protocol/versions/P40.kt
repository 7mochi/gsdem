package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.derive

/**
 * Network protocol 40, used by WON build 1016 and Half-Life 1 WON-era engine build 1629
 * (April 2001) with demo protocol 4. Message layouts match protocol 39.
 */
val P40: Protocol = P39.derive(40) {}
