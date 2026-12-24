package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.binary.BitOrder
import io.github.nanamochi.gsdem.dem.message.*
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.MessageIdMappingV27
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.*
import io.github.nanamochi.gsdem.dem.protocol.encode.writeServerInfoV27
import io.github.nanamochi.gsdem.dem.protocol.protocol

/**
 * Network protocol 27, used by Half-Life 1 WON-era engine build 0676 (August 1998) with demo
 * protocol 4. This is the oldest supported profile, with byte-oriented little-endian messages and a
 * fixed opcode table ending at 50.
 */
val P27: Protocol =
    protocol(27) {
        demoProtocol = 4
        bitOrder = BitOrder.MsbFirst
        idMapping = MessageIdMappingV27
        firstUserMessage = 51
        dynamicUserMessages = true
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcNop) { _, _ -> SvcNop }
    decode(MessageType.SvcDisconnect) { reader, _ -> SvcDisconnect(reader.readString()) }
    decode(MessageType.SvcUpdateStat) { reader, _ ->
        SvcUpdateStat(reader.readUByte(), reader.readUInt())
    }
    decode(MessageType.SvcVersion) { reader, _ -> SvcVersion(reader.readUInt()) }
    decode(MessageType.SvcSetView) { reader, _ -> SvcSetView(reader.readUShort()) }
    decode(MessageType.SvcSound) { reader, _ -> readSoundV27(reader) }
    decode(MessageType.SvcTime) { reader, _ -> SvcTime(reader.readUInt().toInt()) }
    decode(MessageType.SvcPrint) { reader, _ -> SvcPrint(reader.readString()) }
    decode(MessageType.SvcStuffText) { reader, _ -> SvcStuffText(reader.readString()) }
    decode(MessageType.SvcSetAngle) { reader, _ ->
        SvcSetAngle(listOf(reader.readUShort(), reader.readUShort(), reader.readUShort()))
    }
    decode(MessageType.SvcServerInfo) { reader, _ -> readServerInfoV27(reader) }
    decode(MessageType.SvcLightStyle) { reader, _ -> readLightStyle(reader) }
    decode(MessageType.SvcUpdateName) { reader, _ -> readUpdateNameV27(reader) }
    decode(MessageType.SvcUpdateFrags) { reader, _ ->
        LegacySvcUpdateFrags(reader.readUByte(), reader.readUShort())
    }
    decode(MessageType.SvcClientData) { reader, _ -> readClientDataV27(reader) }
    decode(MessageType.SvcStopSound) { reader, _ -> SvcStopSound(reader.readUShort()) }
    decode(MessageType.SvcParticle) { reader, _ -> SvcParticle(reader.readBytes(11)) }
    decode(MessageType.SvcDamage) { _, _ -> SvcDamage }
    decode(MessageType.SvcSpawnStatic) { protocol, reader, _ ->
        readSpawnStaticV27(reader, protocol.version)
    }
    decode(MessageType.SvcSpawnBaseline) { protocol, reader, _ ->
        readSpawnBaselineV27(reader, protocol.version)
    }
    decode(MessageType.SvcTempEntity) { reader, _ -> readTempEntity(reader) }
    decode(MessageType.SvcSetPause) { reader, _ -> SvcSetPause(reader.readUByte()) }
    decode(MessageType.SvcSignOnNum) { reader, _ -> SvcSignOnNum(reader.readUByte()) }
    decode(MessageType.SvcCenterPrint) { reader, _ -> SvcCenterPrint(reader.readString()) }
    decode(MessageType.SvcKilledMonster) { _, _ -> SvcKilledMonster }
    decode(MessageType.SvcFoundSecret) { _, _ -> SvcFoundSecret }
    decode(MessageType.SvcSpawnStaticSound) { reader, _ ->
        readSpawnStaticSound(reader)
    }
    decode(MessageType.SvcIntermission) { _, _ -> SvcIntermission }
    decode(MessageType.SvcFinale) { reader, _ -> SvcFinale(reader.readString()) }
    decode(MessageType.SvcCdTrack) { reader, _ ->
        SvcCdTrack(reader.readUByte(), reader.readUByte())
    }
    decode(MessageType.SvcRestore) { reader, _ -> readRestoreV27(reader) }
    decode(MessageType.SvcCutscene) { reader, _ -> SvcCutscene(reader.readString()) }
    decode(MessageType.SvcWeaponAnim) { reader, _ ->
        SvcWeaponAnim(reader.readUByte(), reader.readUByte())
    }
    decode(MessageType.SvcDecalName) { reader, _ -> readDecalName(reader) }
    decode(MessageType.SvcRoomType) { reader, _ -> SvcRoomType(reader.readUShort()) }
    decode(MessageType.SvcAddAngle) { reader, _ -> SvcAddAngle(reader.readUShort()) }
    decode(MessageType.SvcNewUserMsg) { reader, _ -> readNewUserMsg(reader) }
    decode(MessageType.SvcDownload) { reader, _ -> readDownloadV27(reader) }
    decode(MessageType.SvcPacketEntities) { protocol, reader, context ->
        readBytePacketEntitiesV27(reader, delta = false, context, protocol.version)
    }
    decode(MessageType.SvcDeltaPacketEntities) { protocol, reader, context ->
        readBytePacketEntitiesV27(reader, delta = true, context, protocol.version)
    }
    decode(MessageType.SvcPlayerInfo) { reader, _ -> readPlayerInfoV27(reader) }
    decode(MessageType.SvcChoke) { reader, _ -> LegacySvcChoke(reader.readUByte()) }
    decode(MessageType.SvcResourceList) { reader, _ -> readResourceListV27(reader) }
    decode(MessageType.SvcNewMovevars) { reader, _ -> readMoveVarsV27(reader) }
    decode(MessageType.SvcNextUpload) { reader, _ -> readNextUploadV27(reader) }
    decode(MessageType.SvcResourceRequest) { reader, _ ->
        SvcResourceRequest(reader.readUInt(), reader.readUInt())
    }
    decode(MessageType.SvcCustomization) { reader, _ -> readCustomizationV27(reader) }
    decode(MessageType.SvcCrosshairAngle) { reader, _ ->
        SvcCrosshairAngle(reader.readUByte(), reader.readUByte())
    }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<SvcNop>(MessageType.SvcNop) { _, _, _ -> }
    encode<SvcDisconnect>(MessageType.SvcDisconnect) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcUpdateStat>(MessageType.SvcUpdateStat) { message, writer, _ ->
        writer.writeUByte(message.index)
        writer.writeUInt(message.value)
    }
    encode<SvcVersion>(MessageType.SvcVersion) { message, writer, _ ->
        writer.writeUInt(message.version)
    }
    encode<SvcSetView>(MessageType.SvcSetView) { message, writer, _ ->
        writer.writeUShort(message.entity)
    }
    encode<LegacySvcSound>(MessageType.SvcSound) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<SvcTime>(MessageType.SvcTime) { message, writer, _ ->
        writer.writeUInt(message.bits.toLong() and 0xFFFF_FFFFL)
    }
    encode<SvcPrint>(MessageType.SvcPrint) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcStuffText>(MessageType.SvcStuffText) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcSetAngle>(MessageType.SvcSetAngle) { message, writer, _ ->
        message.angles.forEach { writer.writeUShort(it) }
    }
    encode<LegacySvcServerInfo>(MessageType.SvcServerInfo) { message, writer, _ ->
        writer.writeServerInfoV27(message)
    }
    encode<SvcLightStyle>(MessageType.SvcLightStyle) { message, writer, _ ->
        writer.writeUByte(message.index)
        writer.writeString(message.style)
    }
    encode<LegacySvcUpdateName>(MessageType.SvcUpdateName) { message, writer, _ ->
        writer.writeUByte((message.slot and 0x7F) or (if (message.flag) 0x80 else 0))
        writer.writeString(message.name)
    }
    encode<LegacySvcUpdateFrags>(MessageType.SvcUpdateFrags) { message, writer, _ ->
        writer.writeUByte(message.slot)
        writer.writeUShort(message.frags)
    }
    encode<LegacySvcClientData>(MessageType.SvcClientData) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<SvcStopSound>(MessageType.SvcStopSound) { message, writer, _ ->
        writer.writeUShort(message.entity)
    }
    encode<SvcParticle>(MessageType.SvcParticle) { message, writer, _ ->
        writer.writeBytes(message.body)
    }
    encode<SvcDamage>(MessageType.SvcDamage) { _, _, _ -> }
    encode<LegacySvcSpawnStatic>(MessageType.SvcSpawnStatic) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<LegacySvcSpawnBaseline>(MessageType.SvcSpawnBaseline) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<SvcTempEntity>(MessageType.SvcTempEntity) { message, writer, _ ->
        writer.writeUByte(message.kind)
        writer.writeBytes(message.body)
    }
    encode<SvcSetPause>(MessageType.SvcSetPause) { message, writer, _ ->
        writer.writeUByte(message.state)
    }
    encode<SvcSignOnNum>(MessageType.SvcSignOnNum) { message, writer, _ ->
        writer.writeUByte(message.num)
    }
    encode<SvcCenterPrint>(MessageType.SvcCenterPrint) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcKilledMonster>(MessageType.SvcKilledMonster) { _, _, _ -> }
    encode<SvcFoundSecret>(MessageType.SvcFoundSecret) { _, _, _ -> }
    encode<SvcSpawnStaticSound>(MessageType.SvcSpawnStaticSound) { message, writer, _ ->
        writer.writeBytes(message.body)
    }
    encode<SvcIntermission>(MessageType.SvcIntermission) { _, _, _ -> }
    encode<SvcFinale>(MessageType.SvcFinale) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcCdTrack>(MessageType.SvcCdTrack) { message, writer, _ ->
        writer.writeUByte(message.track)
        writer.writeUByte(message.loop)
    }
    encode<LegacySvcRestore>(MessageType.SvcRestore) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<SvcCutscene>(MessageType.SvcCutscene) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcWeaponAnim>(MessageType.SvcWeaponAnim) { message, writer, _ ->
        writer.writeUByte(message.sequence)
        writer.writeUByte(message.body)
    }
    encode<SvcDecalName>(MessageType.SvcDecalName) { message, writer, _ ->
        writer.writeUByte(message.index)
        writer.writeString(message.name)
    }
    encode<SvcRoomType>(MessageType.SvcRoomType) { message, writer, _ ->
        writer.writeUShort(message.roomType)
    }
    encode<SvcAddAngle>(MessageType.SvcAddAngle) { message, writer, _ ->
        writer.writeUShort(message.angle)
    }
    encode<SvcNewUserMsg>(MessageType.SvcNewUserMsg) { message, writer, _ ->
        writer.writeUByte(message.id)
        writer.writeUByte(message.def.size ?: 255)
        writer.writeBytes(message.def.name)
    }
    encode<LegacySvcDownload>(MessageType.SvcDownload) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<LegacySvcPacketEntities>(MessageType.SvcPacketEntities) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<LegacySvcDeltaPacketEntities>(MessageType.SvcDeltaPacketEntities) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<LegacySvcPlayerInfo>(MessageType.SvcPlayerInfo) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<LegacySvcChoke>(MessageType.SvcChoke) { message, writer, _ ->
        writer.writeUByte(message.count)
    }
    encode<LegacySvcResourceList>(MessageType.SvcResourceList) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<SvcNewMovevars>(MessageType.SvcNewMovevars) { message, writer, _ ->
        writer.writeBytes(message.body)
    }
    encode<LegacySvcNextUpload>(MessageType.SvcNextUpload) { message, writer, _ ->
        writer.writeBytes(message.raw)
    }
    encode<SvcResourceRequest>(MessageType.SvcResourceRequest) { message, writer, _ ->
        writer.writeUInt(message.requestId)
        writer.writeUInt(message.resourceIndex)
    }
    encode<SvcCustomization>(MessageType.SvcCustomization) { message, writer, _ ->
        writer.writeBytes(message.body)
    }
    encode<SvcCrosshairAngle>(MessageType.SvcCrosshairAngle) { message, writer, _ ->
        writer.writeUByte(message.pitch)
        writer.writeUByte(message.yaw)
    }
}
