package io.github.nanamochi.gsdem.simulation.state

import java.util.TreeMap
import java.util.TreeSet

private const val STEAM_ID_LEAST: Long = 76_561_197_960_265_728L

internal class Scores {
    private val players: MutableMap<Int, PlayerScore> = TreeMap()
    private val teamScores: MutableMap<String, Pair<Int, Int>> = TreeMap()
    private val spectators: MutableSet<Int> = TreeSet()
    private val pings: MutableMap<Int, Pair<Long, Long>> = TreeMap()
    private var teamPlay: Boolean = false
    private var server: String = ""

    fun reset() {
        players.clear()
        teamScores.clear()
        spectators.clear()
        pings.clear()
        teamPlay = false
        server = ""
    }

    fun setServerName(name: String) {
        server = name
    }

    fun setScore(
        entity: Int,
        frags: Int,
        deaths: Int,
        teamNumber: Int,
    ) {
        players[entity] = PlayerScore(frags, deaths, teamNumber.coerceIn(0, 255))
    }

    fun teamNumber(entity: Int): Int? = players[entity]?.teamNumber

    fun setTeamScore(
        name: String,
        frags: Int,
        deaths: Int,
    ) {
        teamScores[name.lowercase()] = frags to deaths
    }

    fun setSpectator(
        entity: Int,
        spectating: Boolean,
    ) {
        if (spectating) spectators.add(entity) else spectators.remove(entity)
    }

    fun spectatorEntities(): Set<Int> = spectators.toSet()

    fun setTeamPlay(value: Boolean) {
        teamPlay = value
    }

    fun applyPings(packed: List<Long>) {
        for (entry in packed) {
            val slot = (entry and 0x1F).toInt() and 0xFF
            val ping = (entry ushr 5) and 0xFFF
            val loss = (entry ushr 17) and 0x7F
            pings[slot + 1] = ping to loss
        }
    }

    fun message(
        name: String,
        body: ByteArray,
    ): Boolean {
        when (name) {
            "ScoreInfo" -> {
                val entity = body.firstOrNull()?.toInt()?.and(0xFF)
                val frags = short(body, 1)
                val deaths = short(body, 3)
                if (entity != null && frags != null && deaths != null) {
                    val teamNumber = short(body, 7)?.coerceIn(0, 255) ?: teamNumber(entity) ?: 0
                    setScore(entity, frags, deaths, teamNumber)
                }
            }
            "TeamScore" -> {
                val end = body.indexOfFirst { it == 0.toByte() }.takeIf { it >= 0 } ?: body.size
                val team = body.copyOfRange(0, end).decodeToString()
                val frags = short(body, end + 1)
                val deaths = short(body, end + 3)
                if (frags != null && deaths != null) setTeamScore(team, frags, deaths)
            }
            "Spectator" -> {
                val entity = body.firstOrNull()?.toInt()?.and(0xFF)
                val spectating = body.getOrNull(1)
                if (entity != null && spectating != null)
                    setSpectator(entity, spectating != 0.toByte())
            }
            "GameMode" -> {
                val mode = body.firstOrNull()
                if (mode != null) setTeamPlay(mode != 0.toByte())
            }
            else -> return false
        }
        return true
    }

    fun rows(playerForEntity: (Int) -> PlayerInfo?): List<ScoreRow> {
        val present = ArrayList<Triple<Int, PlayerInfo, PlayerScore>>()
        for ([entity, score] in players) {
            val player = playerForEntity(entity) ?: continue
            if (player.name.isEmpty()) continue
            present.add(Triple(entity, player, score))
        }

        val rows = ArrayList<Pair<String, PlayerScore>>()
        if (teamPlay) {
            val teams = ArrayList<Pair<String, PlayerScore>>()
            for ((val player = second, val score = third) in present) {
                val team = player.team?.takeIf { it.isNotEmpty() } ?: continue
                val at = teams.indexOfFirst { it.first.equals(team, ignoreCase = true) }
                if (at >= 0) {
                    val [name, sum] = teams[at]
                    teams[at] =
                        name to
                            PlayerScore(
                                frags = sum.frags + score.frags,
                                deaths = sum.deaths + score.deaths,
                                teamNumber = sum.teamNumber,
                            )
                } else {
                    teams.add(team to score)
                }
            }

            for ([name, playerScore] in teams) {
                val total = teamScores[name.lowercase()]
                val score =
                    if (total != null) {
                        PlayerScore(total.first, total.second, playerScore.teamNumber)
                    } else {
                        playerScore
                    }
                rows.add(name to score)
            }
        } else {
            for ([entity, player, score] in present) {
                if (entity !in spectators) rows.add(player.name to score)
            }
        }

        return ranked(rows)
    }

