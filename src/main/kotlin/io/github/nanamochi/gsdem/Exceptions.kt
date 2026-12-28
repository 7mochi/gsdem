package io.github.nanamochi.gsdem

import java.io.IOException

open class DemException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/** Raised when a demo file is invalid or truncated. */
class DemoFormatException(message: String, cause: Throwable? = null) : DemException(message, cause)

/** Raised when a network message body is malformed or unsupported. */
class MalformedMessageException(message: String, cause: Throwable? = null) :
    DemException(message, cause)

/** Raised when a delta description or delta payload is malformed. */
class MalformedDeltaException(message: String, cause: Throwable? = null) :
    DemException(message, cause)

class UnsupportedProtocolException(
    val demoProtocol: Int,
    val networkProtocol: Int,
) : DemException("Unsupported demo protocol $demoProtocol/$networkProtocol")

/** Raised when game content cannot be found, read or decoded. */
class AssetException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Error while opening or advancing a demo. */
class SimulationException(message: String, cause: Throwable? = null) : Exception(message, cause)

class NoFFmpegException(cause: Throwable) : IOException("video export needs ffmpeg on PATH", cause)

class VideoExportCancelled : RuntimeException("rendering cancelled")
