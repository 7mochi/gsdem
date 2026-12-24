package io.github.nanamochi.gsdem.dem.message

import io.github.nanamochi.gsdem.dem.message.types.BaselineEntry
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DeltaUpdate
import io.github.nanamochi.gsdem.dem.message.types.EntityPacket
import io.github.nanamochi.gsdem.dem.message.types.EventEntry
import io.github.nanamochi.gsdem.dem.message.types.LegacyBaselineState
import io.github.nanamochi.gsdem.dem.message.types.LegacyClientData
import io.github.nanamochi.gsdem.dem.message.types.LegacyPlayerState
import io.github.nanamochi.gsdem.dem.message.types.LegacySound
import io.github.nanamochi.gsdem.dem.message.types.OriginCoord
import io.github.nanamochi.gsdem.dem.message.types.Resource
import io.github.nanamochi.gsdem.dem.message.types.StaticSound
import io.github.nanamochi.gsdem.dem.message.types.UserMessageDef
import kotlinx.io.bytestring.ByteString

internal fun ByteArray.toByteString(): ByteString = ByteString(this)

/** Server-to-client GoldSrc network messages. */
sealed interface NetMessage

data object SvcNop : NetMessage

data class SvcDisconnect(val text: ByteString) : NetMessage {
    constructor(text: ByteArray) : this(text.toByteString())
}

data class SvcEvent(val entries: List<EventEntry>) : NetMessage

data class SvcVersion(val version: Long) : NetMessage

data class SvcSetView(val entity: Int) : NetMessage

data class SvcTime(val bits: Int) : NetMessage

data class SvcPrint(val text: ByteString) : NetMessage {
    constructor(text: ByteArray) : this(text.toByteString())
}

data class SvcStuffText(val text: ByteString) : NetMessage {
    constructor(text: ByteArray) : this(text.toByteString())
}

data class SvcSetAngle(val angles: List<Int>) : NetMessage

data class SvcLightStyle(val index: Int, val style: ByteString) : NetMessage {
    constructor(index: Int, style: ByteArray) : this(index, style.toByteString())
}

data class SvcUpdateUserInfo(
    val slot: Int,
    val userId: Long,
    val info: ByteString,
    val hash: ByteString,
) : NetMessage {
    constructor(
        slot: Int,
        userId: Long,
        info: ByteArray,
        hash: ByteArray,
    ) : this(slot, userId, info.toByteString(), hash.toByteString())
}

data class SvcDeltaDescription(val schema: DeltaSchema) : NetMessage

data class SvcStopSound(val entity: Int) : NetMessage

data class SvcPings(val packed: List<Long>) : NetMessage

data class SvcParticle(val body: ByteString) : NetMessage {
    constructor(body: ByteArray) : this(body.toByteString())
}

data class SvcSpawnStatic(val body: ByteString) : NetMessage {
    constructor(body: ByteArray) : this(body.toByteString())
}

data class SvcTempEntity(val kind: Int, val body: ByteString) : NetMessage {
    constructor(kind: Int, body: ByteArray) : this(kind, body.toByteString())
}

data class SvcSetPause(val state: Int) : NetMessage

data class SvcSignOnNum(val num: Int) : NetMessage

data class SvcCenterPrint(val text: ByteString) : NetMessage {
    constructor(text: ByteArray) : this(text.toByteString())
}

data object SvcKilledMonster : NetMessage

data object SvcFoundSecret : NetMessage

data class SvcSpawnStaticSound(
    val body: ByteString,
    val sound: StaticSound,
) : NetMessage {
    constructor(body: ByteArray, sound: StaticSound) : this(body.toByteString(), sound)
}

data object SvcIntermission : NetMessage

data class SvcFinale(val text: ByteString) : NetMessage {
    constructor(text: ByteArray) : this(text.toByteString())
}

data class SvcCdTrack(val track: Int, val loop: Int) : NetMessage

data class SvcRestore(val save: ByteString, val maps: List<ByteString>) : NetMessage {
    constructor(
        save: ByteArray,
        maps: List<ByteArray>,
    ) : this(save.toByteString(), maps.map { it.toByteString() })
}

data class SvcCutscene(val text: ByteString) : NetMessage {
    constructor(text: ByteArray) : this(text.toByteString())
}

data class SvcWeaponAnim(val sequence: Int, val body: Int) : NetMessage

data class SvcDecalName(val index: Int, val name: ByteString) : NetMessage {
    constructor(index: Int, name: ByteArray) : this(index, name.toByteString())
}

data class SvcRoomType(val roomType: Int) : NetMessage

data class SvcAddAngle(val angle: Int) : NetMessage

data class SvcNewUserMsg(val id: Int, val def: UserMessageDef) : NetMessage

