package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Game
import com.badlogic.gdx.Gdx
import io.github.nanamochi.gsdem.ui.screen.ViewerScreen
import java.nio.file.Path

/** [com.badlogic.gdx.ApplicationListener] implementation shared by all platforms. */
class GsdemGame(private val install: Path, private val demo: Path) : Game() {
    override fun create() {
        try {
            setScreen(ViewerScreen(install, demo))
        } catch (cause: Exception) {
            Gdx.app.error("gsdem", "Cannot open map", cause)
            Gdx.app.exit()
        }
    }
}
