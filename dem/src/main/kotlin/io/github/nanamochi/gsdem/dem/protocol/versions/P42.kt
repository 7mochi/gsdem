package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.message.SvcServerInfo
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.readServerInfoV42
import io.github.nanamochi.gsdem.dem.protocol.derive
import io.github.nanamochi.gsdem.dem.protocol.encode.writeServerInfoV42

/**
 * Network protocol 42, used by WON build 1101 (June 26, 2000) with demo protocol 5. Message layouts
 * match protocol 41 except for serverinfo, which contains a 16-byte client DLL MD5 instead of a
 * CRC.
 */
val P42: Protocol =
    P41.derive(42) {
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcServerInfo) { reader, _ ->
        readServerInfoV42(reader)
    }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<SvcServerInfo>(MessageType.SvcServerInfo) { message, writer, _ ->
        writer.writeServerInfoV42(message)
    }
}