data class SvcPacketEntities(val packet: EntityPacket) : NetMessage

data class SvcDeltaPacketEntities(val packet: EntityPacket) : NetMessage

data object SvcChoke : NetMessage

data class SvcResourceList(
    val resources: List<Resource>,
    val consistency: List<Pair<Boolean, Int>>?,
) : NetMessage

data class SvcNewMovevars(val body: ByteString) : NetMessage {
    constructor(body: ByteArray) : this(body.toByteString())
}

data class SvcResourceRequest(val requestId: Long, val resourceIndex: Long) : NetMessage

data class SvcCustomization(val body: ByteString) : NetMessage {
    constructor(body: ByteArray) : this(body.toByteString())
}

data class SvcCrosshairAngle(val pitch: Int, val yaw: Int) : NetMessage

data class SvcSoundFade(val body: ByteString) : NetMessage {
    constructor(body: ByteArray) : this(body.toByteString())
}

data class SvcFileTxferFailed(val name: ByteString) : NetMessage {
    constructor(name: ByteArray) : this(name.toByteString())
}

data class SvcHltv(val command: Int) : NetMessage

data class SvcDirector(val body: ByteString) : NetMessage {
    constructor(body: ByteArray) : this(body.toByteString())
}

data class SvcVoiceInit(val codec: ByteString, val quality: Int) : NetMessage {
    constructor(codec: ByteArray, quality: Int) : this(codec.toByteString(), quality)
}

data class SvcVoiceData(val slot: Int, val data: ByteString) : NetMessage {
    constructor(slot: Int, data: ByteArray) : this(slot, data.toByteString())
}

data class SvcSendExtraInfo(val fallbackDir: ByteString, val canCheat: Int) : NetMessage {
    constructor(fallbackDir: ByteArray, canCheat: Int) : this(fallbackDir.toByteString(), canCheat)
}

data class SvcTimeScale(val bits: Int) : NetMessage

data class SvcResourceLocation(val location: ByteString) : NetMessage {
    constructor(location: ByteArray) : this(location.toByteString())
}

data class SvcSendCvarValue(val name: ByteString) : NetMessage {
    constructor(name: ByteArray) : this(name.toByteString())
}

data class SvcSendCvarValue2(val request: Long, val name: ByteString) : NetMessage {
    constructor(request: Long, name: ByteArray) : this(request, name.toByteString())
}

/** Runs the map config for kind 0 or the class config named in [option] for kind 1. */
data class SvcExec(val kind: Int, val option: Int?) : NetMessage

/** The local player took damage. The message has no body. */
data object SvcDamage : NetMessage

data class SvcUpdateStat(val index: Int, val value: Long) : NetMessage

/** `svc_sound` body. */
data class SvcSound(
    val flags: Int,
    val volume: Int?,
    val attenuation: Int?,
    val channel: Int,
    val entity: Int,
    val soundIndex: Int,
    val origin: List<OriginCoord?>,
    val pitch: Int?,
) : NetMessage

/** `svc_serverinfo` body. */
data class SvcServerInfo(
    val protocol: Int,
    val spawnCount: Int,
    val mapCrc: Int,
    val clientDllMd5: ByteString,
    val maxClients: Int,
    val playerNum: Int,
    val gameType: Int,
    val gameDir: ByteString,
    val hostName: ByteString,
    val mapName: ByteString,
    val mapCycle: ByteString,
) : NetMessage {
    constructor(
        protocol: Int,
        spawnCount: Int,
        mapCrc: Int,
        clientDllMd5: ByteArray,
        maxClients: Int,
        playerNum: Int,
        gameType: Int,
        gameDir: ByteArray,
        hostName: ByteArray,
        mapName: ByteArray,
        mapCycle: ByteArray,
    ) : this(
        protocol,
        spawnCount,
        mapCrc,
        ByteString(clientDllMd5),
        maxClients,
        playerNum,
        gameType,
        ByteString(gameDir),
        ByteString(hostName),
        ByteString(mapName),
        ByteString(mapCycle),
    )
}

/** Body of `svc_clientdata`. */
data class SvcClientData(
    val deltaFrom: Int?,
    val client: DeltaUpdate?,
    val weapons: List<Pair<Int, DeltaUpdate>>,
) : NetMessage

/** Body of `svc_event_reliable`. */
data class SvcEventReliable(
    val index: Int,
    val args: DeltaUpdate,
    val delay: Int?,
) : NetMessage

/** Body of `svc_spawnbaseline`. */
data class SvcSpawnBaseline(
    val entities: List<BaselineEntry>,
    val instanced: List<DeltaUpdate>,
) : NetMessage

