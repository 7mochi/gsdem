package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.derive

/**
 * Network protocol 43, used with demo protocol 5 by WON builds 1104, 1106 and 1107 (October 2000,
 * March 2001 and July 2001) and by engine builds 1460, 1600 and 1681 (October 2000, March 2001 and
 * June 2001). Message layouts match protocol 42.
 */
val P43: Protocol = P42.derive(43) {}
