package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.message.*
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.MessageIdMappingV38
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.*
import io.github.nanamochi.gsdem.dem.protocol.derive
import io.github.nanamochi.gsdem.dem.protocol.encode.writeServerInfoV38

/**
 * Network protocol 38, used by Half-Life 1 WON-era engine builds 893 and 929 (April-May 1999) and
 * WON build 1009 with demo protocol 4. The opcode table gains one entry, user messages move to 54,
 * and several message families switch to MSB-first bit streams.
 */
val P38: Protocol =
    P35.derive(38) {
        idMapping = MessageIdMappingV38
        firstUserMessage = 54
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcSkippedUpdate) { reader, _ ->
        LegacySvcSkippedUpdate(reader.readUByte())
    }
    decode(MessageType.SvcSound) { reader, _ -> readSoundV38(reader) }
    decode(MessageType.SvcServerInfo) { reader, _ -> readServerInfoV38(reader) }
    decode(MessageType.SvcSpawnStatic) { protocol, reader, _ ->
        readSpawnStaticV38(reader, protocol.version)
    }
    decode(MessageType.SvcSpawnBaseline) { protocol, reader, _ ->
        readSpawnBaselineV38(reader, protocol.version)
    }
    decode(MessageType.SvcPacketEntities) { protocol, reader, context ->
        readPacketEntitiesV38(reader, context, protocol.version, delta = false)
    }
    decode(MessageType.SvcDeltaPacketEntities) { protocol, reader, context ->
        readPacketEntitiesV38(reader, context, protocol.version, delta = true)
    }
    decode(MessageType.SvcPlayerInfo) { reader, _ -> readPlayerInfoV38(reader) }
    decode(MessageType.SvcNewMovevars) { reader, _ ->
        SvcNewMovevars(readMoveVarsV38(reader))
    }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<LegacySvcServerInfo>(MessageType.SvcServerInfo) { message, writer, _ ->
        writer.writeServerInfoV38(message)
    }
    encode<LegacySvcSkippedUpdate>(MessageType.SvcSkippedUpdate) { message, writer, _ ->
        writer.writeUByte(message.value)
    }
}
