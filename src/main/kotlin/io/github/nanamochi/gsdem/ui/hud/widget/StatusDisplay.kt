package io.github.nanamochi.gsdem.ui.hud.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.scenes.scene2d.Actor
import io.github.nanamochi.gsdem.simulation.state.Status
import io.github.nanamochi.gsdem.ui.hud.HUD_COLOR
import io.github.nanamochi.gsdem.ui.hud.HUD_LIST
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_HEIGHT
import io.github.nanamochi.gsdem.ui.hud.HUD_SCREEN_WIDTH
import io.github.nanamochi.gsdem.ui.hud.HURT_COLOR
import io.github.nanamochi.gsdem.ui.hud.Icon
import io.github.nanamochi.gsdem.ui.hud.Sprites
import io.github.nanamochi.gsdem.ui.hud.scaled
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val LEAST = 100f
private const val CHANGE_FADE = 100f
private const val RESERVE_ROOM = 4f

internal class StatusDisplay(
    private val sprites: Sprites,
    private val white: Texture,
    private val scaleFactor: Float = 1f,
) : Actor() {
    private var hudTime = 0f
    private var state: Status? = null
    private var fov = 0f
    private var lastHealth = -1
    private var healthChanged = 0f
    private var lastArmor = -1
    private var armorChanged = 0f
    private var lastWeapon = ""
    private var weaponChanged = 0f

    private val hudHeight: Float
        get() = stage.viewport.worldHeight

    private val hudScale: Float
        get() =
            min(
                stage.viewport.worldWidth / HUD_SCREEN_WIDTH,
                stage.viewport.worldHeight / HUD_SCREEN_HEIGHT,
            ) * scaleFactor

    private val hudWidth: Float
        get() = stage.viewport.worldWidth / hudScale

    fun update(
        delta: Float,
        status: Status,
        fov: Float,
    ) {
        hudTime += delta
        state = status
        this.fov = fov
        updateReadings(status)
    }

    override fun draw(
        batch: Batch,
        parentAlpha: Float,
    ) {
        val status = state ?: return
        val spriteBatch = batch as? SpriteBatch ?: return
        drawSprites(spriteBatch, status, fov)
    }

    private fun updateReadings(status: Status) {
        (val health, val armor, val weaponId, val weapon, val clip, val ammoByType) = status
        if (health != lastHealth) {
            lastHealth = health
            healthChanged = hudTime
        }

        if (armor != lastArmor) {
            lastArmor = armor
            armorChanged = hudTime
        }

        val weaponKey = "$weapon|$weaponId|$clip|$ammoByType"
        if (weaponKey != lastWeapon) {
            lastWeapon = weaponKey
            weaponChanged = hudTime
        }
    }

    private fun drawSprites(
        batch: SpriteBatch,
        status: Status,
        fov: Float,
    ) {
        (val health, val armor, val weapons, val weapon) = status
        (val digitWidth = width, val digitHeight = height) =
            sprites.icon(HUD_LIST, "number_0") ?: return

        val row = hudHeight / hudScale - digitHeight - digitHeight / 2f
        val hasSuit = ((weapons ushr 31) and 1L) == 1L
        if (hasSuit || health > 0) drawHealth(batch, health, digitWidth, digitHeight, row)
        if (hasSuit || armor > 0) drawArmor(batch, armor, row)
        if (hasSuit || health > 0) drawAmmo(batch, status, digitWidth, digitHeight, row)

        drawCrosshair(batch, weapon, fov, hasSuit || health > 0)
    }

    private fun drawHealth(
        batch: SpriteBatch,
        health: Int,
        digitWidth: Int,
        digitHeight: Int,
        row: Float,
    ) {
        var brightness = readingBrightness(healthChanged)
        if (health <= 15) brightness = 255f

        val color = if (health > 25) HUD_COLOR else HURT_COLOR
        val tint = color.scaled(brightness)
        val cross = sprites.icon(HUD_LIST, "cross") ?: return
        (val crossWidth = width) = cross
        drawAdditive(batch, cross, crossWidth / 2f, row, tint)

        val start = crossWidth + digitWidth / 2f
        val end = drawNumber(batch, start, row, health, tint) + digitWidth / 2f
        drawBar(
            batch,
            end,
            row,
            digitWidth / 10f,
            digitHeight.toFloat(),
            HUD_COLOR.scaled(brightness),
        )
    }

    private fun drawArmor(
        batch: SpriteBatch,
        armor: Int,
        row: Float,
    ) {
        val tint = HUD_COLOR.scaled(readingBrightness(armorChanged))
        val empty = sprites.icon(HUD_LIST, "suit_empty") ?: return
        val full = sprites.icon(HUD_LIST, "suit_full") ?: return

        (val emptyWidth = width, val emptyHeight = height) = empty
        val x = hudWidth * (1f / 5f)
        val y = row - emptyHeight / 6f
        val missing = max(100 - armor.coerceAtMost(100), 0) / 100f
        drawAdditive(batch, empty, x, y, tint)

        if (missing < 1f) drawAdditive(batch, full, x, y, tint, fromY = missing)
        drawNumber(batch, x + emptyWidth, row, armor, tint)
    }

    private fun drawAmmo(
        batch: SpriteBatch,
        status: Status,
        digitWidth: Int,
        digitHeight: Int,
        row: Float,
    ) {
        (val weaponId, val weaponName = weapon, val clip, val ammoByType, val weaponList) = status
        val [entryName, ammoType, ammo2Type] = weaponList[weaponId] ?: return

        val weapon = weaponName ?: entryName
        if (ammoType < 0 && ammo2Type < 0) return

        val list = "sprites/$weapon.txt"
        val brightness = max(faded(weaponChanged, 200f), LEAST)
        val tint = HUD_COLOR.scaled(brightness)

        val ammo = if (ammoType > 0) ammoByType[ammoType] ?: 0 else null
        val ammo2 = if (ammo2Type > 0) ammoByType[ammo2Type]?.takeIf { it > 0 } else null
        if (ammo != null) {
            val icon = sprites.icon(list, "ammo")
            var iconWidth = 0f
            var iconHeight = 0f
            if (icon != null) {
                (val width, val height) = icon
                iconWidth = width.toFloat()
                iconHeight = height.toFloat()
            }

            val magazine = clip?.takeIf { it >= 0 }
            val x =
                if (magazine != null) {
                    val start = hudWidth - 8f * digitWidth - iconWidth
                    val afterNumber =
                        drawNumber(batch, start, row, magazine, tint) + digitWidth / 2f
                    val bar = digitWidth / 10f
                    drawBar(batch, afterNumber, row, bar, digitHeight.toFloat(), tint)
                    drawNumber(batch, afterNumber + bar + digitWidth / 2f, row, ammo, tint)
                } else {
                    val start = hudWidth - RESERVE_ROOM * digitWidth - iconWidth
                    drawNumber(batch, start, row, ammo, tint)
                }
            if (icon != null) drawAdditive(batch, icon, x, row - iconHeight / 8f, tint)
        }

        if (ammo2 != null) {
            val icon = sprites.icon(list, "ammo2")
            var iconWidth = 0f
            var iconHeight = 0f
            if (icon != null) {
                (val width, val height) = icon
                iconWidth = width.toFloat()
                iconHeight = height.toFloat()
            }

            val y = row - digitHeight - digitHeight / 4f
            val start = hudWidth - RESERVE_ROOM * digitWidth - iconWidth
            val x = drawNumber(batch, start, y, ammo2, tint)
            if (icon != null) drawAdditive(batch, icon, x, y - iconHeight / 8f, tint)
        }
    }

    private fun drawCrosshair(
        batch: SpriteBatch,
        weapon: String?,
        fov: Float,
        visible: Boolean,
    ) {
        if (!visible) return
        val weaponName = weapon ?: return
        val [texture, iconWidth, iconHeight] =
            sprites.crosshair("sprites/$weaponName.txt", fov < 90f) ?: return

        val pixels = floor(hudScale).coerceAtLeast(1f)
        val widthPx = iconWidth * pixels
        val heightPx = iconHeight * pixels
        val left = (stage.viewport.worldWidth / 2f - widthPx / 2f).roundToInt().toFloat()
        val bottom = (stage.viewport.worldHeight / 2f - heightPx / 2f).roundToInt().toFloat()

        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        batch.setColor(Color.WHITE)
        batch.draw(texture, left, bottom, widthPx, heightPx)
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
    }

    private fun drawAdditive(
        batch: SpriteBatch,
        icon: Icon,
        x: Float,
        y: Float,
        tint: Color,
        fromY: Float = 0f,
    ) {
        val [texture, width, height] = icon

        val visibleWidth = width * hudScale
        val visibleHeight = (height * (1f - fromY)) * hudScale

        val left = x * hudScale
        val topDown = (y + height * fromY) * hudScale
        val bottom = hudHeight - topDown - visibleHeight

        batch.setColor(tint.r, tint.g, tint.b, 1f)
        batch.draw(
            texture,
            left,
            bottom,
            visibleWidth,
            visibleHeight,
            0f,
            1f,
            1f,
            fromY,
        )
    }

    private fun drawBar(
        batch: SpriteBatch,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        tint: Color,
    ) {
        batch.setColor(tint.r, tint.g, tint.b, 1f)
        batch.draw(
            white,
            x * hudScale,
            hudHeight - (y + height) * hudScale,
            width * hudScale,
            height * hudScale,
        )
    }

    private fun drawNumber(
        batch: SpriteBatch,
        x: Float,
        y: Float,
        value: Int,
        tint: Color,
    ): Float {
        var cursor = x
        val blank = sprites.icon(HUD_LIST, "number_0") ?: return cursor

        val digitWidth = blank.width.toFloat()
        val clamped = value.coerceIn(0, 999)
        val hundreds = if (clamped >= 100) clamped / 100 else null
        val tens = if (clamped >= 10) clamped % 100 / 10 else null
        for (digit in listOf(hundreds, tens, clamped % 10)) {
            if (digit != null) {
                sprites.icon(HUD_LIST, "number_$digit")?.let {
                    drawAdditive(batch, it, cursor, y, tint)
                }
            }
            cursor += digitWidth
        }

        return cursor
    }

    private fun readingBrightness(changed: Float): Float {
        val fade = faded(changed, CHANGE_FADE)

        return if (fade > 0f) LEAST + fade / CHANGE_FADE * 128f else LEAST
    }

    private fun faded(changed: Float, start: Float): Float {
        val since = max(0f, hudTime - changed)

        return max(start - since * 20f, 0f)
    }
}
