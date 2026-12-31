package io.github.nanamochi.gsdem.simulation.state

import com.badlogic.gdx.math.Vector3

/** One line of chat or server print. */
data class ChatMessage(
    val time: Float,
    val sender: PlayerInfo?,
    val text: String,
)

/** One entry of the kill feed from `DeathMsg`. */
data class KillNotice(
    val time: Float,
    val killer: PlayerInfo?,
    val victim: PlayerInfo?,
    val weapon: String,
    val teamKill: Boolean,
    val suicide: Boolean,
)

/** Origin of one recorded event. */
enum class EventSource(val id: Int) {
    Demo(0),
    Svc(1),
    SvcReliable(2),
}

/** One decoded server event. */
data class GameEvent(
    val time: Float,
    val index: Int,
    val name: String?,
    val args: EventArgs,
    val delay: Float?,
    val ordinal: Long = 0L,
    val source: EventSource = EventSource.Demo,
    val messageOrdinal: Int? = null,
)

/** Decoded fields of `event_t`. */
data class EventArgs(
    val entity: Int = 0,
    val origin: Vector3 = Vector3.Zero.cpy(),
    val angles: Vector3 = Vector3.Zero.cpy(),
    val velocity: Vector3 = Vector3.Zero.cpy(),
    val ducking: Int = 0,
    val fparam1: Float = 0f,
    val fparam2: Float = 0f,
    val iparam1: Int = 0,
    val iparam2: Int = 0,
    val bparam1: Int = 0,
    val bparam2: Int = 0,
)
