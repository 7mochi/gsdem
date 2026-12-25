package io.github.nanamochi.gsdem.simulation

import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcDeltaDescription
import io.github.nanamochi.gsdem.dem.message.SvcHltv
import io.github.nanamochi.gsdem.dem.message.SvcNewUserMsg
import io.github.nanamochi.gsdem.dem.message.SvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.SvcTime
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.LegacySchemaTable
import io.github.nanamochi.gsdem.dem.message.types.ParsedMessage
import io.github.nanamochi.gsdem.dem.message.types.UserMessageDef
import io.github.nanamochi.gsdem.dem.message.types.metaSchema
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.Protocols

private const val LEGACY_NETWORK_HEADER = 8

/** Decodes network messages and updates the state needed by later messages. */
class Decoder(private val protocol: Protocol) {
    private val meta = metaSchema()
    private val schemas = HashMap<String, DeltaSchema>()
    private val userMessages = MutableList<UserMessageDef?>(256) { null }

    var maxClients: Int = 0
        private set

    var instancedBaselines: Int = 0
        private set

    var hltv: Boolean = false
        private set

    var timeBits: Int = 0
        private set

    var segment: Int = 0
        private set

    fun networkFrame(payload: ByteArray, onMessage: (ParsedMessage) -> Unit) {
        val reader = BinaryReader(payload, bitOrder = protocol.bitOrder)
        while (!reader.isEmpty) {
            val context =
                DemoState(
                    meta = meta,
                    schema = ::schema,
                    userMessages = userMessages,
                    maxClients = maxClients,
                    instancedBaselines = instancedBaselines,
                    hltv = hltv,
                    timeBits = timeBits,
                )
            val parsed = protocol.decode(reader, context)
            apply(parsed)
            onMessage(parsed)
        }
    }

    /** Decodes a demo protocol 4 payload after the 8-byte engine header. */
    fun legacyNetworkFrame(payload: ByteArray, onMessage: (ParsedMessage) -> Unit) {
        require(payload.size >= LEGACY_NETWORK_HEADER) {
            "legacy network payload has ${payload.size} bytes, needs $LEGACY_NETWORK_HEADER"
        }

        networkFrame(payload.copyOfRange(LEGACY_NETWORK_HEADER, payload.size), onMessage)
    }

    private fun schema(name: String): DeltaSchema? =
        schemas[name]
            ?: if (protocol.version in 27..40) {
                LegacySchemaTable.schema(protocol.version, name)
            } else {
                null
            }

    private fun apply(parsed: ParsedMessage) {
        when (val message = parsed.message) {
            is SvcTime -> timeBits = message.bits
            is SvcServerInfo -> {
                Protocols.select(protocol.demoProtocol, message.protocol)
                segment++
                maxClients = message.maxClients
                instancedBaselines = 0
            }
            is LegacySvcServerInfo -> {
                segment++
                maxClients = message.maxClients
                instancedBaselines = 0
            }
            is SvcDeltaDescription -> schemas[message.schema.nameLossy()] = message.schema
            is SvcNewUserMsg -> {
                if (message.id in userMessages.indices) userMessages[message.id] = message.def
            }
            is SvcHltv -> {
                if (message.command == 0) hltv = true
            }
            is SvcSpawnBaseline -> instancedBaselines = message.instanced.size
            else -> Unit
        }
    }
}
