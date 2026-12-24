package io.github.nanamochi.gsdem.dem.message.types

/**
 * Server-to-client message types shared by every supported GoldSrc network protocol.
 *
 * Raw opcode numbers differ between protocol versions. [engineName] is the engine name used in
 * stats and error messages, while `MessageIdMapping` resolves the raw opcode for each version.
 */
enum class MessageType {
    SvcBad,
    SvcNop,
    SvcDisconnect,
    SvcUpdateStat,
    SvcVersion,
    SvcSetView,
    SvcSound,
    SvcTime,
    SvcPrint,
    SvcStuffText,
    SvcSetAngle,
    SvcServerInfo,
    SvcLightStyle,
    SvcUpdateUserInfo,
    SvcUpdateName,
    SvcUpdateFrags,
    SvcUpdateColors,
    SvcEvent,
    SvcDeltaDescription,
    SvcClientData,
    SvcStopSound,
    SvcPings,
    SvcParticle,
    SvcDamage,
    SvcSpawnStatic,
    SvcSpawnBinary,
    SvcEventReliable,
    SvcSpawnBaseline,
    SvcTempEntity,
    SvcSetPause,
    SvcSignOnNum,
    SvcCenterPrint,
    SvcKilledMonster,
    SvcFoundSecret,
    SvcSpawnStaticSound,
    SvcIntermission,
    SvcFinale,
    SvcCdTrack,
    SvcRestore,
    SvcCutscene,
    SvcWeaponAnim,
    SvcDecalName,
    SvcRoomType,
    SvcAddAngle,
    SvcNewUserMsg,
    SvcDownload,
    SvcPacketEntities,
    SvcDeltaPacketEntities,
    SvcPlayerInfo,
    SvcChoke,
    SvcResourceList,
    SvcNewMovevars,
    SvcNextUpload,
    SvcResourceRequest,
    SvcCustomization,
    SvcCrosshairAngle,
    SvcSoundFade,
    SvcClientMaxSpeed,
    SvcSkippedUpdate,
    SvcFileTxferFailed,
    SvcHltv,
    SvcDirector,
    SvcVoiceInit,
    SvcVoiceData,
    SvcSendExtraInfo,
    SvcTimeScale,
    SvcResourceLocation,
    SvcSendCvarValue,
    SvcSendCvarValue2,
    SvcExec;

    val engineName: String
        get() =
            when (this) {
                SvcEventReliable -> "svc_event_reliable"
                SvcTempEntity -> "svc_temp_entity"
                else -> "svc_" + name.removePrefix("Svc").lowercase()
            }
}
