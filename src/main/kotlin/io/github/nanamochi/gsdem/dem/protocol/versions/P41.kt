package io.github.nanamochi.gsdem.dem.protocol.versions

import io.github.nanamochi.gsdem.dem.binary.BitOrder
import io.github.nanamochi.gsdem.dem.message.*
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.protocol.MessageIdMappingV41
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.ProtocolBuilder
import io.github.nanamochi.gsdem.dem.protocol.decode.*
import io.github.nanamochi.gsdem.dem.protocol.encode.*
import io.github.nanamochi.gsdem.dem.protocol.protocol

/**
 * Network protocol 41, used by WON build 1100 (June 6, 2000) with demo protocol 5. This is the
 * oldest supported protocol with embedded delta schemas, using 50 fixed opcodes and MSB-first bit
 * packing.
 */
val P41: Protocol =
    protocol(41) {
        demoProtocol = 5
        bitOrder = BitOrder.MsbFirst
        idMapping = MessageIdMappingV41
        firstUserMessage = 64
        dynamicUserMessages = true
        registerInbound()
        registerOutbound()
    }

private fun ProtocolBuilder.registerInbound() {
    decode(MessageType.SvcNop) { _, _ -> SvcNop }
    decode(MessageType.SvcDisconnect) { reader, _ -> SvcDisconnect(reader.readString()) }
    decode(MessageType.SvcEvent) { reader, context -> SvcEvent(readEvents(reader, context)) }
    decode(MessageType.SvcVersion) { reader, _ -> SvcVersion(reader.readUInt()) }
    decode(MessageType.SvcSetView) { reader, _ -> SvcSetView(reader.readUShort()) }
    decode(MessageType.SvcSound) { reader, _ -> readSound(reader) }
    decode(MessageType.SvcTime) { reader, _ -> SvcTime(reader.readUInt().toInt()) }
    decode(MessageType.SvcPrint) { reader, _ -> SvcPrint(reader.readString()) }
    decode(MessageType.SvcStuffText) { reader, _ -> SvcStuffText(reader.readString()) }
    decode(MessageType.SvcSetAngle) { reader, _ ->
        SvcSetAngle(listOf(reader.readUShort(), reader.readUShort(), reader.readUShort()))
    }
    decode(MessageType.SvcServerInfo) { reader, _ -> readServerInfoV41(reader) }
    decode(MessageType.SvcLightStyle) { reader, _ -> readLightStyle(reader) }
    decode(MessageType.SvcUpdateUserInfo) { reader, _ -> readUpdateUserInfoNoHash(reader) }
    decode(MessageType.SvcDeltaDescription) { reader, context ->
        val name = reader.readString()
        SvcDeltaDescription(parseDescription(reader, name, context.meta))
    }
    decode(MessageType.SvcClientData) { reader, context ->
        readClientData(reader, context, weaponSlotBits = 5)
    }
    decode(MessageType.SvcStopSound) { reader, _ -> SvcStopSound(reader.readUShort()) }
    decode(MessageType.SvcPings) { reader, _ -> readPingsV41(reader) }
    decode(MessageType.SvcParticle) { reader, _ -> SvcParticle(reader.readBytes(11)) }
    decode(MessageType.SvcSpawnStatic) { reader, _ ->
        SvcSpawnStatic(readSpawnStaticV41(reader))
    }
    decode(MessageType.SvcEventReliable) { reader, context ->
        readReliableEventV41(reader, context)
    }
    decode(MessageType.SvcSpawnBaseline) { reader, context ->
        readBaseline(reader, context)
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
    decode(MessageType.SvcRestore) { reader, _ ->
        readRestoreV41(reader)
    }
    decode(MessageType.SvcCutscene) { reader, _ -> SvcCutscene(reader.readString()) }
    decode(MessageType.SvcWeaponAnim) { reader, _ ->
        SvcWeaponAnim(reader.readUByte(), reader.readUByte())
    }
    decode(MessageType.SvcDecalName) { reader, _ -> readDecalName(reader) }
    decode(MessageType.SvcRoomType) { reader, _ -> SvcRoomType(reader.readUShort()) }
    decode(MessageType.SvcAddAngle) { reader, _ -> SvcAddAngle(reader.readUShort()) }
    decode(MessageType.SvcNewUserMsg) { reader, _ -> readNewUserMsg(reader) }
    decode(MessageType.SvcPacketEntities) { reader, context ->
        SvcPacketEntities(
            readEntities(
                reader,
                context,
                delta = false,
                alwaysBaselineBit = true,
                offsetBit = false,
            ),
        )
    }
    decode(MessageType.SvcDeltaPacketEntities) { reader, context ->
        SvcDeltaPacketEntities(
            readEntities(
                reader,
                context,
                delta = true,
                alwaysBaselineBit = true,
                offsetBit = false,
            ),
        )
    }
    decode(MessageType.SvcChoke) { _, _ -> SvcChoke }
    decode(MessageType.SvcResourceList) { reader, _ -> readResources(reader) }
    decode(MessageType.SvcNewMovevars) { reader, _ ->
        SvcNewMovevars(readMoveVarsV41(reader))
    }
    decode(MessageType.SvcResourceRequest) { reader, _ ->
        SvcResourceRequest(reader.readUInt(), reader.readUInt())
    }
    decode(MessageType.SvcCustomization) { reader, _ ->
        readCustomizationV41(reader)
    }
    decode(MessageType.SvcCrosshairAngle) { reader, _ ->
        SvcCrosshairAngle(reader.readUByte(), reader.readUByte())
    }
    decode(MessageType.SvcSoundFade) { reader, _ -> SvcSoundFade(reader.readBytes(4)) }
    decode(MessageType.SvcFileTxferFailed) { reader, _ ->
        SvcFileTxferFailed(reader.readString())
    }
}

private fun ProtocolBuilder.registerOutbound() {
    encode<SvcNop>(MessageType.SvcNop) { _, _, _ -> }
    encode<SvcDisconnect>(MessageType.SvcDisconnect) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcEvent>(MessageType.SvcEvent) { message, writer, context ->
        writer.writeEvents(message.entries, context)
    }
    encode<SvcVersion>(MessageType.SvcVersion) { message, writer, _ ->
        writer.writeUInt(message.version)
    }
    encode<SvcSetView>(MessageType.SvcSetView) { message, writer, _ ->
        writer.writeUShort(message.entity)
    }
    encode<SvcSound>(MessageType.SvcSound) { message, writer, _ ->
        writer.writeSound(message)
    }
    encode<SvcTime>(MessageType.SvcTime) { message, writer, _ ->
        writer.writeRaw32(message.bits)
    }
    encode<SvcPrint>(MessageType.SvcPrint) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcStuffText>(MessageType.SvcStuffText) { message, writer, _ ->
        writer.writeString(message.text)
    }
    encode<SvcSetAngle>(MessageType.SvcSetAngle) { message, writer, _ ->
        writer.writeSetAngleV41(message)
    }
    encode<SvcServerInfo>(MessageType.SvcServerInfo) { message, writer, _ ->
        writer.writeServerInfoV41(message)
    }
    encode<SvcLightStyle>(MessageType.SvcLightStyle) { message, writer, _ ->
        writer.writeUByte(message.index)
        writer.writeString(message.style)
    }
    encode<SvcUpdateUserInfo>(MessageType.SvcUpdateUserInfo) { message, writer, _ ->
        writer.writeUByte(message.slot)
        writer.writeUInt(message.userId)
        writer.writeString(message.info)
    }
    encode<SvcDeltaDescription>(MessageType.SvcDeltaDescription) { message, writer, _ ->
        writer.writeDescription(message.schema)
    }
    encode<SvcClientData>(MessageType.SvcClientData) { message, writer, context ->
        writer.writeClientData(message, context, weaponSlotBits = 5)
    }
    encode<SvcStopSound>(MessageType.SvcStopSound) { message, writer, _ ->
        writer.writeUShort(message.entity)
    }
    encode<SvcPings>(MessageType.SvcPings) { message, writer, _ ->
        writer.writePingsV41(message)
    }
    encode<SvcParticle>(MessageType.SvcParticle) { message, writer, _ ->
        writer.writeBytes(message.body)
    }
    encode<SvcSpawnStatic>(MessageType.SvcSpawnStatic) { message, writer, _ ->
        writer.writeBytes(message.body)
    }
    encode<SvcEventReliable>(MessageType.SvcEventReliable) { message, writer, context ->
        writer.writeReliableEvent(message, context)
    }
    encode<SvcSpawnBaseline>(MessageType.SvcSpawnBaseline) { message, writer, context ->
        writer.writeBaseline(message, context)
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
    encode<SvcRestore>(MessageType.SvcRestore) { message, writer, _ ->
        writer.writeRestoreV41(message)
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
    encode<SvcPacketEntities>(MessageType.SvcPacketEntities) { message, writer, context ->
        writer.writeEntities(
            message.packet,
            full = true,
            context,
            alwaysBaselineBit = true,
            offsetBit = false,
        )
    }
    encode<SvcDeltaPacketEntities>(MessageType.SvcDeltaPacketEntities) { message, writer, context ->
        writer.writeEntities(
            message.packet,
            full = false,
            context,
            alwaysBaselineBit = true,
            offsetBit = false,
        )
    }
    encode<SvcChoke>(MessageType.SvcChoke) { _, _, _ -> }
    encode<SvcResourceList>(MessageType.SvcResourceList) { message, writer, _ ->
        writer.writeResources(message.resources, message.consistency)
    }
    encode<SvcNewMovevars>(MessageType.SvcNewMovevars) { message, writer, _ ->
        writer.writeBytes(message.body)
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
    encode<SvcSoundFade>(MessageType.SvcSoundFade) { message, writer, _ ->
        writer.writeBytes(message.body)
    }
    encode<SvcFileTxferFailed>(MessageType.SvcFileTxferFailed) { message, writer, _ ->
        writer.writeString(message.name)
    }
}
