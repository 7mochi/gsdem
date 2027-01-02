package io.github.nanamochi.gsdem.simulation.state

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.dem.message.LegacySvcClientData
import io.github.nanamochi.gsdem.dem.message.LegacySvcDeltaPacketEntities
import io.github.nanamochi.gsdem.dem.message.LegacySvcPacketEntities
import io.github.nanamochi.gsdem.dem.message.LegacySvcResourceList
import io.github.nanamochi.gsdem.dem.message.LegacySvcServerInfo
import io.github.nanamochi.gsdem.dem.message.LegacySvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.LegacySvcUpdateFrags
import io.github.nanamochi.gsdem.dem.message.LegacySvcUpdateName
import io.github.nanamochi.gsdem.dem.message.SvcClientData
import io.github.nanamochi.gsdem.dem.message.SvcDecalName
import io.github.nanamochi.gsdem.dem.message.SvcDeltaDescription
import io.github.nanamochi.gsdem.dem.message.SvcDeltaPacketEntities
import io.github.nanamochi.gsdem.dem.message.SvcEvent
import io.github.nanamochi.gsdem.dem.message.SvcEventReliable
import io.github.nanamochi.gsdem.dem.message.SvcHltv
import io.github.nanamochi.gsdem.dem.message.SvcNewUserMsg
import io.github.nanamochi.gsdem.dem.message.SvcPacketEntities
import io.github.nanamochi.gsdem.dem.message.SvcPings
import io.github.nanamochi.gsdem.dem.message.SvcPrint
import io.github.nanamochi.gsdem.dem.message.SvcResourceList
import io.github.nanamochi.gsdem.dem.message.SvcServerInfo
import io.github.nanamochi.gsdem.dem.message.SvcSpawnBaseline
import io.github.nanamochi.gsdem.dem.message.SvcTempEntity
import io.github.nanamochi.gsdem.dem.message.SvcTime
import io.github.nanamochi.gsdem.dem.message.SvcUpdateUserInfo
import io.github.nanamochi.gsdem.dem.message.UserMessage
import io.github.nanamochi.gsdem.dem.message.types.Delta
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema
import io.github.nanamochi.gsdem.dem.message.types.DeltaUpdate
import io.github.nanamochi.gsdem.dem.message.types.DemoState
import io.github.nanamochi.gsdem.dem.message.types.EntityPacket
import io.github.nanamochi.gsdem.dem.message.types.EntityUpdate
import io.github.nanamochi.gsdem.dem.message.types.EventEntry
import io.github.nanamochi.gsdem.dem.message.types.LegacySchemaTable
import io.github.nanamochi.gsdem.dem.message.types.ParsedMessage
import io.github.nanamochi.gsdem.dem.message.types.Resource
import io.github.nanamochi.gsdem.dem.message.types.ResourceType
import io.github.nanamochi.gsdem.dem.message.types.UserMessageDef
import io.github.nanamochi.gsdem.dem.message.types.metaSchema
import io.github.nanamochi.gsdem.dem.protocol.Protocol
import io.github.nanamochi.gsdem.dem.protocol.Protocols
import java.util.Collections
import java.util.IdentityHashMap
import java.util.TreeMap
import kotlin.math.abs
import kotlinx.io.bytestring.decodeToString