data class LegacySvcServerInfo(
    val protocol: Long,
    val spawnCount: Long,
    val mapCrc: Long,
    val extra: Long,
    val maxClients: Int,
    val playerNum: Int,
    val gameType: Int,
    val gameDir: ByteString,
    val mapName: ByteString,
    val mapCycle: ByteString,
) : NetMessage {
    constructor(
        protocol: Long,
        spawnCount: Long,
        mapCrc: Long,
        extra: Long,
        maxClients: Int,
        playerNum: Int,
        gameType: Int,
        gameDir: ByteArray,
        mapName: ByteArray,
        mapCycle: ByteArray,
    ) : this(
        protocol,
        spawnCount,
        mapCrc,
        extra,
        maxClients,
        playerNum,
        gameType,
        gameDir.toByteString(),
        mapName.toByteString(),
        mapCycle.toByteString(),
    )
}

data class LegacySvcClientData(
    val raw: ByteString,
    val state: LegacyClientData? = null,
) : NetMessage {
    constructor(raw: ByteArray, state: LegacyClientData? = null) : this(raw.toByteString(), state)
}

data class LegacySvcPlayerInfo(
    val raw: ByteString,
    val state: LegacyPlayerState? = null,
) : NetMessage {
    constructor(raw: ByteArray, state: LegacyPlayerState? = null) : this(raw.toByteString(), state)
}

data class LegacySvcPacketEntities(
    val raw: ByteString,
    val packet: EntityPacket? = null,
) : NetMessage {
    constructor(raw: ByteArray, packet: EntityPacket? = null) : this(raw.toByteString(), packet)
}

data class LegacySvcDeltaPacketEntities(
    val raw: ByteString,
    val packet: EntityPacket? = null,
) : NetMessage {
    constructor(raw: ByteArray, packet: EntityPacket? = null) : this(raw.toByteString(), packet)
}

data class LegacySvcSound(
    val raw: ByteString,
    val sound: LegacySound,
) : NetMessage {
    constructor(raw: ByteArray, sound: LegacySound) : this(raw.toByteString(), sound)
}

data class LegacySvcResourceList(
    val raw: ByteString,
    val total: Int = 0,
    val start: Int = 0,
    val end: Int = 0,
    val resources: List<Resource> = emptyList(),
) : NetMessage {
    constructor(
        raw: ByteArray,
        total: Int = 0,
        start: Int = 0,
        end: Int = 0,
        resources: List<Resource> = emptyList(),
    ) : this(raw.toByteString(), total, start, end, resources)
}

data class LegacySvcSpawnBaseline(
    val raw: ByteString,
    val number: Int = 0,
    val baseline: LegacyBaselineState? = null,
) : NetMessage {
    constructor(
        raw: ByteArray,
        number: Int = 0,
        baseline: LegacyBaselineState? = null,
    ) : this(raw.toByteString(), number, baseline)
}

data class LegacySvcSpawnStatic(
    val raw: ByteString,
    val baseline: LegacyBaselineState? = null,
) : NetMessage {
    constructor(
        raw: ByteArray,
        baseline: LegacyBaselineState? = null,
    ) : this(raw.toByteString(), baseline)
}

data class LegacySvcChoke(val count: Int) : NetMessage

data class LegacySvcSkippedUpdate(val value: Int) : NetMessage

data class LegacySvcClientMaxSpeed(val slot: Int, val speedBits: Int) : NetMessage

data class LegacySvcRestore(val raw: ByteString) : NetMessage {
    constructor(raw: ByteArray) : this(raw.toByteString())
}

data class LegacySvcDownload(val raw: ByteString) : NetMessage {
    constructor(raw: ByteArray) : this(raw.toByteString())
}

data class LegacySvcNextUpload(val raw: ByteString) : NetMessage {
    constructor(raw: ByteArray) : this(raw.toByteString())
}

data class LegacySvcSoundFade(val raw: ByteString) : NetMessage {
    constructor(raw: ByteArray) : this(raw.toByteString())
}

/**
 * Protocol 27 `svc_updatename`. Bits 0-6 of the byte are the player slot and bit 7 is a flag.
 * Handler `0x1007520d` masks the slot with `0xffffff7f` and calls `0x10074990(slot)` when the flag
 * is set.
 */
data class LegacySvcUpdateName(
    val slot: Int,
    val name: ByteString,
    val flag: Boolean = false,
) : NetMessage {
    constructor(
        slot: Int,
        name: ByteArray,
        flag: Boolean = false,
    ) : this(slot, name.toByteString(), flag)
}

data class LegacySvcUpdateFrags(val slot: Int, val frags: Int) : NetMessage

data class UserMessage(val id: Int, val data: ByteString) : NetMessage {
    constructor(id: Int, data: ByteArray) : this(id, data.toByteString())
}
