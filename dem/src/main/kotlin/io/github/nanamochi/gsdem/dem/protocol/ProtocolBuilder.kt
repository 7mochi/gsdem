package io.github.nanamochi.gsdem.dem.protocol

import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.binary.BitOrder
import io.github.nanamochi.gsdem.dem.message.NetMessage
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.MessageType
import kotlin.reflect.KClass

@DslMarker annotation class ProtocolDsl

fun protocol(version: Int, block: ProtocolBuilder.() -> Unit): Protocol =
    ProtocolBuilder(version).apply(block).build()

/** Applies [block] to a copy of this protocol. The base protocol stays unchanged. */
fun Protocol.derive(version: Int, block: ProtocolBuilder.() -> Unit): Protocol =
    ProtocolBuilder(version, this).apply(block).build()

/** Mutable configuration for [protocol] and [derive]. [build] copies the current values. */
@ProtocolDsl
class ProtocolBuilder internal constructor(val version: Int, base: Protocol? = null) {
    var demoProtocol: Int = base?.demoProtocol ?: 4
    var bitOrder: BitOrder = base?.bitOrder ?: BitOrder.MsbFirst
    var idMapping: MessageIdMapping = base?.idMapping ?: MessageIdMappingV27
    var firstUserMessage: Int = base?.firstUserMessage ?: 51
    var dynamicUserMessages: Boolean = base?.dynamicUserMessages ?: true

    private val decoderOverrides: MutableMap<MessageType, MessageDecoder<*>> =
        base?.decoders?.toMutableMap() ?: mutableMapOf()

    private val encoderOverrides: MutableMap<KClass<out NetMessage>, Protocol.EncoderEntry> =
        base?.encoders?.toMutableMap() ?: mutableMapOf()

    /** Registers a body decoder for message [type]. */
    fun decode(type: MessageType, decoder: (BinaryReader, DemoState) -> NetMessage) {
        decoderOverrides[type] = MessageDecoder { _, reader, context ->
            decoder(reader, context)
        }
    }

    fun decode(type: MessageType, decoder: MessageDecoder<*>) {
        decoderOverrides[type] = decoder
    }

    fun removeDecoder(type: MessageType) {
        decoderOverrides.remove(type)
    }

    /** Registers the body writer for [messageClass] under the logical message [type]. */
    fun <M : NetMessage> encode(
        messageClass: KClass<M>,
        type: MessageType,
        encoder: (M, BinaryWriter, EncodeContext) -> Unit,
    ) {
        encoderOverrides[messageClass] =
            Protocol.EncoderEntry(
                type,
                MessageEncoder<M> { _, message, writer, context ->
                    encoder(message, writer, context)
                },
            )
    }

    inline fun <reified M : NetMessage> encode(
        type: MessageType,
        crossinline encoder: (M, BinaryWriter, EncodeContext) -> Unit,
    ) {
        encode(M::class, type) { message, writer, context ->
            encoder(message, writer, context)
        }
    }

    fun <M : NetMessage> removeEncoder(messageClass: KClass<M>) {
        encoderOverrides.remove(messageClass)
    }

    fun build(): Protocol =
        Protocol(
            version = version,
            demoProtocol = demoProtocol,
            bitOrder = bitOrder,
            idMapping = idMapping,
            firstUserMessage = firstUserMessage,
            dynamicUserMessages = dynamicUserMessages,
            decoders = decoderOverrides.toMap(),
            encoders = encoderOverrides.toMap(),
        )
}
