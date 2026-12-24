package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.SvcSound

fun BinaryWriter.writeSound(sound: SvcSound) {
    writeBits(sound.flags.toLong(), 9)
    if (sound.flags and 1 != 0) writeBits((sound.volume ?: 0).toLong(), 8)
    if (sound.flags and 2 != 0) writeBits((sound.attenuation ?: 0).toLong(), 8)

    writeBits(sound.channel.toLong(), 3)
    writeBits(sound.entity.toLong(), 11)
    writeBits(sound.soundIndex.toLong(), if (sound.flags and 4 != 0) 16 else 8)

    if (sound.origin.size != 3) {
        throw MalformedMessageException("svc_sound needs 3 origins, has ${sound.origin.size}")
    }
    for (origin in sound.origin) writeBit(origin != null)
    for (origin in sound.origin) {
        if (origin != null) writeBitCoord(origin)
    }

    if (sound.flags and 8 != 0) writeBits((sound.pitch ?: 0).toLong(), 8)
}
