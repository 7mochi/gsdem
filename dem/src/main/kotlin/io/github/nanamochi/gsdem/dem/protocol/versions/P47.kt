package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.message.*
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.MessageIdMappingV47
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.readClientData
import io.github.nanamochi.gsdem.dem.protocol.decode.readVoiceInitV47
import io.github.nanamochi.gsdem.dem.protocol.derive
import io.github.nanamochi.gsdem.dem.protocol.encode.writeClientData

/**
 * Network protocol 47, used with demo protocol 5 by engine builds 2526 (September 2003), 2603
 * (December 2003) and 3219 (August 2005). The clientdata weapon slot widens to 6 bits and voiceinit
 * adds a quality byte. Build 3219 adds two messages at the end of the opcode table.
 */
val P47: Protocol =
    P46.derive(47) {
        idMapping = MessageIdMappingV47
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcClientData) { reader, context ->
        readClientData(reader, context, weaponSlotBits = 6)
    }
    decode(MessageType.SvcVoiceInit) { reader, _ -> readVoiceInitV47(reader) }
    decode(MessageType.SvcResourceLocation) { reader, _ ->
        SvcResourceLocation(reader.readString())
    }
    decode(MessageType.SvcSendCvarValue) { reader, _ -> SvcSendCvarValue(reader.readString()) }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<SvcClientData>(MessageType.SvcClientData) { message, writer, context ->
        writer.writeClientData(message, context, weaponSlotBits = 6)
    }
    encode<SvcVoiceInit>(MessageType.SvcVoiceInit) { message, writer, _ ->
        writer.writeString(message.codec)
        writer.writeUByte(message.quality)
    }
    encode<SvcResourceLocation>(MessageType.SvcResourceLocation) { message, writer, _ ->
        writer.writeString(message.location)
    }
    encode<SvcSendCvarValue>(MessageType.SvcSendCvarValue) { message, writer, _ ->
        writer.writeString(message.name)
    }
}
