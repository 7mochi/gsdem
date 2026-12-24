package io.github.nanamochi.gsdem.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main

internal class GsdemCommand : CliktCommand(name = "gsdem") {
    override fun run() {
        echo("Test")
    }
}

fun main(args: Array<String>) {
    GsdemCommand().main(args)
}
