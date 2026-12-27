package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import io.github.nanamochi.gsdem.simulation.state.KillNotice

private const val KILL_TOP = 34f
private const val KILL_STEP = 20f
private const val KILL_GAP = 5f
private const val KILL_MARGIN = 8f

internal class KillFeed(
    private val sprites: Sprites,
    private val halfLifeOrAg: Boolean,
    private val scaleFactor: Float = 1f,
) : Table() {
    private var font: BitmapFont? = null
    private var lastKills: List<KillNotice>? = null

    private val hudScale: Float
        get() = stage.viewport.worldHeight / HUD_SCREEN_HEIGHT * scaleFactor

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

        for ([_, killer, victim, weapon, teamKill, _] in shown) {
            val row = Table()
            if (killer != null) {
                val [killerName, killerTeam] = killer.nameAndTeam()
                val team = killerTeam.teamColor()
                row.add(
                        hudLabel(
                            labelFont,
                            (killerName ?: "").colorize(team, halfLifeOrAg).toColorizedString(),
                            Color.WHITE,
                            HUD_TEXT_SIZE,
                        )
                    )
                    .padRight(KILL_GAP * hudScale)
                    .right()
            }

            val weaponName = if (weapon == "teammate") "d_teammate" else "d_$weapon"
            val icon = sprites.icon(HUD_LIST, weaponName) ?: sprites.icon(HUD_LIST, "d_skull")
            if (icon != null) {
                val [texture, iconWidth, iconHeight] = icon
                val image = Image(TextureRegionDrawable(TextureRegion(texture)))
                image.color = if (teamKill) TEAMKILL_ICON_COLOR else KILL_ICON_COLOR
                row.add(image).size(iconWidth * hudScale, iconHeight * hudScale).right()
            }

            val [victimName, victimTeam] = victim.nameAndTeam()
            val team = victimTeam.teamColor()
            row.add(
                    hudLabel(
                        labelFont,
                        (victimName ?: "").colorize(team, halfLifeOrAg).toColorizedString(),
                        Color.WHITE,
                        HUD_TEXT_SIZE,
                    )
                )
                .right()

            add(row).right().height(KILL_STEP * hudScale).row()
        }
    }
}
