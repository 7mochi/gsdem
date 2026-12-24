package io.github.nanamochi.gsdem.dem

/** Maximum directory entries accepted from a demo file. */
const val MAX_DIRECTORY_ENTRIES: Int = 1024

/** Maximum network message payload read from a frame. */
const val MAX_NETWORK_MESSAGE: Int = 4 shl 20

/** Maximum demo buffer record read from a frame. */
const val MAX_DEMO_BUFFER: Int = 4 shl 20

/** Maximum sound sample read from a frame. */
const val MAX_SOUND_SAMPLE: Int = 4096

/** Engine limit on entities per packet. */
const val MAX_PACKET_ENTITIES: Int = 256

/** Hard cap on schema size accepted from a file. */
const val MAX_SCHEMA_FIELDS: Int = 64
