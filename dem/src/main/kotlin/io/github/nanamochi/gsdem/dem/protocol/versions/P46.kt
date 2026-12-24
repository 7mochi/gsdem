package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.derive

/**
 * Network protocol 46, used with demo protocol 5 by WON build 1110, engine build 2056 (June 2002)
 * and engine build 2273 (January 2003). The opcode table and layouts match protocol 45.
 */
val P46: Protocol = P45.derive(46) {}
