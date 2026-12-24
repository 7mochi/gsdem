package io.github.nanamochi.gsdem.dem.protocol.encode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryWriter
import io.github.nanamochi.gsdem.dem.message.LegacySvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcServerInfo

fun BinaryWriter.writeServerInfoV27(m: LegacySvcServerInfo) {
    writeUInt(m.protocol)
    writeUInt(m.spawnCount)
    writeUInt(m.mapCrc)
    writeUInt(m.extra)
    writeUByte(m.maxClients)
    writeUByte(m.playerNum)
    writeUByte(m.gameType)
    writeString(m.mapName)
}

fun BinaryWriter.writeServerInfoV35(m: LegacySvcServerInfo) {
    writeUInt(m.protocol)
    writeUInt(m.spawnCount)
    writeUInt(m.mapCrc)
    writeUInt(m.extra)
    writeUByte(m.maxClients)
    writeUByte(m.playerNum)
    writeUByte(m.gameType)
    writeString(m.gameDir)
    writeString(m.mapName)
}

fun BinaryWriter.writeServerInfoV38(m: LegacySvcServerInfo) {
    writeUInt(m.protocol)
    writeUInt(m.spawnCount)
    writeUInt(m.mapCrc)
    writeUInt(m.extra)
    writeUByte(m.maxClients)
    writeUByte(m.playerNum)
    writeUByte(m.gameType)
    writeString(m.gameDir)
    writeString(m.mapName)
    writeString(m.mapCycle)
}

fun BinaryWriter.writeServerInfoV41(info: SvcServerInfo) {
    if (info.clientDllMd5.size != 4) {
        throw MalformedMessageException(
            "protocol 41 serverinfo needs 4-byte client DLL CRC, has ${info.clientDllMd5.size}"
        )
    }
    writeUInt(info.protocol.toLong() and 0xFFFF_FFFFL)
    writeUInt(info.spawnCount.toLong() and 0xFFFF_FFFFL)
    writeUInt(info.mapCrc.toLong() and 0xFFFF_FFFFL)
    writeBytes(info.clientDllMd5)
    writeUByte(info.maxClients)
    writeUByte(info.playerNum)
    writeUByte(info.gameType)
    writeString(info.gameDir)
    writeString(info.mapName)
    writeString(info.mapCycle)
}

/**
 * Writes `svc_serverinfo` for protocols 42/43 (Half-Life 1 WON era, 2000–2001). The layout has
 * three `u32`, a 16-byte client-DLL MD5, three bytes, then gameDir, mapName and mapCycle strings.
 */
fun BinaryWriter.writeServerInfoV42(info: SvcServerInfo) {
    writeUInt(info.protocol.toLong() and 0xFFFF_FFFFL)
    writeUInt(info.spawnCount.toLong() and 0xFFFF_FFFFL)
    writeUInt(info.mapCrc.toLong() and 0xFFFF_FFFFL)
    writeBytes(info.clientDllMd5)
    writeUByte(info.maxClients)
    writeUByte(info.playerNum)
    writeUByte(info.gameType)
    writeString(info.gameDir)
    writeString(info.mapName)
    writeString(info.mapCycle)
}

fun BinaryWriter.writeServerInfoV45(info: SvcServerInfo) {
    writeUInt(info.protocol.toLong() and 0xFFFF_FFFFL)
    writeUInt(info.spawnCount.toLong() and 0xFFFF_FFFFL)
    writeUInt(info.mapCrc.toLong() and 0xFFFF_FFFFL)
    writeBytes(info.clientDllMd5)
    writeUByte(info.maxClients)
    writeUByte(info.playerNum)
    writeUByte(info.gameType)
    writeString(info.gameDir)
    writeString(info.hostName)
    writeString(info.mapName)
    writeString(info.mapCycle)
    writeUByte(0)
}
