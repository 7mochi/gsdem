package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.readPlayerInfoV39
import io.github.nanamochi.gsdem.dem.protocol.derive

/**
 * Network protocol 39, used by Half-Life 1 WON-era engine build 1083 (October 1999) with demo
 * protocol 4. Protocol 39 uses the protocol 38 layouts and changes only playerinfo, with 18-bit
 * 1/32 origin coordinates and wider signed fields.
 */
val P39: Protocol =
    P38.derive(39) {
        registerInbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcPlayerInfo) { reader, _ -> readPlayerInfoV39(reader) }
}
