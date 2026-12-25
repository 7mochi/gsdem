package io.github.nanamochi.gsdem.simulation.state

import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcDeltaPacketEntities
import io.github.nanamochi.gsdem.dem.message.LegacySvcPacketEntities
import io.github.nanamochi.gsdem.dem.message.LegacySvcServerInfo
import io.github.nanamochi.gsdem.dem.message.LegacySvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.LegacySvcUpdateFrags
import io.github.nanamochi.gsdem.dem.message.LegacySvcUpdateName
import io.github.nanamochi.gsdem.dem.message.SvcDeltaDescription
import io.github.nanamochi.gsdem.dem.message.SvcDeltaPacketEntities
import io.github.nanamochi.gsdem.dem.message.SvcHltv
import io.github.nanamochi.gsdem.dem.message.SvcNewUserMsg
import io.github.nanamochi.gsdem.dem.message.SvcPacketEntities
import io.github.nanamochi.gsdem.dem.message.SvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.SvcTime
import io.github.nanamochi.gsdem.dem.message.SvcUpdateUserInfo
import io.github.nanamochi.gsdem.dem.message.types.Delta
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.EntityPacket
import io.github.nanamochi.gsdem.dem.message.types.EntityUpdate
import io.github.nanamochi.gsdem.dem.message.types.LegacySchemaTable
import io.github.nanamochi.gsdem.dem.message.types.ParsedMessage
import io.github.nanamochi.gsdem.dem.message.types.UserMessageDef
import io.github.nanamochi.gsdem.dem.message.types.metaSchema
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.Protocols
import java.util.TreeMap
import kotlinx.io.bytestring.decodeToString

private const val LEGACY_NETWORK_HEADER = 8
private const val MAX_HISTORY = 256

/** Entity state after one network packet. */
data class Snapshot(
    val sequence: Long,
    val serverTimeBits: Int,
    val entities: List<EntityState>,
    val inferred: Boolean,
)

/** Decodes network messages and updates the state needed by later messages and snapshots. */
class NetworkDecoder(private val protocol: Protocol) {
    private val meta = metaSchema()
    private val schemas = HashMap<String, DeltaSchema>()
    private val userMessages = MutableList<UserMessageDef?>(256) { null }
    private var baselines: Map<Int, Delta> = emptyMap()
    private var instanced: List<Delta> = emptyList()
    private val history = ArrayList<Snapshot>()
    private val playerMap = TreeMap<Int, PlayerInfo>()

    var maxClients: Int = 0
        private set

    var playerNum: Int = 0
        private set

    var hltv: Boolean = false
        private set

    var timeBits: Int = 0
        private set

    var segment: Int = 0
        private set

    val players: List<PlayerInfo>
        get() = playerMap.values.toList()

    fun latestSnapshot(): Snapshot? = history.lastOrNull()

    fun networkFrame(sequence: Long, payload: ByteArray, onMessage: (ParsedMessage) -> Unit) {
        decodePayload(sequence, payload, onMessage)
    }

    /** Decodes a demo protocol 4 payload after the 8-byte engine header. */
    fun legacyNetworkFrame(payload: ByteArray, onMessage: (ParsedMessage) -> Unit) {
        require(payload.size >= LEGACY_NETWORK_HEADER) {
            "legacy network payload has ${payload.size} bytes, needs $LEGACY_NETWORK_HEADER"
        }

        var sequence = 0L
        for (index in 4 until 8) {
            sequence = sequence or ((payload[index].toLong() and 0xFFL) shl ((index - 4) * 8))
        }

        decodePayload(sequence, payload.copyOfRange(LEGACY_NETWORK_HEADER, payload.size), onMessage)
    }

    private fun decodePayload(
        sequence: Long,
        payload: ByteArray,
        onMessage: (ParsedMessage) -> Unit,
    ) {
        val reader = BinaryReader(payload, bitOrder = protocol.bitOrder)
        while (!reader.isEmpty) {
            val context =
                DemoState(
                    meta = meta,
                    schema = ::schema,
                    userMessages = userMessages,
                    maxClients = maxClients,
                    instancedBaselines = instanced.size,
                    hltv = hltv,
                    timeBits = timeBits,
                )
            val parsed = protocol.decode(reader, context)

            apply(parsed, sequence)
            onMessage(parsed)
        }
    }

    private fun schema(name: String): DeltaSchema? =
        schemas[name]
            ?: if (protocol.version in 27..40) {
                LegacySchemaTable.schema(protocol.version, name)
            } else {
                null
            }

