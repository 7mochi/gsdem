package io.github.nanamochi.gsdem.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.double
import com.github.ajalt.clikt.parameters.types.path
import com.github.ajalt.clikt.parameters.types.restrictTo
import io.github.nanamochi.gsdem.export.DEFAULT_FPS
import io.github.nanamochi.gsdem.export.ExportPlan
import io.github.nanamochi.gsdem.export.ExportRequest
import io.github.nanamochi.gsdem.ui.launchApp

internal class GsdemCommand : CliktCommand(name = "gsdem") {
    private val game by
        option("--game", help = "Half-Life install directory")
            .path(mustExist = true, canBeFile = false)
    private val demo by
        option("--demo", help = "GoldSrc demo file to open directly")
            .path(mustExist = true, canBeDir = false)
    private val record by option("--record", help = "Record a video of the demo").flag()
    private val out by option("--out", help = "Output video file; implies --record").path()
    private val size by
        option("--size", help = "Video size").convert("WIDTHxHEIGHT") { raw ->
            val separator = raw.indexOf('x')
            if (separator <= 0) fail("must be WIDTHxHEIGHT")
            val width = raw.substring(0, separator).toIntOrNull() ?: fail("must be WIDTHxHEIGHT")
            val height = raw.substring(separator + 1).toIntOrNull() ?: fail("must be WIDTHxHEIGHT")
            width to height
        }
    private val from by
        option("--from", help = "Range start in seconds").double().restrictTo(0.0..Double.MAX_VALUE)
    private val to by
        option("--to", help = "Range end in seconds").double().restrictTo(0.0..Double.MAX_VALUE)
    private val fps by
        option("--fps", help = "Frames per second")
            .double()
            .restrictTo(Double.MIN_VALUE..Double.MAX_VALUE)
            .default(DEFAULT_FPS)

    override fun run() {
        val recording = record || out != null
        val export =
            if (recording) {
                val target = demo ?: throw UsageError("video export requires --demo")

                size?.let {
                    try {
                        ExportPlan.requireEvenSize(it)
                    } catch (failure: IllegalArgumentException) {
                        throw UsageError(failure.message ?: "invalid video size")
                    }
                }

                ExportRequest(
                    path = out ?: ExportPlan.defaultPath(target),
                    from = from,
                    to = to,
                    fps = fps,
                )
            } else {
                null
            }

        val failure =
            launchApp(
                install = game,
                demo = demo,
                export = export,
                exportSize = if (recording) size else null,
            )
        if (failure != null) {
            System.err.println("gsdem: ${failure.message ?: failure}")
            throw ProgramResult(1)
        }
    }
}

fun main(args: Array<String>) {
    GsdemCommand().main(args)
}
