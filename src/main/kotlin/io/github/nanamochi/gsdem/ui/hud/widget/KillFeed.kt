package io.github.nanamochi.gsdem.ui.hud.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import io.github.nanamochi.gsdem.simulation.state.KillNotice
import io.github.nanamochi.gsdem.ui.hud.HUD_LIST
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_HEIGHT
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_WIDTH
import io.github.nanamochi.gsdem.ui.hud.HUD_TEXT_SIZE
import io.github.nanamochi.gsdem.ui.hud.KILL_ICON_COLOR
import io.github.nanamochi.gsdem.ui.hud.Sprites
import io.github.nanamochi.gsdem.ui.hud.TEAMKILL_ICON_COLOR
import io.github.nanamochi.gsdem.ui.hud.colorize
import io.github.nanamochi.gsdem.ui.hud.hudLabel
import io.github.nanamochi.gsdem.ui.hud.isFresh
import io.github.nanamochi.gsdem.ui.hud.nameAndTeam
import io.github.nanamochi.gsdem.ui.hud.teamColor
import io.github.nanamochi.gsdem.ui.hud.toColorizedString
import kotlin.math.max
import kotlin.math.min

private const val KILL_TOP = 34f
private const val KILL_STEP = 20f
private const val KILL_GAP = 5f
private const val KILL_MARGIN = 8f

internal class KillFeed(
    private val sprites: Sprites,
    private val colorTags: Boolean,
    private val scaleFactor: Float = 1f,
) : Table() {
    private var font: BitmapFont? = null
    private var lastKills: List<KillNotice>? = null
    private val baseScale: Float
        get() = stage.viewport.worldHeight / HUD_SCREEN_HEIGHT

    private val hudScale: Float
        get() =
            min(
                stage.viewport.worldWidth / HUD_SCREEN_WIDTH,
                stage.viewport.worldHeight / HUD_SCREEN_HEIGHT,
            ) * scaleFactor

    private val fontScaleRatio: Float
        get() = hudScale / (baseScale * max(1f, scaleFactor))

    init {
        setFillParent(true)
    }

    fun invalidate(font: BitmapFont) {
        this.font = font
        lastKills = null
    }

    fun update(
        kills: List<KillNotice>,
        serverTime: Float,
    ) {
        val shown = kills.filter { it.time.isFresh(serverTime, 6f) }.takeLast(4)
        if (shown == lastKills) return
        lastKills = shown
        val labelFont = font ?: return

        clearChildren()
        top().right()
        padTop(KILL_TOP * hudScale)
        padRight(KILL_MARGIN * hudScale)

        for ((val killer, val victim, val weapon, val teamKill) in shown) {
            val row = Table()
            if (killer != null) {
                val [killerName, killerTeam] = killer.nameAndTeam()
                val team = killerTeam.teamColor()
                row.add(
                        hudLabel(
                            labelFont,
                            (killerName ?: "").colorize(team, colorTags).toColorizedString(),
                            Color.WHITE,
                            HUD_TEXT_SIZE,
                            fontScaleRatio,
                        ),
                    )
                    .padRight(KILL_GAP * hudScale)
                    .right()
            }

            val weaponName = if (weapon == "teammate") "d_teammate" else "d_$weapon"
            val icon = sprites.icon(HUD_LIST, weaponName) ?: sprites.icon(HUD_LIST, "d_skull")
            if (icon != null) {
                val [texture, iconWidth, iconHeight] = icon
                val tint = if (teamKill) TEAMKILL_ICON_COLOR else KILL_ICON_COLOR
                row.add(KillIcon(texture, tint))
                    .size(iconWidth * hudScale, iconHeight * hudScale)
                    .right()
            }

            val [victimName, victimTeam] = victim.nameAndTeam()
            val team = victimTeam.teamColor()
            row.add(
                    hudLabel(
                        labelFont,
                        (victimName ?: "").colorize(team, colorTags).toColorizedString(),
                        Color.WHITE,
                        HUD_TEXT_SIZE,
                        fontScaleRatio,
                    ),
                )
                .right()

            add(row).right().height(KILL_STEP * hudScale).row()
        }
    }
}

private class KillIcon(
    texture: Texture,
    tint: Color,
) : Image(TextureRegionDrawable(TextureRegion(texture))) {
    init {
        color = tint
    }

    override fun draw(
        batch: Batch,
        parentAlpha: Float,
    ) {
        val spriteBatch = batch as? SpriteBatch ?: return
        spriteBatch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
        super.draw(batch, parentAlpha)
        spriteBatch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
    }
}