private const val LEGACY_NETWORK_HEADER = 8
private const val MAX_HISTORY = 256
private const val MAX_FEED = 64
private const val HUD_PRINTTALK = 3
private const val HUD_TEXTMESSAGE_KIND = 29
private const val TEXT_MESSAGE_LISTED = 16
private const val AG_TIMER_SHOWN = 5f
private const val AG_NEXT_MAP_SHOWN = 10f
private const val AG_VOTE_SHOWN = 4f
private const val AG_SETTINGS_SHOWN = 10f
private const val AG_COUNTDOWN_SHOWN = 5f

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
    private val clientHistory = ArrayList<ClientEntry>()
    private val playerMap = TreeMap<Int, PlayerInfo>()
    private val eventNames = HashMap<Int, String>()
    private val modelPaths = HashMap<Int, String>()
    private val decalPaths = HashMap<Int, String>()
    private val chatLines = ArrayList<ChatMessage>()
    private val kills = ArrayList<KillNotice>()
    private val events = ArrayList<GameEvent>()
    private var scores = Scores()
    private var textMessagesState = TextMessages()
    private var frameTime: Float = 0f

    var status: Status = Status()
        private set

    var agHud: AgHud = AgHud()
        private set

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

    val spectatorEntities: Set<Int>
        get() = scores.spectatorEntities()

    val chat: List<ChatMessage>
        get() = chatLines.toList()

    val killFeed: List<KillNotice>
        get() = kills.toList()

    val gameEvents: List<GameEvent>
        get() = events.toList()

    val scoreRows: List<ScoreRow>
        get() = scores.rows(::playerForEntity)

    val scoreboard: ScoreboardState
        get() = scores.scoreboard(::playerForEntity, (playerNum + 1) and 0xFF)

    val textMessages: TextMessages
        get() = textMessagesState

    fun latestSnapshot(): Snapshot? = history.lastOrNull()

    internal fun snapshots(): List<Snapshot> = history

    internal fun retainedBytes(): Long {
        val states = identitySet<EntityState>()
        val entries = identitySet<Delta.Entry>()
        val deltas = identitySet<Delta>()
        var bytes = 256L

        fun addDelta(delta: Delta) {
            if (!deltas.add(delta)) return
            bytes += 32L + delta.entries.size * 8L
            for (entry in delta.entries) {
                if (entries.add(entry)) bytes += 40L
            }
        }

        for (snapshot in history) {
            bytes += 48L + snapshot.entities.size * 8L
            for (entity in snapshot.entities) {
                if (!states.add(entity)) continue
                bytes += 48L + entity.fields.entries.size * 8L
                for (entry in entity.fields.entries) {
                    if (entries.add(entry)) bytes += 40L
                }
            }
        }

        for ([_, client, weapons] in clientHistory) {
            bytes += 48L + weapons.size * 8L
            addDelta(client)
            for (weapon in weapons) {
                if (weapon != null) addDelta(weapon)
            }
        }

        bytes +=
            (schemas.size +
                eventNames.size +
                modelPaths.size +
                decalPaths.size +
                playerMap.size +
                baselines.size +
                instanced.size) * 24L
        bytes += (chatLines.size + kills.size + events.size) * 48L
        bytes += userMessages.count { it != null } * 24L

        return bytes
    }

    internal fun modelNames(): Map<Int, String> = modelPaths

    internal fun decalNames(): Map<Int, String> = decalPaths

    internal fun eventName(index: Int): String? = eventNames[index]

    fun networkFrame(
        sequence: Long,
        payload: ByteArray,
        ordinal: Long = 0L,
        time: Float = 0f,
        onMessage: (ParsedMessage) -> Unit,
    ) {
        frameTime = time
        decodePayload(sequence, payload, ordinal, onMessage)
    }

    /** Decodes a demo protocol 4 payload after the 8-byte engine header. */
    fun legacyNetworkFrame(
        payload: ByteArray,
        ordinal: Long = 0L,
        time: Float = 0f,
        onMessage: (ParsedMessage) -> Unit,
    ) {
        frameTime = time
        require(payload.size >= LEGACY_NETWORK_HEADER) {
            "legacy network payload has ${payload.size} bytes, needs $LEGACY_NETWORK_HEADER"
        }

        var sequence = 0L
        for (index in 4 until 8) {
            sequence = sequence or ((payload[index].toLong() and 0xFFL) shl ((index - 4) * 8))
        }

        decodePayload(
            sequence,
            payload.copyOfRange(LEGACY_NETWORK_HEADER, payload.size),
            ordinal,
            onMessage,
        )
    }

    internal fun copy(): NetworkDecoder {
        val copy = NetworkDecoder(protocol)
        copy.schemas.clear()
        copy.schemas.putAll(schemas)
        copy.userMessages.clear()
        copy.userMessages.addAll(userMessages)
        copy.baselines = baselines.toMap()
        copy.instanced = instanced.toList()
        copy.history.clear()
        copy.history.addAll(history)
        copy.clientHistory.clear()
        copy.clientHistory.addAll(clientHistory)
        copy.playerMap.clear()
        copy.playerMap.putAll(playerMap)
        copy.eventNames.clear()
        copy.eventNames.putAll(eventNames)
        copy.modelPaths.clear()
        copy.modelPaths.putAll(modelPaths)
        copy.decalPaths.clear()
        copy.decalPaths.putAll(decalPaths)
        copy.chatLines.clear()
        copy.chatLines.addAll(chatLines)
        copy.kills.clear()
        copy.kills.addAll(kills)
        copy.events.clear()
        copy.events.addAll(events)
        copy.scores = scores.copy()
        copy.textMessagesState = textMessagesState
        copy.agHud = agHud
        copy.status = status
        copy.maxClients = maxClients
        copy.playerNum = playerNum
        copy.hltv = hltv
        copy.timeBits = timeBits
        copy.segment = segment

        return copy
    }

    private fun decodePayload(
        sequence: Long,
        payload: ByteArray,
        ordinal: Long,
        onMessage: (ParsedMessage) -> Unit,
    ) {
        val reader = BinaryReader(payload, bitOrder = protocol.bitOrder)
        var messageOrdinal = 0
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

            apply(parsed, sequence, ordinal, messageOrdinal)
            onMessage(parsed)
            messageOrdinal++
        }
    }

    private fun schema(name: String): DeltaSchema? =
        schemas[name]
            ?: if (protocol.version in 27..40) {
                LegacySchemaTable.schema(protocol.version, name)
            } else {
                null
            }

    private fun apply(
        parsed: ParsedMessage,
        sequence: Long,
        ordinal: Long,
        messageOrdinal: Int,
    ) {
        when (val message = parsed.message) {
            is SvcTime -> timeBits = message.bits
            is SvcServerInfo -> {
                Protocols.select(protocol.demoProtocol, message.protocol)
                resetSession(message.maxClients, message.playerNum)
                scores.setServerName(message.hostName.decodeToString())
            }
            is LegacySvcServerInfo -> resetSession(message.maxClients, message.playerNum)
            is SvcPings -> scores.applyPings(message.packed)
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
            is SvcResourceList -> updateResourceList(message.resources)
            is LegacySvcResourceList -> updateResourceList(message.resources)
            is SvcDecalName -> decalPaths[message.index] = message.name.decodeToString()
            is SvcEvent ->
                for (entry in message.entries) {
                    applyEvent(entry, ordinal, messageOrdinal)
                }
            is SvcEventReliable ->
                applyEvent(
                    message.index,
                    message.args,
                    message.delay?.toFloat()?.div(100f),
                    null,
                    ordinal,
                    messageOrdinal,
                    EventSource.SvcReliable,
                )
            is SvcPrint -> addChat(null, message.text.decodeToString())
            is SvcTempEntity ->
                if (message.kind == HUD_TEXTMESSAGE_KIND) {
                    applyHudTextMessage(message.body.toByteArray(), frameTime)
                }
            is SvcClientData -> applyClientData(sequence, message)
            is LegacySvcClientData -> applyLegacyClientData(message)
            is SvcUpdateUserInfo -> updateUserInfo(message)
            is LegacySvcUpdateName -> updateLegacyName(message)
            is LegacySvcUpdateFrags -> updateLegacyFrags(message)
            is UserMessage -> applyUserMessage(message)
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
        clientHistory.clear()
        playerMap.clear()
        eventNames.clear()
        modelPaths.clear()
        decalPaths.clear()
        chatLines.clear()
        kills.clear()
        events.clear()
        scores.reset()
        textMessagesState = TextMessages()
        agHud = AgHud()
        status = Status()
    }

    private fun applyBaseline(message: SvcSpawnBaseline) {
        val map = HashMap<Int, Delta>()
        for ((val number, val schema, val delta) in message.entities) {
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
        val nameBytes = info.userinfoValue("name".encodeToByteArray())
        if (nameBytes == null) {
            playerMap.remove(message.slot)
            return
        }

        val hash = message.hash.toByteArray()
        val zeroHash = hash.isNotEmpty() && hash.all { it == 0.toByte() }
        val hltv = info.userinfoValue("*hltv".encodeToByteArray()) != null
        val bot = zeroHash || info.userinfoValue("*bot".encodeToByteArray()) != null

        val previous = playerMap[message.slot]
        val steamId =
            if (hltv) {
                null
            } else {
                info.userinfoString("*sid")?.let(::parseSteamId) ?: previous?.steamId
            }
        playerMap[message.slot] =
            PlayerInfo(
                message.slot,
                message.userId,
                nameBytes.decodeToString(),
                bot,
                previous?.frags ?: 0,
                previous?.deaths ?: 0,
                info.userinfoString("team") ?: previous?.team,
                previous?.teamNumber ?: 0,
                info.userinfoString("model") ?: previous?.model,
                info.userinfoInt("topcolor") ?: previous?.topColor,
                info.userinfoInt("bottomcolor") ?: previous?.bottomColor,
                steamId,
                hltv,
            )
    }

    private fun updateLegacyName(message: LegacySvcUpdateName) {
        val slot = message.slot and 0x7F
        val previous = playerMap[slot]
        playerMap[slot] =
            previous?.copy(name = message.name.decodeToString())
                ?: PlayerInfo(slot, 0, message.name.decodeToString(), false)
    }

    private fun updateLegacyFrags(message: LegacySvcUpdateFrags) {
        val previous = playerMap[message.slot]
        val player =
            previous?.copy(frags = message.frags)
                ?: PlayerInfo(message.slot, 0, "", false, message.frags)
        playerMap[message.slot] = player
    }

    private fun applyClientData(sequence: Long, message: SvcClientData) {
        val update = message.client ?: return
        val schema =
            schema("clientdata_t") ?: throw IllegalArgumentException("missing clientdata_t schema")
        val from = message.deltaFrom
        val base =
            if (from != null) {
                clientHistory.lastOrNull { (it.sequence and 0xFFL) == (from.toLong() and 0xFFL) }
            } else {
                null
            }
        val client = (base?.client ?: Delta()).applyUpdate(schema, update)
        val weapons = (base?.weapons ?: List(64) { null }).toMutableList()
        if (message.weapons.isNotEmpty()) {
            val weaponSchema =
                schema("weapon_data_t")
                    ?: throw IllegalArgumentException("missing weapon_data_t schema")
            for ([slot, delta] in message.weapons) {
                if (slot !in weapons.indices) {
                    throw IllegalArgumentException("weapon slot $slot out of range")
                }
                weapons[slot] = (weapons[slot] ?: Delta()).applyUpdate(weaponSchema, delta)
            }
        }
        if (clientHistory.size == MAX_HISTORY) clientHistory.removeAt(0)
        clientHistory.add(ClientEntry(sequence, client, weapons.toList()))

        status =
            status.copy(
                health = client.clientValue(schema, "health")?.toInt() ?: status.health,
                weapons = client.clientValue(schema, "weapons") ?: status.weapons,
                weaponId = client.clientValue(schema, "m_iId")?.toInt() ?: status.weaponId,
                viewModel = client.clientValue(schema, "viewmodel")?.toInt() ?: status.viewModel,
                ammo =
                    Ammo(
                        shells =
                            client.clientValue(schema, "ammo_shells")?.toInt()
                                ?: status.ammo.shells,
                        bullets =
                            client.clientValue(schema, "ammo_nails")?.toInt()
                                ?: status.ammo.bullets,
                        cells =
                            client.clientValue(schema, "ammo_cells")?.toInt() ?: status.ammo.cells,
                        rockets =
                            client.clientValue(schema, "ammo_rockets")?.toInt()
                                ?: status.ammo.rockets,
                    ),
            )
    }

    private fun applyLegacyClientData(message: LegacySvcClientData) {
        (val weapons, val viewmodel, val health) = message.state ?: return
        status =
            status.copy(
                health = health,
                weapons = weapons ?: status.weapons,
                viewModel = viewmodel,
            )
    }

    private fun applyUserMessage(message: UserMessage) {
        val name = userMessages.getOrNull(message.id)?.nameLossy() ?: return
        val body = message.data.toByteArray()
        val time = frameTime
        when (name) {
            "Health" -> {
                if (body.isNotEmpty()) {
                    status = status.copy(health = body[0].toInt() and 0xFF)
                }
            }
            "Battery" -> {
                if (body.size >= 2) {
                    status = status.copy(armor = body.shortAt(0))
                }
            }
            "ScoreInfo" -> applyScoreInfo(body)
            "TeamInfo" -> applyTeamInfo(body)
            "WeaponList" -> applyWeaponList(body)
            "CurWeapon" -> applyCurWeapon(body)
            "AmmoX" -> applyAmmoX(body)
            "TeamScore" -> applyTeamScore(body)
            "Spectator" -> applySpectator(body)
            "GameMode" -> applyGameMode(body)
            "DeathMsg" -> applyDeathMsg(time, body)
            "SayText" -> applySayText(time, body)
            "TextMsg" -> applyTextMsg(body, time)
            "HudText" -> {
                val name = body.cString()
                if (name.isNotEmpty()) applyHudTitle(name, time)
            }
            "Countdown" -> applyAgHudCountdown(body, time)
            "Timer" -> applyAgHudTimer(body, time)
            "SuddenDeath" -> applyAgHudSuddenDeath(body)
            "Nextmap" -> applyAgHudNextMap(body, time)
            "Timeout" -> applyAgHudTimeout(body)
            "Vote" -> applyAgHudVote(body, time)
            "Settings" -> applyAgHudSettings(body, time)
            else -> Unit
        }
    }

    private fun applyScoreInfo(body: ByteArray) {
        if (body.size < 5) return
        val entity = body[0].toInt() and 0xFF
        if (entity == 0) return
        val slot = entity - 1
        val frags = body.shortAt(1)
        val deaths = body.shortAt(3)
        val teamNumber =
            if (body.size >= 9) {
                body.shortAt(7).coerceIn(0, 255)
            } else {
                scores.teamNumber(entity) ?: 0
            }
        scores.setScore(entity, frags, deaths, teamNumber)
        val previous = playerMap[slot]
        playerMap[slot] =
            previous?.copy(frags = frags, deaths = deaths, teamNumber = teamNumber)
                ?: PlayerInfo(slot, 0, "", false, frags, deaths, teamNumber = teamNumber)
    }

    private fun applyTeamInfo(body: ByteArray) {
        if (body.size < 2) return
        val entity = body[0].toInt() and 0xFF
        if (entity == 0) return
        val slot = entity - 1
        val teamBytes = body.copyOfRange(1, body.size)
        val end = teamBytes.indexOf(0)
        val team = String(teamBytes, 0, if (end >= 0) end else teamBytes.size, Charsets.ISO_8859_1)
        val previous = playerMap[slot]
        playerMap[slot] = previous?.copy(team = team) ?: PlayerInfo(slot, 0, "", false, team = team)
    }

    private fun applyWeaponList(body: ByteArray) {
        val end = body.indexOf(0)
        if (end < 0) return
        val rest = body.copyOfRange(end + 1, body.size)
        if (rest.size < 7) return
        val entry =
            WeaponListEntry(
                name = body.decodeToString(0, end),
                ammoType = rest[0].toInt(),
                ammo2Type = rest[2].toInt(),
                maxAmmo = rest[1].toInt() and 0xFF,
                maxAmmo2 = rest[3].toInt() and 0xFF,
                slot = rest[4].toInt() and 0xFF,
                position = rest[5].toInt() and 0xFF,
                flags = if (rest.size > 7) rest[7].toInt() and 0xFF else 0,
            )
        val id = rest[6].toInt() and 0xFF
        status = status.copy(weaponList = status.weaponList + (id to entry))
    }

    private fun applyCurWeapon(body: ByteArray) {
        if (body.size < 3) return
        val active = body[0].toInt() and 0xFF
        val id = body[1].toInt()
        val rawClip = body[2].toInt()
        if (id < 1) {
            status = status.copy(weaponId = 0, weapon = null, clip = null)
            return
        }
        val clip =
            if (rawClip < -1) {
                if (rawClip == Byte.MIN_VALUE.toInt()) 127 else abs(rawClip)
            } else {
                rawClip
            }
        if (active == 0) return
        status =
            status.copy(
                weaponId = id,
                weapon = status.weaponList[id]?.name,
                clip = clip,
            )
    }

    private fun applyAmmoX(body: ByteArray) {
        if (body.size < 2) return
        val kind = body[0].toInt() and 0xFF
        val count = abs(body[1].toInt())
        status = status.copy(ammoByType = status.ammoByType + (kind to count))
    }

    private fun applyTeamScore(body: ByteArray) {
        val end = body.indexOf(0)
        if (end < 0 || body.size < end + 5) return
        scores.setTeamScore(
            body.decodeToString(0, end),
            body.shortAt(end + 1),
            body.shortAt(end + 3),
        )
    }

    private fun applySpectator(body: ByteArray) {
        if (body.size < 2) return
        val entity = body[0].toInt() and 0xFF
        if (entity == 0) return
        scores.setSpectator(entity, body[1].toInt() != 0)
    }

    private fun applyGameMode(body: ByteArray) {
        if (body.isEmpty()) return
        scores.setTeamPlay(body[0].toInt() != 0)
    }

    private fun applyDeathMsg(time: Float, body: ByteArray) {
        if (body.size < 2) return
        val killerEntity = body[0].toInt() and 0xFF
        val victimEntity = body[1].toInt() and 0xFF
        val rest = body.copyOfRange(2, body.size)
        val end = rest.indexOf(0)
        val weapon = rest.decodeToString(0, if (end >= 0) end else rest.size)
        val suicide = killerEntity == 0 || killerEntity == victimEntity
        addKill(
            KillNotice(
                time = time,
                killer = if (suicide) null else playerForEntity(killerEntity),
                victim = playerForEntity(victimEntity),
                weapon = weapon,
                teamKill = weapon == "teammate",
                suicide = suicide,
            ),
        )
    }

    private fun applySayText(time: Float, body: ByteArray) {
        if (body.isEmpty()) return
        val entity = body[0].toInt() and 0xFF
        val rest = body.copyOfRange(1, body.size)
        val end = rest.indexOf(0)
        val line = rest.decodeToString(0, if (end >= 0) end else rest.size)
        val named = rest.isNotEmpty() && rest[0] == 2.toByte()
        val text = cleanText(line)
        addChat(if (named) playerForEntity(entity) else null, text, time)
    }

    private fun applyTextMsg(
        body: ByteArray,
        time: Float,
    ) {
        if (body.isEmpty()) return
        val destination = body[0].toInt() and 0xFF
        val strings = ArrayList<String>(5)
        var at = 1
        while (strings.size < 5 && at <= body.size) {
            var end = at
            while (end < body.size && body[end].toInt() != 0) end++
            strings.add(body.decodeToString(at, end))
            at = end + 1
        }
        val text = formatText(strings.firstOrNull().orEmpty(), strings.drop(1))
        if (destination == HUD_PRINTTALK) addChat(null, cleanText(text), time)
    }

    private fun formatText(
        template: String,
        parameters: List<String>,
    ): String {
        if (parameters.isEmpty()) return template
        val out = StringBuilder(template.length)
        var parameter = 0
        var index = 0
        while (index < template.length) {
            if (template[index] == '%' && index + 1 < template.length) {
                when (template[index + 1]) {
                    's' -> {
                        out.append(parameters.getOrElse(parameter++) { "" })
                        index += 2
                        continue
                    }
                    '%' -> {
                        out.append('%')
                        index += 2
                        continue
                    }
                }
            }
            out.append(template[index])
            index++
        }
        return out.toString()
    }

    private fun updateResourceList(resources: List<Resource>) {
        for ((val type, val name, val index) in resources) {
            when (type) {
                ResourceType.EventScript -> eventNames[index] = name.decodeToString()
                ResourceType.Model -> modelPaths[index] = name.decodeToString()
                ResourceType.Decal -> decalPaths[index] = name.decodeToString()
                else -> Unit
            }
        }
    }

    private fun applyEvent(
        entry: EventEntry,
        ordinal: Long,
        messageOrdinal: Int,
    ) {
        applyEvent(
            entry.index,
            entry.args,
            entry.fireTime?.toFloat()?.div(100f),
            entry.packetIndex,
            ordinal,
            messageOrdinal,
            EventSource.Svc,
        )
    }

    private fun applyEvent(
        index: Int,
        update: DeltaUpdate?,
        delay: Float?,
        packetIndex: Int? = null,
        ordinal: Long = 0L,
        messageOrdinal: Int? = null,
        source: EventSource = EventSource.Demo,
    ) {
        val schema = schema("event_t")
        val raw =
            if (schema != null && update != null) {
                Delta().applyUpdate(schema, update).eventArgs(schema)
            } else {
                EventArgs()
            }
        val actor = packetIndex?.let { latestSnapshot()?.entities?.getOrNull(it)?.number }
        val args = if (actor != null) raw.copy(entity = actor) else raw
        addEvent(
            GameEvent(
                Float.fromBits(timeBits),
                index,
                eventNames[index],
                args,
                delay,
                ordinal = ordinal,
                source = source,
                messageOrdinal = messageOrdinal,
            ),
        )
    }

    private fun applyHudTitle(
        name: String,
        time: Float,
    ) {
        val state = textMessagesState
        val liveChannels =
            state.channels.map { slot ->
                if (slot != null && isOver(slot.message, slot.start, time)) null else slot
            }
        val liveTitled = state.titled.filterNot { [message, start] -> isOver(message, start, time) }
        if (listedCount(liveChannels, liveTitled) >= TEXT_MESSAGE_LISTED) {
            textMessagesState = state.copy(channels = liveChannels, titled = liveTitled)
            return
        }

        val message = customTitle(name)
        if (liveTitled.isNotEmpty()) {
            val old = liveTitled.first()
            val updated =
                liveTitled.toMutableList().also {
                    it[0] = old.copy(message = old.message.copy(text = message.text))
                }
            textMessagesState = state.copy(channels = liveChannels, titled = updated)
            return
        }

        val listed = liveChannels.filterNotNull().map { it.message } + liveTitled.map { it.message }
        if (listed.any { it.text == message.text }) {
            textMessagesState = state.copy(channels = liveChannels, titled = liveTitled)
            return
        }

        val clearedChannels = liveChannels.map { slot ->
            if (slot != null && samePlace(slot.message, message)) null else slot
        }
        val clearedTitled = liveTitled.filterNot { samePlace(it.message, message) }
        textMessagesState =
            state.copy(
                channels = clearedChannels,
                titled = clearedTitled + TextMessageSlot(message, time),
            )
    }

    private fun applyAgHudCountdown(
        body: ByteArray,
        time: Float,
    ) {
        val seconds = body.getOrNull(0)?.toInt() ?: return
        val spoken = body.getOrNull(1)?.toInt() ?: return

        if (seconds < 0) {
            agHud = agHud.copy(countdown = null, countdownUntil = null)
            return
        }

        val [first, rest] = body.stringAt(2)
        val [second, _] = body.stringAt(rest)
        val until =
            if (seconds in 0..10 && spoken != 0) time + AG_COUNTDOWN_SHOWN else agHud.countdownUntil

        agHud =
            agHud.copy(
                countdown = Countdown(seconds, listOf(first, second)),
                countdownUntil = until,
            )
    }

    private fun applyAgHudTimer(
        body: ByteArray,
        time: Float,
    ) {
        val total = body.intLe(0)
        val passed = body.intLe(4)
        if (total == null || passed == null) return

        val shown = if (total == 0) passed.toLong() else total.toLong() - passed

        agHud = agHud.copy(timer = shown, timerUntil = time + AG_TIMER_SHOWN)
    }

    private fun applyAgHudSuddenDeath(body: ByteArray) {
        agHud = agHud.copy(suddenDeath = body.getOrNull(0)?.toInt()?.let { it != 0 } == true)
    }

    private fun applyAgHudNextMap(
        body: ByteArray,
        time: Float,
    ) {
        agHud =
            agHud.copy(
                nextMap = body.stringAt(0).first,
                nextMapUntil = time + AG_NEXT_MAP_SHOWN,
            )
    }

    private fun applyAgHudTimeout(body: ByteArray) {
        val status = body.getOrNull(0)?.toInt()?.and(0xFF)
        val seconds = body.getOrNull(1)?.toInt()?.and(0xFF)
        val timeout =
            when (status) {
                1 -> seconds?.let { Timeout.Stopping(it) }
                3 -> seconds?.let { Timeout.Starting(it) }
                else -> null
            }
        agHud = agHud.copy(timeout = timeout)
    }

    private fun applyAgHudVote(
        body: ByteArray,
        time: Float,
    ) {
        val status = body.getOrNull(0)?.toInt()?.and(0xFF) ?: return
        val yes = body.getOrNull(1)?.toInt()?.and(0xFF) ?: return
        val no = body.getOrNull(2)?.toInt()?.and(0xFF) ?: return
        val undecided = body.getOrNull(3)?.toInt()?.and(0xFF) ?: return
        val [subject, afterSubject] = body.stringAt(4)
        val [value, afterValue] = body.stringAt(afterSubject)
        val [calledBy, _] = body.stringAt(afterValue)
        val voteStatus =
            when (status) {
                1 -> VoteStatus.Open(yes, no, undecided)
                2 -> VoteStatus.Accepted
                3 -> VoteStatus.Denied
                else -> {
                    agHud = agHud.copy(vote = null, voteUntil = null)
                    return
                }
            }
        agHud =
            agHud.copy(
                vote = Vote(voteStatus, subject, value, calledBy),
                voteUntil = time + AG_VOTE_SHOWN,
            )
    }

    private fun applyAgHudSettings(
        body: ByteArray,
        time: Float,
    ) {
        if (body.isEmpty()) return
        val [mode, afterMode] = body.stringAt(1)
        if (afterMode + 4 > body.size) return
        val timeLimit = body[afterMode].toInt()
        val fragLimit = body[afterMode + 1].toInt()
        val friendlyFire = body[afterMode + 2].toInt() != 0
        val weaponStay = body[afterMode + 3].toInt() != 0
        val [version, afterVersion] = body.stringAt(afterMode + 4)
        val [wallgauss, afterWallgauss] = body.stringAt(afterVersion)
        val [headshot, afterHeadshot] = body.stringAt(afterWallgauss)
        val [blastRadius, _] = body.stringAt(afterHeadshot)
        val settings =
            ServerSettings(
                matchOn = body[0].toInt() != 0,
                mode = mode,
                timeLimit = timeLimit,
                fragLimit = fragLimit,
                friendlyFire = friendlyFire,
                weaponStay = weaponStay,
                version = version,
                wallgauss = unusual(wallgauss, "1"),
                headshot = unusual(headshot, "3"),
                blastRadius = unusual(blastRadius, "1"),
            )
        agHud =
            agHud.copy(
                settings = settings,
                settingsUntil = time + AG_SETTINGS_SHOWN,
            )
    }

    private fun applyHudTextMessage(
        body: ByteArray,
        time: Float,
    ) {
        val [explicitChannel, message] = parseTextMessage(body) ?: return
        val channels = textMessagesState.channels
        val automatic = explicitChannel == 0 || explicitChannel >= channels.size
        val channel = if (automatic) textMessagesState.nextChannel else explicitChannel
        val next =
            if (automatic) (textMessagesState.nextChannel + 1) % channels.size
            else textMessagesState.nextChannel
        val old = channels.getOrNull(channel)
        val start =
            old?.takeIf { [message, slotStart] -> time <= slotStart + message.duration }?.start
                ?: time
        val updatedChannels = channels.toMutableList()
        for (index in updatedChannels.indices) {
            val slot = updatedChannels[index]
            if (index != channel && slot != null && samePlace(slot.message, message)) {
                updatedChannels[index] = null
            }
        }
        val updatedTitled = textMessagesState.titled.filterNot { samePlace(it.message, message) }
        updatedChannels[channel] = TextMessageSlot(message, start)
        textMessagesState =
            textMessagesState.copy(
                channels = updatedChannels,
                nextChannel = next,
                titled = updatedTitled,
            )
    }

    private fun addChat(sender: PlayerInfo?, text: String, time: Float = frameTime) {
        if (text.isEmpty()) return
        chatLines.addBounded(ChatMessage(time, sender, text))
    }

    private fun addKill(kill: KillNotice) {
        kills.addBounded(kill)
    }

    private fun addEvent(event: GameEvent) {
        events.addBounded(event)
    }

    private fun playerForEntity(entity: Int): PlayerInfo? =
        if (entity <= 0) null else playerMap[entity - 1]

    private fun cleanText(text: String): String =
        text.trimStart { it.code <= 0x1F || it.code == 0x7F }.trimEnd { it.isWhitespace() }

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
                                "entity offset ${update.offset} past ${out.size} entities",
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
                "entity packet declares ${packet.declaredCount} entities, got ${out.size}",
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
                "entity packet declares ${packet.declaredCount} entities, got ${out.size}",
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
                "entities out of order: ${previous.number} then ${state.number}",
            )
        }

        out.add(state)
    }

    private fun addSnapshot(sequence: Long, entities: List<EntityState>, inferred: Boolean) {
        if (history.size == MAX_HISTORY) history.removeAt(0)
        history.add(Snapshot(sequence, timeBits, entities.toList(), inferred))
    }
}

