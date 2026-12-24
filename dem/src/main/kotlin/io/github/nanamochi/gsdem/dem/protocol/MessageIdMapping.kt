package io.github.nanamochi.gsdem.dem.protocol

import io.github.nanamochi.gsdem.dem.message.types.MessageType

/** Maps protocol-specific raw opcodes to the shared [MessageType] values. */
interface MessageIdMapping {
    /** Message type sent at [rawId], or null when this protocol leaves the opcode unused. */
    fun messageType(rawId: Int): MessageType?

    /** Raw opcode for [type], or null when this protocol does not define the message. */
    fun rawId(type: MessageType): Int?
}

private class TableMessageIdMapping(private val types: List<MessageType>) : MessageIdMapping {
    private val ids: Map<MessageType, Int> =
        types.withIndex().associate { [index, type] -> type to index }

    init {
        require(ids.size == types.size) { "mapping repeats a message type" }
    }

    override fun messageType(rawId: Int): MessageType? = types.getOrNull(rawId)

    override fun rawId(type: MessageType): Int? = ids[type]
}

/** Opcodes 0–53 used by V38, V39 and V40. */
private val legacyTypesV38 =
    listOf(
        MessageType.SvcBad,
        MessageType.SvcNop,
        MessageType.SvcDisconnect,
        MessageType.SvcUpdateStat,
        MessageType.SvcVersion,
        MessageType.SvcSetView,
        MessageType.SvcSound,
        MessageType.SvcTime,
        MessageType.SvcPrint,
        MessageType.SvcStuffText,
        MessageType.SvcSetAngle,
        MessageType.SvcServerInfo,
        MessageType.SvcLightStyle,
        MessageType.SvcUpdateUserInfo,
        MessageType.SvcUpdateFrags,
        MessageType.SvcClientData,
        MessageType.SvcStopSound,
        MessageType.SvcUpdateColors,
        MessageType.SvcParticle,
        MessageType.SvcDamage,
        MessageType.SvcSpawnStatic,
        MessageType.SvcSpawnBinary,
        MessageType.SvcSpawnBaseline,
        MessageType.SvcTempEntity,
        MessageType.SvcSetPause,
        MessageType.SvcSignOnNum,
        MessageType.SvcCenterPrint,
        MessageType.SvcKilledMonster,
        MessageType.SvcFoundSecret,
        MessageType.SvcSpawnStaticSound,
        MessageType.SvcIntermission,
        MessageType.SvcFinale,
        MessageType.SvcCdTrack,
        MessageType.SvcRestore,
        MessageType.SvcCutscene,
        MessageType.SvcWeaponAnim,
        MessageType.SvcDecalName,
        MessageType.SvcRoomType,
        MessageType.SvcAddAngle,
        MessageType.SvcNewUserMsg,
        MessageType.SvcDownload,
        MessageType.SvcPacketEntities,
        MessageType.SvcDeltaPacketEntities,
        MessageType.SvcPlayerInfo,
        MessageType.SvcChoke,
        MessageType.SvcResourceList,
        MessageType.SvcNewMovevars,
        MessageType.SvcNextUpload,
        MessageType.SvcResourceRequest,
        MessageType.SvcCustomization,
        MessageType.SvcCrosshairAngle,
        MessageType.SvcSoundFade,
        MessageType.SvcClientMaxSpeed,
        MessageType.SvcSkippedUpdate,
    )

/** V27 uses opcodes 0–50. Opcode 13 is svc_updatename instead of svc_updateuserinfo. */
private val legacyTypesV27 =
    legacyTypesV38
        .mapIndexed { index, type -> if (index == 13) MessageType.SvcUpdateName else type }
        .take(51)

/** V35 uses opcodes 0–52 and adds svc_soundfade and svc_clientmaxspeed. */
private val legacyTypesV35 = legacyTypesV38.take(53)

/** Opcodes 0–49 used by V41, V42 and V43. */
private val modernTypesV41 =
    listOf(
        MessageType.SvcBad,
        MessageType.SvcNop,
        MessageType.SvcDisconnect,
        MessageType.SvcEvent,
        MessageType.SvcVersion,
        MessageType.SvcSetView,
        MessageType.SvcSound,
        MessageType.SvcTime,
        MessageType.SvcPrint,
        MessageType.SvcStuffText,
        MessageType.SvcSetAngle,
        MessageType.SvcServerInfo,
        MessageType.SvcLightStyle,
        MessageType.SvcUpdateUserInfo,
        MessageType.SvcDeltaDescription,
        MessageType.SvcClientData,
        MessageType.SvcStopSound,
        MessageType.SvcPings,
        MessageType.SvcParticle,
        MessageType.SvcDamage,
        MessageType.SvcSpawnStatic,
        MessageType.SvcEventReliable,
        MessageType.SvcSpawnBaseline,
        MessageType.SvcTempEntity,
        MessageType.SvcSetPause,
        MessageType.SvcSignOnNum,
        MessageType.SvcCenterPrint,
        MessageType.SvcKilledMonster,
        MessageType.SvcFoundSecret,
        MessageType.SvcSpawnStaticSound,
        MessageType.SvcIntermission,
        MessageType.SvcFinale,
        MessageType.SvcCdTrack,
        MessageType.SvcRestore,
        MessageType.SvcCutscene,
        MessageType.SvcWeaponAnim,
        MessageType.SvcDecalName,
        MessageType.SvcRoomType,
        MessageType.SvcAddAngle,
        MessageType.SvcNewUserMsg,
        MessageType.SvcPacketEntities,
        MessageType.SvcDeltaPacketEntities,
        MessageType.SvcChoke,
        MessageType.SvcResourceList,
        MessageType.SvcNewMovevars,
        MessageType.SvcResourceRequest,
        MessageType.SvcCustomization,
        MessageType.SvcCrosshairAngle,
        MessageType.SvcSoundFade,
        MessageType.SvcFileTxferFailed,
    )

/** V45 and V46 use opcodes 0–55. */
private val modernTypesV45 =
    modernTypesV41 +
        listOf(
            MessageType.SvcHltv,
            MessageType.SvcDirector,
            MessageType.SvcVoiceInit,
            MessageType.SvcVoiceData,
            MessageType.SvcSendExtraInfo,
            MessageType.SvcTimeScale,
        )

/** V47 uses opcodes 0–57. */
private val modernTypesV47 =
    modernTypesV45 + listOf(MessageType.SvcResourceLocation, MessageType.SvcSendCvarValue)

/** V48 uses opcodes 0–59 and adds svc_sendcvarvalue2 and svc_exec. */
private val modernTypesV48 =
    modernTypesV47 + listOf(MessageType.SvcSendCvarValue2, MessageType.SvcExec)

object MessageIdMappingV27 : MessageIdMapping by TableMessageIdMapping(legacyTypesV27)

object MessageIdMappingV35 : MessageIdMapping by TableMessageIdMapping(legacyTypesV35)

object MessageIdMappingV38 : MessageIdMapping by TableMessageIdMapping(legacyTypesV38)

object MessageIdMappingV41 : MessageIdMapping by TableMessageIdMapping(modernTypesV41)

object MessageIdMappingV45 : MessageIdMapping by TableMessageIdMapping(modernTypesV45)

object MessageIdMappingV47 : MessageIdMapping by TableMessageIdMapping(modernTypesV47)

object MessageIdMappingV48 : MessageIdMapping by TableMessageIdMapping(modernTypesV48)
