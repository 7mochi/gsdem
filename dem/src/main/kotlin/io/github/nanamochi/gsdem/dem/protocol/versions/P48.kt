package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.message.SvcExec
import io.github.nanamochi.gsdem.dem.message.SvcSendCvarValue2
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.MessageIdMappingV48
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.readExecV48
import io.github.nanamochi.gsdem.dem.protocol.decode.readSendCvarValue2V48
import io.github.nanamochi.gsdem.dem.protocol.derive
import io.github.nanamochi.gsdem.dem.protocol.encode.writeExecV48

/**
 * Network protocol 48, used with demo protocol 5 by Steam-era Half-Life 1 and Adrenaline Gamer 6.6
 * recordings from engine build 4554 (April 2009) through 8684 (August 2020). The opcode list and
 * layouts match protocol 47 with two added messages, the second only on builds 8196 (April 2019)
 * and newer.
 */
val P48: Protocol =
    P47.derive(48) {
        idMapping = MessageIdMappingV48
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcSendCvarValue2) { reader, _ -> readSendCvarValue2V48(reader) }
    decode(MessageType.SvcExec) { reader, _ -> readExecV48(reader) }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<SvcSendCvarValue2>(MessageType.SvcSendCvarValue2) { message, writer, _ ->
        writer.writeUInt(message.request)
        writer.writeString(message.name)
    }
    encode<SvcExec>(MessageType.SvcExec) { message, writer, _ ->
        writer.writeExecV48(message)
    }
}