private fun <T> ArrayList<T>.addBounded(value: T) {
    if (size == MAX_FEED) removeAt(0)
    add(value)
}

private data class ClientEntry(
    val sequence: Long,
    val client: Delta,
    val weapons: List<Delta?>,
)

private data class ParsedTextMessage(
    val channel: Int,
    val message: TextMessage,
)

private fun <T : Any> identitySet(): MutableSet<T> =
    Collections.newSetFromMap(IdentityHashMap<T, Boolean>())

private fun ByteArray.userinfoString(key: String): String? =
    userinfoValue(key.encodeToByteArray())?.decodeToString()?.takeIf { it.isNotEmpty() }

private fun ByteArray.userinfoInt(key: String): Int? =
    userinfoValue(key.encodeToByteArray())?.decodeToString()?.trim()?.toIntOrNull()

private fun ByteArray.shortAt(offset: Int): Int =
    ((this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8))
        .toShort()
        .toInt()

private fun ByteArray.cString(): String {
    var end = 0
    while (end < size && this[end].toInt() != 0) end++

    return decodeToString(0, end)
}

private fun ByteArray.stringAt(offset: Int): Pair<String, Int> {
    val start = offset.coerceAtLeast(0)
    var end = start
    while (end < size && this[end].toInt() != 0) end++
    val text = if (start > size) "" else decodeToString(start, end)
    return text to (if (end < size) end + 1 else end)
}

