package io.github.nanamochi.gsdem.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.options.option
import io.github.nanamochi.gsdem.ui.launchApp
import java.nio.file.Path

internal class GsdemCommand : CliktCommand(name = "gsdem") {
    private val game by option("--game", help = "Half-Life install directory")
    private val demo by option("--demo", help = "GoldSrc demo file to open directly")

    override fun run() {
        launchApp(game?.let { Path.of(it) }, demo?.let { Path.of(it) })
    }
}

fun main(args: Array<String>) {
    GsdemCommand().main(args)
}
