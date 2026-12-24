package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.SvcDirector
import io.github.nanamochi.gsdem.dem.message.SvcExec
import io.github.nanamochi.gsdem.dem.message.SvcPings
import io.github.nanamochi.gsdem.dem.message.SvcRestore
import io.github.nanamochi.gsdem.dem.message.SvcSetAngle
import io.github.nanamochi.gsdem.dem.message.SvcVoiceData

fun BinaryWriter.writeSetAngleV41(message: SvcSetAngle) {
    if (message.angles.size != 3) {
        throw MalformedMessageException("svc_setangle needs 3 angles, has ${message.angles.size}")
    }
    message.angles.forEach { writeUShort(it) }
}

fun BinaryWriter.writePingsV41(message: SvcPings) {
    for (packed in message.packed) {
        writeBit(true)
        writeBits(packed, 24)
    }
    writeBit(false)
}

fun BinaryWriter.writeRestoreV41(message: SvcRestore) {
    writeString(message.save)
    if (message.maps.size > 255) {
        throw MalformedMessageException("svc_restore maps count ${message.maps.size} exceeds 255")
    }
    writeUByte(message.maps.size)
    message.maps.forEach { writeString(it) }
}

fun BinaryWriter.writeDirectorV45(message: SvcDirector) {
    if (message.body.size > 255) {
        throw MalformedMessageException("svc_director body ${message.body.size} exceeds 255")
    }
    writeUByte(message.body.size)
    writeBytes(message.body)
}

fun BinaryWriter.writeVoiceDataV45(message: SvcVoiceData) {
    if (message.data.size > 0xFFFF) {
        throw MalformedMessageException("svc_voicedata body ${message.data.size} exceeds 65535")
    }
    writeUByte(message.slot)
    writeUShort(message.data.size)
    writeBytes(message.data)
}

fun BinaryWriter.writeExecV48(message: SvcExec) {
    if (message.kind !in 0..0xFF) {
        throw MalformedMessageException("svc_exec kind ${message.kind} is out of range")
    }
    writeUByte(message.kind)
    if (message.kind == 1) {
        val option =
            message.option ?: throw MalformedMessageException("svc_exec kind 1 needs an option")
        writeUByte(option)
    }
}