    private fun apply(parsed: ParsedMessage, sequence: Long) {
        when (val message = parsed.message) {
            is SvcTime -> timeBits = message.bits
            is SvcServerInfo -> {
                Protocols.select(protocol.demoProtocol, message.protocol)
                resetSession(message.maxClients, message.playerNum)
            }
            is LegacySvcServerInfo -> resetSession(message.maxClients, message.playerNum)
            is SvcDeltaDescription -> schemas[message.schema.nameLossy()] = message.schema
            is SvcNewUserMsg -> {
                if (message.id in userMessages.indices) userMessages[message.id] = message.def
            }
            is SvcHltv -> {
                if (message.command == 0) hltv = true
            }
            is SvcSpawnBaseline -> applyBaseline(message)
            is LegacySvcSpawnBaseline -> {
                val baseline = message.baseline ?: return
                val updated = HashMap(baselines)
                updated[message.number] = baseline.fields
                baselines = updated
            }
            is SvcPacketEntities -> fullEntities(sequence, message.packet)
            is SvcDeltaPacketEntities -> deltaEntities(sequence, message.packet)
            is LegacySvcPacketEntities -> {
                val packet = message.packet ?: return
                fullEntities(sequence, packet)
            }
            is LegacySvcDeltaPacketEntities -> {
                val packet = message.packet ?: return
                deltaEntities(sequence, packet)
            }
            is SvcUpdateUserInfo -> updateUserInfo(message)
            is LegacySvcUpdateName -> updateLegacyName(message)
            is LegacySvcUpdateFrags -> updateLegacyFrags(message)
            else -> Unit
        }
    }

    private fun resetSession(maxClients: Int, playerNum: Int) {
        segment++
        this.maxClients = maxClients
        this.playerNum = playerNum
        baselines = emptyMap()
        instanced = emptyList()
        history.clear()
        playerMap.clear()
    }

    private fun applyBaseline(message: SvcSpawnBaseline) {
        val map = HashMap<Int, Delta>()
        for ([number, _, schema, delta] in message.entities) {
            map[number] = Delta().applyUpdate(schema, delta)
        }
        baselines = map
        val schema = schema("entity_state_t")
        instanced =
            if (schema != null) {
                message.instanced.map { Delta().applyUpdate(schema, it) }
            } else {
                emptyList()
            }
    }

    private fun updateUserInfo(message: SvcUpdateUserInfo) {
        val info = message.info.toByteArray()
        val nameBytes = userinfoValue(info, "name".encodeToByteArray())
        if (nameBytes == null) {
            playerMap.remove(message.slot)
            return
        }

        val hash = message.hash.toByteArray()
        val zeroHash = hash.isNotEmpty() && hash.all { it == 0.toByte() }
        val bot = zeroHash || userinfoValue(info, "*bot".encodeToByteArray()) != null

        val previous = playerMap[message.slot]
        playerMap[message.slot] =
            PlayerInfo(
                message.slot,
                message.userId,
                nameBytes.decodeToString(),
                bot,
                previous?.frags ?: 0,
            )
    }

    private fun updateLegacyName(message: LegacySvcUpdateName) {
        val slot = message.slot and 0x7F
        val previous = playerMap[slot]
        playerMap[slot] =
            PlayerInfo(
                slot,
                previous?.userId ?: 0,
                message.name.decodeToString(),
                previous?.bot ?: false,
                previous?.frags ?: 0,
            )
    }

    private fun updateLegacyFrags(message: LegacySvcUpdateFrags) {
        val previous = playerMap[message.slot]
        val player =
            previous?.copy(frags = message.frags)
                ?: PlayerInfo(message.slot, 0, "", false, message.frags)
        playerMap[message.slot] = player
    }

    private fun fullEntities(sequence: Long, packet: EntityPacket) {
        val out = ArrayList<EntityState>(packet.updates.size)
        for (update in packet.updates) {
            if (update.remove) continue

            val newBaseline = update.newBaseline
            val base =
                when {
                    newBaseline != null -> instancedBaseline(newBaseline)
                    update.offset > 0 -> {
                        if (update.offset > out.size) {
                            throw IllegalArgumentException(
                                "entity offset ${update.offset} past ${out.size} entities"
                            )
                        }
                        out[out.size - update.offset].fields
                    }
                    else -> baselines[update.number] ?: Delta()
                }

            addOrdered(out, updateState(update, base))
        }

        if (packet.declaredCount != out.size) {
            throw IllegalArgumentException(
                "entity packet declares ${packet.declaredCount} entities, got ${out.size}"
            )
        }

        addSnapshot(sequence, out, inferred = false)
    }

