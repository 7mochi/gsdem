package io.github.nanamochi.gsdem.dem.message.types

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.message.NetMessage
import kotlinx.io.bytestring.ByteString
import kotlinx.io.bytestring.decodeToString
import kotlinx.io.bytestring.indexOf

/** Parsed message and the byte range in the network payload. */
data class ParsedMessage(
    val opcode: Int,
    val start: Int,
    val end: Int,
    val message: NetMessage,
)

/** One entry of `svc_resourcelist`. */
data class Resource(
    val type: ResourceType,
    val name: ByteString,
    val index: Int,
    val size: Long,
    val flags: Int,
    val md5Hash: ByteString?,
    val extraInfo: ByteString?,
) {
    constructor(
        type: ResourceType,
        name: ByteArray,
        index: Int,
        size: Long,
        flags: Int,
        md5Hash: ByteArray?,
        extraInfo: ByteArray?,
    ) : this(
        type,
        ByteString(name),
        index,
        size,
        flags,
        md5Hash?.let(::ByteString),
        extraInfo?.let(::ByteString),
    )
}

/**
 * 14-byte body of `svc_spawnstaticsound`.
 *
 * Coordinates are signed 16-bit values in 1/8 units. [volume] is scaled by 1/255 and [attenuation]
 * by 1/64. [soundIndex], [entity], [pitch] and [flags] are raw values.
 */
data class StaticSound(
    val origin: Vector3,
    val soundIndex: Int,
    val volume: Float,
    val attenuation: Float,
    val entity: Int,
    val pitch: Int,
    val flags: Int,
)

/** Engine user message definition from `svc_newusermsg`. */
data class UserMessageDef(
    val name: ByteString,
    /** Fixed body size. Null when a byte-length prefix precedes the body. */
    val size: Int?,
) {
    constructor(name: ByteArray, size: Int?) : this(ByteString(name), size)

    init {
        require(name.size == 16) { "user message name is ${name.size} bytes" }
    }

    fun nameLossy(): String {
        val end = name.indexOf(0.toByte())
        return name.substring(0, if (end == -1) name.size else end).decodeToString()
    }
}

/** One entity entry of `svc_spawnbaseline`. */
data class BaselineEntry(
    val number: Int,
    val entityType: Int,
    val schema: DeltaSchema,
    val delta: DeltaUpdate,
)

/** Body of `svc_packetentities` and `svc_deltapacketentities`. */
data class EntityPacket(
    val declaredCount: Int,
    val deltaFrom: Int?,
    val updates: List<EntityUpdate>,
)

/** One entity update inside an entity packet. */
data class EntityUpdate(
    val number: Int,
    val remove: Boolean,
    val custom: Boolean,
    val newBaseline: Int?,
    val offset: Int,
    val schema: DeltaSchema?,
    val delta: DeltaUpdate?,
)

/** One entry of `svc_event`. */
data class EventEntry(
    val index: Int,
    /** Index in the packet entity array. This is not an entity number. */
    val packetIndex: Int?,
    val args: DeltaUpdate?,
    val fireTime: Int?,
)
