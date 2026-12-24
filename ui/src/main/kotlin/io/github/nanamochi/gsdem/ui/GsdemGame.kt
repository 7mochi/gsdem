package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Game
import io.github.nanamochi.gsdem.ui.screen.ViewerScreen

/** [com.badlogic.gdx.ApplicationListener] implementation shared by all platforms. */
class GsdemGame : Game() {
    override fun create() {
        setScreen(ViewerScreen())
    }
}
