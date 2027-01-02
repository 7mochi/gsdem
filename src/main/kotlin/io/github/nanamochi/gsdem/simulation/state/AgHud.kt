package io.github.nanamochi.gsdem.simulation.state

internal const val COUNTDOWN_WAITING = 50

/** State of AG HUD messages. */
data class AgHud(
    val timer: Long? = null,
    val timerUntil: Float? = null,
    val suddenDeath: Boolean = false,
    val nextMap: String? = null,
    val nextMapUntil: Float? = null,
    val timeout: Timeout? = null,
    val vote: Vote? = null,
    val voteUntil: Float? = null,
    val settings: ServerSettings? = null,
    val settingsUntil: Float? = null,
    val countdown: Countdown? = null,
    val countdownUntil: Float? = null,
)

sealed interface Timeout {
    /** Timeout called, stopping in [seconds]. */
    data class Stopping(val seconds: Int) : Timeout

    /** Timeout running, restarting in [seconds]. */
    data class Starting(val seconds: Int) : Timeout
}

sealed interface VoteStatus {
    data class Open(
        val yes: Int,
        val no: Int,
        val undecided: Int,
    ) : VoteStatus

    data object Accepted : VoteStatus

    data object Denied : VoteStatus
}

data class Vote(
    val status: VoteStatus,
    val subject: String,
    val value: String,
    val calledBy: String,
)

/** Server settings from `Settings`. */
data class ServerSettings(
    val matchOn: Boolean,
    val mode: String,
    val timeLimit: Int,
    val fragLimit: Int,
    val friendlyFire: Boolean,
    val weaponStay: Boolean,
    val version: String,
    val wallgauss: String?,
    val headshot: String?,
    val blastRadius: String?,
)

data class Countdown(
    val seconds: Int,
    val names: List<String>,
)
