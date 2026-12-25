package io.github.nanamochi.gsdem.dem.protocol.decode

import io.github.nanamochi.gsdem.dem.MalformedMessageException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcServerInfo

fun readServerInfoV27(reader: BinaryReader): LegacySvcServerInfo {
    val protocol = reader.readUInt()
    val spawnCount = reader.readUInt()
    val mapCrc = reader.readUInt()
    val extra = reader.readUInt()
    val maxClients = reader.readUByte()
    val playerNum = reader.readUByte()
    val gameType = reader.readUByte()
    val mapName = reader.readString()
    return LegacySvcServerInfo(
        protocol,
        spawnCount,
        mapCrc,
        extra,
        maxClients,
        playerNum,
        gameType,
        ByteArray(0),
        mapName,
        ByteArray(0),
    )
}

fun readServerInfoV35(reader: BinaryReader): LegacySvcServerInfo {
    val protocol = reader.readUInt()
    val spawnCount = reader.readUInt()
    val mapCrc = reader.readUInt()
    val extra = reader.readUInt()
    val maxClients = reader.readUByte()
    val playerNum = reader.readUByte()
    val gameType = reader.readUByte()
    val gameDir = reader.readString()
    val mapName = reader.readString()
    return LegacySvcServerInfo(
        protocol,
        spawnCount,
        mapCrc,
        extra,
        maxClients,
        playerNum,
        gameType,
        gameDir,
        mapName,
        ByteArray(0),
    )
}

fun readServerInfoV38(reader: BinaryReader): LegacySvcServerInfo {
    val protocol = reader.readUInt()
    val spawnCount = reader.readUInt()
    val mapCrc = reader.readUInt()
    val extra = reader.readUInt()
    val maxClients = reader.readUByte()
    val playerNum = reader.readUByte()
    val gameType = reader.readUByte()
    val gameDir = reader.readString()
    val mapName = reader.readString()
    val mapCycle = reader.readString()
    return LegacySvcServerInfo(
        protocol,
        spawnCount,
        mapCrc,
        extra,
        maxClients,
        playerNum,
        gameType,
        gameDir,
        mapName,
        mapCycle,
    )
}

fun readServerInfoV41(reader: BinaryReader): SvcServerInfo {
    val protocol = reader.readUInt().toInt()
    val spawnCount = reader.readUInt().toInt()
    val mapCrc = reader.readUInt().toInt()
    val crc = reader.readUInt()
    val crcBytes = ByteArray(4) { ((crc ushr (it * 8)) and 0xFF).toByte() }
    val maxClients = reader.readUByte()
    val playerNum = reader.readUByte()
    val gameType = reader.readUByte()
    val gameDir = reader.readString()
    val mapName = reader.readString()
    val mapCycle = reader.readString()
    return SvcServerInfo(
        protocol,
        spawnCount,
        mapCrc,
        crcBytes,
        maxClients,
        playerNum,
        gameType,
        gameDir,
        ByteArray(0),
        mapName,
        mapCycle,
    )
}

/**
 * `svc_serverinfo` for protocols 42/43 (Half-Life 1 WON era, 2000–2001). It has three `u32`, a
 * 16-byte client-DLL MD5, three bytes (maxClients, playerNum, gameType), then gameDir, mapName and
 * mapCycle strings. The layout ends after mapCycle. Protocol 45 inserts a hostname before mapName
 * and adds a trailing VAC byte.
 */
fun readServerInfoV42(reader: BinaryReader): SvcServerInfo {
    val protocol = reader.readUInt().toInt()
    val spawnCount = reader.readUInt().toInt()
    val mapCrc = reader.readUInt().toInt()
    val clientDllMd5 = reader.readBytes(16)
    val maxClients = reader.readUByte()
    val playerNum = reader.readUByte()
    val gameType = reader.readUByte()
    val gameDir = reader.readString()
    val mapName = reader.readString()
    val mapCycle = reader.readString()
    return SvcServerInfo(
        protocol,
        spawnCount,
        mapCrc,
        clientDllMd5,
        maxClients,
        playerNum,
        gameType,
        gameDir,
        ByteArray(0),
        mapName,
        mapCycle,
    )
}

fun readServerInfoV45(reader: BinaryReader): SvcServerInfo {
    val protocol = reader.readUInt().toInt()
    val spawnCount = reader.readUInt().toInt()
    val mapCrc = reader.readUInt().toInt()
    val clientDllMd5 = reader.readBytes(16)
    val maxClients = reader.readUByte()
    val playerNum = reader.readUByte()
    val gameType = reader.readUByte()
    val gameDir = reader.readString()
    val hostName = reader.readString()
    val mapName = reader.readString()
    val mapCycle = reader.readString()

    val vac2 = reader.readUByte()
    if (vac2 != 0) {
        throw MalformedMessageException("svc_serverinfo VAC2 byte $vac2 (only 0 is known)")
    }

    return SvcServerInfo(
        protocol,
        spawnCount,
        mapCrc,
        clientDllMd5,
        maxClients,
        playerNum,
        gameType,
        gameDir,
        hostName,
        mapName,
        mapCycle,
    )
}
