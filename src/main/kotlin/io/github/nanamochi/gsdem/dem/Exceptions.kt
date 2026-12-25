package io.github.nanamochi.gsdem.dem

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
