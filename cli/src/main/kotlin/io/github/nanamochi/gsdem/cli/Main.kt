package io.github.nanamochi.gsdem.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import io.github.nanamochi.gsdem.ui.lwjgl3.launchViewer
import java.nio.file.Path

internal class GsdemCommand : CliktCommand(name = "gsdem") {
    private val game by option("--game", help = "Half-Life install directory").required()
    private val demo by option("--demo", help = "GoldSrc demo file").required()

    override fun run() {
        launchViewer(Path.of(game), Path.of(demo))
    }
}

fun main(args: Array<String>) {
    GsdemCommand().main(args)
}