private fun ByteArray.intLe(offset: Int): Int? {
    if (offset < 0 || offset + 3 >= size) return null
    return (this[offset].toInt() and 0xFF) or
        ((this[offset + 1].toInt() and 0xFF) shl 8) or
        ((this[offset + 2].toInt() and 0xFF) shl 16) or
        ((this[offset + 3].toInt() and 0xFF) shl 24)
}

private fun unusual(
    multiplier: String,
    usual: String,
): String? = if (multiplier.isNotEmpty() && multiplier != usual) multiplier else null

private fun isOver(
    message: TextMessage,
    start: Float,
    time: Float,
): Boolean = time > start + message.duration

private fun listedCount(
    channels: List<TextMessageSlot?>,
    titled: List<TextMessageSlot>,
): Int = channels.count { it != null } + titled.size

private fun samePlace(
    a: TextMessage,
    b: TextMessage,
): Boolean = abs(a.x - b.x) < 0.0001f && abs(a.y - b.y) < 0.0001f

private fun customTitle(name: String): TextMessage =
    TextMessage(
        x = TEXT_MESSAGE_MIDDLE,
        y = 0.7f,
        effect = TEXT_MESSAGE_WRITE_OUT,
        color = HudColor(100, 100, 100),
        color2 = HudColor(240, 110, 0),
        fadeIn = 0.01f,
        fadeOut = 1.5f,
        hold = 5f,
        settle = 0.25f,
        text = name,
    )