    private fun deltaEntities(sequence: Long, packet: EntityPacket) {
        val from = packet.deltaFrom ?: 0
        val strict = history.lastOrNull { (it.sequence and 0xFFL) == (from.toLong() and 0xFFL) }
        val candidates = ArrayList<Snapshot>(history.size + 1)
        if (strict != null) candidates.add(strict)
        for (index in history.indices.reversed()) {
            val candidate = history[index]
            if (candidate !== strict) candidates.add(candidate)
            if (candidates.size > 64) break
        }

        var lastError: Exception? = null
        for ([index, candidate] in candidates.withIndex()) {
            try {
                val entities = rebuild(packet, candidate.entities)
                addSnapshot(sequence, entities, inferred = index > 0 || candidate.inferred)
                return
            } catch (cause: Exception) {
                if (lastError == null) lastError = cause
            }
        }

        try {
            val entities = rebuild(packet, emptyList())
            addSnapshot(sequence, entities, inferred = true)
            return
        } catch (cause: Exception) {
            if (lastError == null) lastError = cause
        }

        throw lastError
    }

    private fun rebuild(packet: EntityPacket, old: List<EntityState>): List<EntityState> {
        val out = ArrayList<EntityState>(old.size + 8)
        var oldIndex = 0

        for (update in packet.updates) {
            while (oldIndex < old.size && old[oldIndex].number < update.number) {
                addOrdered(out, old[oldIndex])
                oldIndex++
            }

            val same = oldIndex < old.size && old[oldIndex].number == update.number
            if (update.remove) {
                if (same) oldIndex++
                continue
            }

            val newBaseline = update.newBaseline
            val base =
                when {
                    same -> {
                        val fields = old[oldIndex].fields
                        oldIndex++
                        fields
                    }
                    newBaseline != null -> instancedBaseline(newBaseline)
                    else -> baselines[update.number] ?: Delta()
                }
            addOrdered(out, updateState(update, base))
        }

        while (oldIndex < old.size) {
            addOrdered(out, old[oldIndex])
            oldIndex++
        }

        if (packet.declaredCount != out.size) {
            throw IllegalArgumentException(
                "entity packet declares ${packet.declaredCount} entities, got ${out.size}"
            )
        }

        return out
    }

    private fun updateState(update: EntityUpdate, base: Delta): EntityState {
        val schema =
            update.schema ?: throw IllegalArgumentException("entity ${update.number} has no schema")
        val delta =
            update.delta ?: throw IllegalArgumentException("entity ${update.number} has no delta")

        return EntityState(update.number, update.custom, schema, base.applyUpdate(schema, delta))
    }

    private fun instancedBaseline(index: Int): Delta =
        instanced.getOrNull(index)
            ?: throw IllegalArgumentException("instanced baseline $index of ${instanced.size}")

    private fun addOrdered(out: MutableList<EntityState>, state: EntityState) {
        val previous = out.lastOrNull()
        if (previous != null && previous.number >= state.number) {
            throw IllegalArgumentException(
                "entities out of order: ${previous.number} then ${state.number}"
            )
        }

        out.add(state)
    }

    private fun addSnapshot(sequence: Long, entities: List<EntityState>, inferred: Boolean) {
        if (history.size == MAX_HISTORY) history.removeAt(0)
        history.add(Snapshot(sequence, timeBits, entities.toList(), inferred))
    }
}

private fun userinfoValue(info: ByteArray, key: ByteArray): ByteArray? {
    var index = 0
    if (info.firstOrNull() == '\\'.code.toByte()) index = 1

    while (index < info.size) {
        val keyStart = index
        while (index < info.size && info[index] != '\\'.code.toByte()) index++
        val keyEnd = index
        if (index >= info.size) return null
        index++

        val valueStart = index
        while (index < info.size && info[index] != '\\'.code.toByte()) index++
        val valueEnd = index
        if (index < info.size) index++

        if (keyEnd - keyStart == key.size) {
            var same = true
            for (i in key.indices) {
                if (info[keyStart + i] != key[i]) {
                    same = false
                    break
                }
            }
            if (same) return info.copyOfRange(valueStart, valueEnd)
        }
    }

    return null
}