    fun scoreboard(
        playerForEntity: (Int) -> PlayerInfo?,
        recorderEntity: Int,
    ): ScoreboardState {
        val teams = ArrayList<MutableTeam>()
        val spectatorRows = ArrayList<ScoreboardPlayer>()

        for ([entity, score] in players) {
            (val name, val bot, val team, val steamId, val hltv) =
                playerForEntity(entity) ?: continue
            if (name.isEmpty()) continue

            val [ping, loss] = pings[entity] ?: (null to null)
            val row =
                ScoreboardPlayer(
                    name = name,
                    frags = score.frags,
                    deaths = score.deaths,
                    ping = ping,
                    loss = loss,
                    steamId = steamId,
                    bot = bot,
                    hltv = hltv,
                    recorder = entity == recorderEntity,
                )
            if (entity in spectators) {
                spectatorRows.add(row)
                continue
            }

            val teamName = if (teamPlay) team?.takeIf { it.isNotEmpty() } else null
            val at = teams.indexOfFirst { sameTeam(it, teamName) }
            if (at >= 0) {
                val entry = teams[at]
                entry.frags += row.frags
                entry.deaths += row.deaths
                entry.players.add(row)
            } else {
                teams.add(
                    MutableTeam(
                        name = teamName,
                        teamNumber = score.teamNumber,
                        frags = row.frags,
                        deaths = row.deaths,
                        players = mutableListOf(row),
                    ),
                )
            }
        }

        for (team in teams) {
            val name = team.name
            if (name != null) {
                val total = teamScores[name.lowercase()]
                if (total != null) {
                    team.frags = total.first
                    team.deaths = total.second
                }
            }
            team.players.sortWith(
                compareByDescending<ScoreboardPlayer> { it.frags }.thenBy { it.deaths },
            )
        }
        teams.sortWith(
            compareBy<MutableTeam> { it.name == null }
                .thenByDescending { it.frags }
                .thenBy { it.deaths },
        )

        return ScoreboardState(
            server = server,
            teams =
                teams.map { team ->
                    ScoreboardTeam(
                        name = team.name,
                        teamNumber = team.teamNumber,
                        frags = team.frags,
                        deaths = team.deaths,
                        players = team.players.toList(),
                    )
                },
            spectators = spectatorRows.toList(),
        )
    }

    fun copy(): Scores =
        Scores().also { copy ->
            copy.players.putAll(players)
            copy.teamScores.putAll(teamScores)
            copy.spectators.addAll(spectators)
            copy.pings.putAll(pings)
            copy.teamPlay = teamPlay
            copy.server = server
        }

    private fun short(
        body: ByteArray,
        at: Int,
    ): Int? {
        if (at < 0 || at > body.size - 2) return null

        val low = body[at].toInt() and 0xFF
        val high = body[at + 1].toInt() and 0xFF

        return ((high shl 8) or low).toShort().toInt()
    }

    private fun ranked(rows: List<Pair<String, PlayerScore>>): List<ScoreRow> =
        rows
            .sortedWith(
                compareByDescending<Pair<String, PlayerScore>> { it.second.frags }
                    .thenBy { it.second.deaths },
            )
            .map { [name, score] -> ScoreRow(name, score.frags, score.teamNumber) }

    private fun sameTeam(
        entry: MutableTeam,
        teamName: String?,
    ): Boolean =
        when {
            entry.name == null && teamName == null -> true
            entry.name != null && teamName != null -> entry.name.equals(teamName, ignoreCase = true)
            else -> false
        }
}

/** One row of the mini scoreboard. */
data class ScoreRow(
    val name: String,
    val frags: Int,
    val teamNumber: Int,
)

/** A player on the full scoreboard. */
data class ScoreboardPlayer(
    val name: String,
    val frags: Int,
    val deaths: Int,
    val ping: Long?,
    val loss: Long?,
    val steamId: Long?,
    val bot: Boolean,
    val hltv: Boolean,
    val recorder: Boolean,
)

/** A team on the full scoreboard. */
data class ScoreboardTeam(
    val name: String?,
    val teamNumber: Int,
    val frags: Int,
    val deaths: Int,
    val players: List<ScoreboardPlayer>,
)

/** The full scoreboard. */
data class ScoreboardState(
    val server: String = "",
    val teams: List<ScoreboardTeam> = emptyList(),
    val spectators: List<ScoreboardPlayer> = emptyList(),
)

private data class PlayerScore(
    val frags: Int,
    val deaths: Int,
    val teamNumber: Int,
)

private class MutableTeam(
    val name: String?,
    val teamNumber: Int,
    var frags: Int,
    var deaths: Int,
    val players: MutableList<ScoreboardPlayer>,
)

internal fun parseSteamId(text: String): Long? {
    val value = text.toULongOrNull() ?: return null
    return if (value >= STEAM_ID_LEAST.toULong()) value.toLong() else null
}