private fun parseTextMessage(body: ByteArray): ParsedTextMessage? {
    val channel = body.unsignedByteAt(0) ?: return null
    val x = body.fixedSigned(1) ?: return null
    val y = body.fixedSigned(3) ?: return null
    val effect = body.unsignedByteAt(5) ?: return null
    if (body.size < 14) return null
    val color =
        HudColor(
            body.unsignedByteAt(6) ?: return null,
            body.unsignedByteAt(7) ?: return null,
            body.unsignedByteAt(8) ?: return null,
        )
    val color2 =
        HudColor(
            body.unsignedByteAt(10) ?: return null,
            body.unsignedByteAt(11) ?: return null,
            body.unsignedByteAt(12) ?: return null,
        )
    val fadeIn = body.fixedUnsigned(14) ?: return null
    val fadeOut = body.fixedUnsigned(16) ?: return null
    val hold = body.fixedUnsigned(18) ?: return null
    val settle = if (effect == TEXT_MESSAGE_WRITE_OUT) body.fixedUnsigned(20) ?: return null else 0f
    val textAt = if (effect == TEXT_MESSAGE_WRITE_OUT) 22 else 20
    if (textAt > body.size) return null
    var end = textAt
    while (end < body.size && body[end].toInt() != 0) end++
    val message =
        TextMessage(
            x = x,
            y = y,
            effect = effect,
            color = color,
            color2 = color2,
            fadeIn = fadeIn,
            fadeOut = fadeOut,
            hold = hold,
            settle = settle,
            text = body.decodeToString(textAt, end),
        )
    return ParsedTextMessage(channel, message)
}

