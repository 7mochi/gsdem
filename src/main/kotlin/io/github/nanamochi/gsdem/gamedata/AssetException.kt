package io.github.nanamochi.gsdem.gamedata

/** Raised when game content cannot be found, read or decoded. */
class AssetException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
