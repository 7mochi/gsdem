package io.github.nanamochi.gsdem.dem.demo.types

import io.github.nanamochi.gsdem.dem.DemoFormatException

internal const val DIRECTORY_ENTRY_SIZE = 92
internal const val DESCRIPTION_SIZE = 64

/** One 92-byte directory record. Values come directly from the file and may be invalid. */
data class DirectoryEntry(
    val type: Int,
    val description: String,
    val flags: Int,
    val cdTrack: Int,
    val trackTimeBits: Int,
    val frameCount: Int,
    val frameOffset: Int,
    val fileLength: Int,
) {
    init {
        require(description.encodeToByteArray().size <= DESCRIPTION_SIZE) {
            "description exceeds $DESCRIPTION_SIZE bytes"
        }
    }

    val trackTime: Float
        get() = Float.fromBits(trackTimeBits)

    /** Throws [DemoFormatException] when this entry does not fit a file of [fileSize] bytes. */
    fun validateRegion(fileSize: Int, headerLength: Int = HEADER_SIZE) {
        if (frameOffset < headerLength) {
            throw DemoFormatException(
                "directory entry frameOffset $frameOffset is inside the header"
            )
        }

        if (fileLength < 0) {
            throw DemoFormatException("directory entry fileLength $fileLength is negative")
        }

        val end = frameOffset.toLong() + fileLength.toLong()
        if (end > fileSize) {
            throw DemoFormatException(
                "directory entry region $frameOffset..$end is outside $headerLength..$fileSize"
            )
        }
    }
}