private fun ByteArray.unsignedByteAt(at: Int): Int? = getOrNull(at)?.toInt()?.and(0xFF)

private fun ByteArray.fixedSigned(at: Int): Float? {
    if (at < 0 || at + 1 >= size) return null
    val value = ((this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)).toShort()
    return value / 8192f
}

private fun ByteArray.fixedUnsigned(at: Int): Float? {
    if (at < 0 || at + 1 >= size) return null
    val value = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
    return value / 256f
}

private fun ByteArray.userinfoValue(key: ByteArray): ByteArray? {
    var index = 0
    if (firstOrNull() == '\\'.code.toByte()) index = 1

    while (index < size) {
        val keyStart = index
        while (index < size && this[index] != '\\'.code.toByte()) index++
        val keyEnd = index
        if (index >= size) return null
        index++

        val valueStart = index
        while (index < size && this[index] != '\\'.code.toByte()) index++
        val valueEnd = index
        if (index < size) index++

        if (keyEnd - keyStart == key.size) {
            var same = true
            for (i in key.indices) {
                if (this[keyStart + i] != key[i]) {
                    same = false
                    break
                }
            }
            if (same) return copyOfRange(valueStart, valueEnd)
        }
    }

    return null
}

private fun Delta.eventArgs(schema: DeltaSchema): EventArgs {
    fun int(name: String): Int = value(schema, name)?.asI64()?.toInt() ?: 0
    fun float(name: String): Float = value(schema, name)?.asF64()?.toFloat() ?: 0f
    return EventArgs(
        entity = int("entindex"),
        origin = Vector3(float("origin[0]"), float("origin[1]"), float("origin[2]")),
        angles = Vector3(float("angles[0]"), float("angles[1]"), float("angles[2]")),
        velocity = Vector3(float("velocity[0]"), float("velocity[1]"), float("velocity[2]")),
        ducking = int("ducking"),
        fparam1 = float("fparam1"),
        fparam2 = float("fparam2"),
        iparam1 = int("iparam1"),
        iparam2 = int("iparam2"),
        bparam1 = int("bparam1"),
        bparam2 = int("bparam2"),
    )
}

private fun Delta.clientValue(schema: DeltaSchema, name: String): Long? {
    val index = schema.fieldIndex(name) ?: return null
    val field = schema.fields[index]
    if (entries.none { it.offset == field.offset }) return null
    return value(schema, name)?.asI64()
}
