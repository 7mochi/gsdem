package io.github.nanamochi.gsdem.dem.protocol

import io.github.nanamochi.gsdem.dem.MalformedDeltaException
import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.binary.BitOrder
import io.github.nanamochi.gsdem.dem.message.NetMessage
import io.github.nanamochi.gsdem.dem.message.UserMessage
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import io.github.nanamochi.gsdem.dem.message.types.ParsedMessage
import io.github.nanamochi.gsdem.dem.message.types.UserMessageDef
import io.github.nanamochi.gsdem.dem.message.types.metaSchema
import kotlin.reflect.KClass
import kotlinx.io.EOFException

/** Decodes one message body (after the opcode) for a protocol version. */
fun interface MessageDecoder<out M : NetMessage> {
    fun decode(protocol: Protocol, reader: BinaryReader, context: DemoState): M
}

/** Encodes one message body (after the opcode) for a protocol version. */
fun interface MessageEncoder<in M : NetMessage> {
    fun encode(protocol: Protocol, message: M, writer: BinaryWriter, context: EncodeContext)
}

/**
 * State needed to encode network messages. Decoded messages store the transmitted raw values, so
 * schemas and user message definitions are enough to encode them back.
 */
data class EncodeContext(
    val meta: DeltaSchema = metaSchema(),
    val schema: (String) -> DeltaSchema? = { null },
    val userMessages: List<UserMessageDef?> = List(256) { null },
    val instancedBaselines: Int = 0,
    val timeBits: Int = 0,
) {
    fun requireSchema(name: String): DeltaSchema =
        schema(name) ?: throw MalformedMessageException("missing delta schema \"$name\"")
}

/**
 * NetMessage read/write rules for one network protocol version.
 *
 * The version is immutable. A newer version derives from this one and overrides only what differs.
 */
class Protocol
internal constructor(
    /** Network protocol number from the demo header. */
    val version: Int,
    /** Demo protocol number from the demo header. */
    val demoProtocol: Int,
    /** Bit packing order for bit-level fields. Aligned byte values stay little-endian. */
    val bitOrder: BitOrder,
    /** Raw opcode table for this protocol version. */
    val idMapping: MessageIdMapping,
    /** First opcode that can be a user message registered by `svc_newusermsg`. */
    val firstUserMessage: Int,
    /** Whether unregistered user message opcodes use the dynamic user message codec. */
    val dynamicUserMessages: Boolean,
    internal val decoders: Map<MessageType, MessageDecoder<*>>,
    internal val encoders: Map<KClass<out NetMessage>, EncoderEntry>,
) {
    internal data class EncoderEntry(val type: MessageType, val encoder: MessageEncoder<*>)

    /** Raw opcode for [type] in this protocol version, or null when the message does not exist. */
    fun rawId(type: MessageType): Int? = idMapping.rawId(type)

    /** Engine name for raw [opcode] in this protocol version. */
    fun messageName(opcode: Int): String {
        val type = idMapping.messageType(opcode)
        if (type != null) return type.engineName
        if (dynamicUserMessages && opcode >= firstUserMessage) return "user_message"
        return "svc_unknown"
    }

    /**
     * Decodes one message starting at the reader's current byte-aligned position.
     *
     * After a packed body the cursor moves to the next whole byte.
     */
    fun decode(reader: BinaryReader, context: DemoState): ParsedMessage {
        val start = (reader.bitPosition + 7) / 8
        try {
            val opcode = reader.readUByte()
            val message = decodeMessage(opcode, reader, context)
            val end = (reader.bitPosition + 7) / 8
            reader.seek(end)
            return ParsedMessage(opcode, start, end, message)
        } catch (cause: MalformedMessageException) {
            throw cause
        } catch (cause: MalformedDeltaException) {
            throw MalformedMessageException(cause.message ?: "delta error", cause)
        } catch (cause: EOFException) {
            throw MalformedMessageException(cause.message ?: "bit read failed", cause)
        } catch (cause: IllegalArgumentException) {
            throw MalformedMessageException(cause.message ?: "bit read failed", cause)
        }
    }

    private fun decodeMessage(opcode: Int, reader: BinaryReader, context: DemoState): NetMessage {
        val decoder = idMapping.messageType(opcode)?.let { decoders[it] }
        if (decoder != null) {
            return decoder.decode(this, reader, context)
        }

        if (dynamicUserMessages && opcode >= firstUserMessage) {
            val definition =
                context.userMessages.getOrNull(opcode)
                    ?: throw MalformedMessageException("user message $opcode was never registered")
            val size = definition.size ?: reader.readUByte()
            return UserMessage(opcode, reader.readBytes(size))
        }

        throw MalformedMessageException("opcode $opcode has no known layout")
    }

    /** Decodes every message in [payload] until it is exhausted. */
    fun decodeAll(payload: ByteArray, context: DemoState): List<ParsedMessage> = buildList {
        val reader = BinaryReader(payload, bitOrder = bitOrder)
        while (!reader.isEmpty) add(decode(reader, context))
    }

    /** Encodes one message, including the opcode. Trailing bits pad on the next byte write. */
    fun encode(message: NetMessage, writer: BinaryWriter, context: EncodeContext) {
        try {
            if (message is UserMessage && dynamicUserMessages) {
                encodeUserMessage(message, writer, context)
                return
            }

            val entry =
                encoders[message::class]
                    ?: throw MalformedMessageException(
                        "message ${message::class.simpleName} has no writer for protocol $version"
                    )

            val opcode =
                idMapping.rawId(entry.type)
                    ?: throw MalformedMessageException(
                        "message ${message::class.simpleName} (${entry.type.engineName}) " +
                            "is not used by protocol $version"
                    )
            writer.writeUByte(opcode)
            @Suppress("UNCHECKED_CAST")
            (entry.encoder as MessageEncoder<NetMessage>).encode(this, message, writer, context)
        } catch (cause: MalformedMessageException) {
            throw cause
        } catch (cause: MalformedDeltaException) {
            throw MalformedMessageException(cause.message ?: "delta error", cause)
        } catch (cause: EOFException) {
            throw MalformedMessageException(cause.message ?: "bit write failed", cause)
        } catch (cause: IllegalArgumentException) {
            throw MalformedMessageException(cause.message ?: "bit write failed", cause)
        }
    }

    private fun encodeUserMessage(
        message: UserMessage,
        writer: BinaryWriter,
        context: EncodeContext,
    ) {
        val definition =
            context.userMessages.getOrNull(message.id)
                ?: throw MalformedMessageException(
                    "user message ${message.id} was never registered"
                )
        writer.writeUByte(message.id)
        val fixedSize = definition.size
        if (fixedSize != null) {
            if (message.data.size != fixedSize) {
                throw MalformedMessageException(
                    "user message ${message.id} needs $fixedSize bytes, has ${message.data.size}"
                )
            }
        } else {
            writer.writeUByte(message.data.size)
        }
        writer.writeBytes(message.data)
    }

    /** Encodes a sequence of messages as one network payload. */
    fun encodeAll(
        messages: Iterable<NetMessage>,
        context: EncodeContext = EncodeContext(),
    ): ByteArray {
        val writer = BinaryWriter(bitOrder)
        for (message in messages) encode(message, writer, context)
        return writer.toByteArray()
    }
}
