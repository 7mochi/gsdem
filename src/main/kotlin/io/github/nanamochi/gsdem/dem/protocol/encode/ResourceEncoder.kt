package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.types.Resource

fun BinaryWriter.writeResources(
    resources: List<Resource>,
    consistency: List<Pair<Boolean, Int>>?,
) {
    if (resources.size > 0xFFF) {
        throw MalformedMessageException("resource count ${resources.size} exceeds 4095")
    }
    writeBits(resources.size.toLong(), 12)

    for ((kind, name, index, downloadSize, flags, md51, reserved) in resources) {
        writeBits(kind.id.toLong() and 0xFL, 4)
        writeBitString(name)
        writeBits(index.toLong() and 0xFFFL, 12)
        writeBits(downloadSize and 0xFF_FFFFL, 24)
        writeBits(flags.toLong() and 0x7L, 3)

        if (flags and 4 != 0) {
            val md5 = md51 ?: kotlinx.io.bytestring.ByteString(ByteArray(16))
            if (md5.size != 16) {
                throw MalformedMessageException("resource md5 is ${md5.size} bytes")
            }
            writeBitBytes(md5.toByteArray())
        }
        if (reserved != null) {
            if (reserved.size != 32) {
                throw MalformedMessageException("resource reserved is ${reserved.size} bytes")
            }
            writeBit(true)
            writeBitBytes(reserved.toByteArray())
        } else {
            writeBit(false)
        }
    }

    if (consistency != null) {
        writeBit(true)
        for ((short, value) in consistency) {
            writeBit(true)
            writeBit(short)
            writeBits(value.toLong(), if (short) 5 else 10)
        }
        writeBit(false)
    } else {
        writeBit(false)
    }
}
