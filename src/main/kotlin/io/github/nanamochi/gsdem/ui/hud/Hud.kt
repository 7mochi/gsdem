package io.github.nanamochi.gsdem.ui.hud

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputProcessor
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.simulation.state.*
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

internal const val HUD_LIST = "sprites/hud.txt"

private const val SCREEN_HEIGHT = 480f
private const val LEAST = 100f
private const val CHANGE_FADE = 100f
private const val CHANGE_BOOST = 128f
private const val FADE_PER_SECOND = 20f
private const val AMMO_FADE = 200f
private const val HURT = 25
private const val DYING = 15
private const val ARMOUR_ACROSS = 1f / 5f
private const val AMMO_ROOM = 8f
private const val RESERVE_ROOM = 4f
private const val KILL_TOP = 34f
private const val KILL_STEP = 20f
private const val KILL_GAP = 5f
private const val KILL_MARGIN = 8f
private const val CHAT_LEFT = 10f
private const val CHAT_RIGHT_ROOM = 30f
private const val CHAT_BOTTOM_ROOM = 60f
private const val CHAT_LINE_HEIGHT = 16f
private const val CHAT_ROOM_LINES = 7f
private const val MINI_LEFT = 20f
private const val MINI_TOP = 50f
private const val MINI_ROW_HEIGHT = 16f
private const val MINI_PADDING = 10f
private const val MINI_GAP = 10f
private const val MINI_BACKGROUND_ALPHA = 12f
private const val MINI_ROWS = 4
private const val TEXT_SIZE = 13f
private const val SCOREBOARD_SIDE = 104f
private const val SCOREBOARD_TOP = 40f
private const val SCOREBOARD_WIDTH = 640f

/** Draws the GoldSrc HUD, chat, kill feed and scoreboards over the demo view. */
internal class Hud(
    content: GameContent,
    private val halfLifeOrAg: Boolean,
) : Disposable {
    private val sprites = Sprites(content)
    private val generator = FreeTypeFontGenerator(Gdx.files.internal("ui/DejaVuSans.ttf"))
    private var hudFontSize = 32
    private var font: BitmapFont = generator.createHudFont(hudFontSize)
    private val batch = SpriteBatch()
    private val white = whiteTexture()
    private val projection = Matrix4()
    private val chatTable = Table().apply { setFillParent(true) }
    private val killFeedTable = Table().apply { setFillParent(true) }
    private val miniScoreboardTable = Table().apply { setFillParent(true) }
    private val scoreboardTable = Table().apply { setFillParent(true) }
    private val miniStage =
        Stage(
            ScreenViewport(),
            SpriteBatch().apply { setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE) },
        )
    private var width = 0
    private var height = 0
    private var hudScale = 1f
    private var hudWidth = 640f
    private var hudTime = 0f
    private var lastHealth = -1
    private var healthChanged = 0f
    private var lastArmor = -1
    private var armorChanged = 0f
    private var lastWeapon = ""
    private var weaponChanged = 0f
    private var scoreboardPlayers: List<PlayerInfo>? = null

    val inputProcessor: InputProcessor
        field = Stage(ScreenViewport())

    init {
        miniStage.addActor(miniScoreboardTable)
        inputProcessor.addActor(chatTable)
        inputProcessor.addActor(killFeedTable)
        inputProcessor.addActor(scoreboardTable)
    }

    fun render(delta: Float, state: ClientState, serverTime: Float) {
        val [map, camera, _, _, _, players, status, chat, kills, _, scoreRows] = state
        val [_, _, _, fov] = camera

        if (width <= 0 || height <= 0) resize(Gdx.graphics.width, Gdx.graphics.height)
        hudTime += delta
        updateReadings(status)

        batch.begin()
        batch.setProjectionMatrix(projection)
        drawSprites(status, fov)
        if (halfLifeOrAg) drawMiniBackgrounds(scoreRows)
        batch.end()

        updateText(chat, kills, scoreRows, map, players, serverTime)
        inputProcessor.act(delta)
        inputProcessor.draw()
        if (halfLifeOrAg) {
            miniStage.act(delta)
            miniStage.draw()
        }
    }

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        this.width = width
        this.height = height

        hudScale = height / SCREEN_HEIGHT
        hudWidth = width / hudScale

        val desiredFont = max(1, (TEXT_SIZE * hudScale).roundToInt())
        if (desiredFont != hudFontSize) {
            val next = generator.createHudFont(desiredFont)
            font.dispose()
            font = next
            hudFontSize = desiredFont
            scoreboardPlayers = null
        }

        projection.setToOrtho2D(0f, 0f, width.toFloat(), height.toFloat())
        inputProcessor.viewport.update(width, height, true)
        miniStage.viewport.update(width, height, true)
    }

    override fun dispose() {
        inputProcessor.dispose()
        miniStage.dispose()
        batch.dispose()
        white.dispose()
        sprites.dispose()
        font.dispose()
        generator.dispose()
    }

    private fun updateReadings(status: Status) {
        val [health, armor, _, weaponId, _, _, weapon, clip, ammoByType, _] = status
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

    private fun drawSprites(status: Status, fov: Float) {
        val [health, armor, weapons, _, _, _, weapon] = status
        val [_, digitWidth, digitHeight] = sprites.icon(HUD_LIST, "number_0") ?: return

        val row = SCREEN_HEIGHT - digitHeight - digitHeight / 2f
        val hasSuit = ((weapons ushr 31) and 1L) == 1L
        if (hasSuit || health > 0) drawHealth(health, digitWidth, digitHeight, row)
        if (hasSuit || armor > 0) drawArmor(armor, row)
        if (hasSuit || health > 0) drawAmmo(status, digitWidth, digitHeight, row)

        drawCrosshair(weapon, fov, hasSuit || health > 0)
    }

    private fun drawHealth(health: Int, digitWidth: Int, digitHeight: Int, row: Float) {
        var brightness = readingBrightness(healthChanged)
        if (health <= DYING) brightness = 255f

        val color = if (health > HURT) HUD_COLOR else HURT_COLOR
        val tint = color.scaled(brightness)
        val cross = sprites.icon(HUD_LIST, "cross") ?: return
        val [_, crossWidth, _] = cross
        drawAdditive(cross, crossWidth / 2f, row, tint)

        val start = crossWidth + digitWidth / 2f
        val end = drawNumber(start, row, health, tint) + digitWidth / 2f
        drawBar(end, row, digitWidth / 10f, digitHeight.toFloat(), HUD_COLOR.scaled(brightness))
    }

    private fun drawArmor(armor: Int, row: Float) {
        val tint = HUD_COLOR.scaled(readingBrightness(armorChanged))
        val empty = sprites.icon(HUD_LIST, "suit_empty") ?: return
        val full = sprites.icon(HUD_LIST, "suit_full") ?: return

        val [_, emptyWidth, emptyHeight] = empty
        val x = hudWidth * ARMOUR_ACROSS
        val y = row - emptyHeight / 6f
        val missing = max(100 - armor.coerceAtMost(100), 0) / 100f
        drawAdditive(empty, x, y, tint)

        if (missing < 1f) drawAdditive(full, x, y, tint, fromY = missing)
        drawNumber(x + emptyWidth, row, armor, tint)
    }

    private fun drawAmmo(status: Status, digitWidth: Int, digitHeight: Int, row: Float) {
        val [_, _, _, weaponId, _, _, weaponName, clip, ammoByType, weaponList] = status
        val [entryName, ammoType, ammo2Type] = weaponList[weaponId] ?: return

        val weapon = weaponName ?: entryName
        if (ammoType < 0 && ammo2Type < 0) return

        val list = "sprites/$weapon.txt"
        val brightness = max(faded(weaponChanged, AMMO_FADE), LEAST)
        val tint = HUD_COLOR.scaled(brightness)

        val ammo = if (ammoType > 0) ammoByType[ammoType] ?: 0 else null
        val ammo2 = if (ammo2Type > 0) ammoByType[ammo2Type]?.takeIf { it > 0 } else null
        if (ammo != null) {
            val icon = sprites.icon(list, "ammo")
            var iconWidth = 0f
            var iconHeight = 0f
            if (icon != null) {
                val [_, width, height] = icon
                iconWidth = width.toFloat()
                iconHeight = height.toFloat()
            }

            val magazine = clip?.takeIf { it >= 0 }
            val x =
                if (magazine != null) {
                    val start = hudWidth - AMMO_ROOM * digitWidth - iconWidth
                    val afterNumber = drawNumber(start, row, magazine, tint) + digitWidth / 2f
                    val bar = digitWidth / 10f
                    drawBar(afterNumber, row, bar, digitHeight.toFloat(), tint)
                    drawNumber(afterNumber + bar + digitWidth / 2f, row, ammo, tint)
                } else {
                    val start = hudWidth - RESERVE_ROOM * digitWidth - iconWidth
                    drawNumber(start, row, ammo, tint)
                }
            if (icon != null) drawAdditive(icon, x, row - iconHeight / 8f, tint)
        }

        if (ammo2 != null) {
            val icon = sprites.icon(list, "ammo2")
            var iconWidth = 0f
            var iconHeight = 0f
            if (icon != null) {
                val [_, width, height] = icon
                iconWidth = width.toFloat()
                iconHeight = height.toFloat()
            }

            val y = row - digitHeight - digitHeight / 4f
            val start = hudWidth - RESERVE_ROOM * digitWidth - iconWidth
            val x = drawNumber(start, y, ammo2, tint)
            if (icon != null) drawAdditive(icon, x, y - iconHeight / 8f, tint)
        }
    }

    private fun drawCrosshair(weapon: String?, fov: Float, visible: Boolean) {
        if (!visible) return
        val weaponName = weapon ?: return
        val [texture, iconWidth, iconHeight] =
            sprites.crosshair("sprites/$weaponName.txt", fov < 90f) ?: return

        val pixels = floor(hudScale).coerceAtLeast(1f)
        val widthPx = iconWidth * pixels
        val heightPx = iconHeight * pixels
        val left = (this.width / 2f - widthPx / 2f).roundToInt().toFloat()
        val bottom = (this.height / 2f - heightPx / 2f).roundToInt().toFloat()

        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        batch.setColor(Color.WHITE)
        batch.draw(texture, left, bottom, widthPx, heightPx)
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
    }

    private fun drawAdditive(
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
        val bottom = this.height - topDown - visibleHeight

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

    private fun drawBar(x: Float, y: Float, width: Float, height: Float, tint: Color) {
        batch.setColor(tint.r, tint.g, tint.b, 1f)
        batch.draw(
            white,
            x * hudScale,
            this.height - (y + height) * hudScale,
            width * hudScale,
            height * hudScale,
        )
    }

    private fun drawNumber(x: Float, y: Float, value: Int, tint: Color): Float {
        var cursor = x
        val blank = sprites.icon(HUD_LIST, "number_0") ?: return cursor

        val width = blank.width.toFloat()
        val clamped = value.coerceIn(0, 999)
        val hundreds = if (clamped >= 100) clamped / 100 else null
        val tens = if (clamped >= 10) clamped % 100 / 10 else null
        for (digit in listOf(hundreds, tens, clamped % 10)) {
            if (digit != null) {
                sprites.icon(HUD_LIST, "number_$digit")?.let { drawAdditive(it, cursor, y, tint) }
            }
            cursor += width
        }

        return cursor
    }

    private fun readingBrightness(changed: Float): Float {
        val fade = faded(changed, CHANGE_FADE)

        return if (fade > 0f) LEAST + fade / CHANGE_FADE * CHANGE_BOOST else LEAST
    }

    private fun faded(changed: Float, start: Float): Float {
        val since = max(0f, hudTime - changed)

        return max(start - since * FADE_PER_SECOND, 0f)
    }

    private fun updateText(
        chat: List<ChatMessage>,
        kills: List<KillNotice>,
        scoreRows: List<ScoreRow>,
        map: String?,
        players: List<PlayerInfo>,
        serverTime: Float,
    ) {
        updateChat(chat, serverTime)
        updateKillFeed(kills, serverTime)
        if (halfLifeOrAg) updateMiniScoreboard(scoreRows) else miniScoreboardTable.clearChildren()
        updateScoreboard(map, players)
    }

    private fun updateChat(
        messages: List<ChatMessage>,
        serverTime: Float,
    ) {
        val shown = messages.filter { it.time.isFresh(serverTime, 5f) }.takeLast(7)
        chatTable.clearChildren()
        chatTable.top().left()
        chatTable.padLeft(CHAT_LEFT * hudScale)
        chatTable.padTop(
            (SCREEN_HEIGHT - CHAT_BOTTOM_ROOM - CHAT_LINE_HEIGHT * CHAT_ROOM_LINES) * hudScale
        )

        for ([_, sender, text] in shown) {
            val [senderName, senderTeam] = sender.nameAndTeam()
            val parts =
                text.colorizeWithName(
                    TEXT_COLOR,
                    senderName,
                    senderTeam.teamColor(),
                    halfLifeOrAg,
                )

            val label = colorizedTextLabel(parts.toColorizedString(), TEXT_SIZE)
            label.setWrap(true)
            chatTable
                .add(label)
                .width((hudWidth - CHAT_LEFT - CHAT_RIGHT_ROOM) * hudScale)
                .left()
                .row()
        }
    }

    private fun updateKillFeed(kills: List<KillNotice>, serverTime: Float) {
        val shown = kills.filter { it.time.isFresh(serverTime, 6f) }.takeLast(4)
        killFeedTable.clearChildren()
        killFeedTable.top().right()
        killFeedTable.padTop(KILL_TOP * hudScale)
        killFeedTable.padRight(KILL_MARGIN * hudScale)

        for ([_, killer, victim, weapon, teamKill, _] in shown) {
            val row = Table()
            if (killer != null) {
                val [killerName, killerTeam] = killer.nameAndTeam()
                val team = killerTeam.teamColor()
                row.add(
                        colorizedTextLabel(
                            (killerName ?: "").colorize(team, halfLifeOrAg).toColorizedString(),
                            TEXT_SIZE,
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
                    colorizedTextLabel(
                        (victimName ?: "").colorize(team, halfLifeOrAg).toColorizedString(),
                        TEXT_SIZE,
                    )
                )
                .right()

            killFeedTable.add(row).right().height(KILL_STEP * hudScale).row()
        }
    }

    private fun drawMiniBackgrounds(rows: List<ScoreRow>) {
        val shown = rows.take(MINI_ROWS)
        if (shown.isEmpty()) return

        val labelScale = fontScale(TEXT_SIZE)
        val maxFrags = shown.maxOf { textWidth(it.frags.toString(), labelScale) }
        val maxName: Float = shown.maxOf { [name, _, teamNumber] ->
            name.colorize(teamNumber.miniTeamColor(), halfLifeOrAg).fold(0f) { total, part ->
                total + textWidth(part.text, labelScale)
            }
        }

        val heightPx = MINI_ROW_HEIGHT * hudScale
        val rowWidth = (MINI_PADDING * 2f + MINI_GAP) * hudScale + maxFrags + maxName
        val left = MINI_LEFT * hudScale
        val top = MINI_TOP * hudScale

        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shown.forEachIndexed { index, row ->
            val color = row.teamNumber.miniTeamColor()
            batch.setColor(color.r, color.g, color.b, MINI_BACKGROUND_ALPHA / 255f)
            batch.draw(
                white,
                left,
                height - top - (index + 1) * heightPx,
                rowWidth,
                heightPx,
            )
        }
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
    }

    private fun updateMiniScoreboard(rows: List<ScoreRow>) {
        miniScoreboardTable.clearChildren()
        val shown = rows.take(MINI_ROWS)
        if (shown.isEmpty()) return

        val labelScale = fontScale(TEXT_SIZE)
        val fragsText = shown.map { it.frags.toString() }
        val maxFrags = fragsText.maxOf { textWidth(it, labelScale) }
        val maxName: Float = shown.maxOf { [name, _, teamNumber] ->
            name.colorize(teamNumber.miniTeamColor(), halfLifeOrAg).fold(0f) { total, part ->
                total + textWidth(part.text, labelScale)
            }
        }

        val heightPx = MINI_ROW_HEIGHT * hudScale
        val gapPx = MINI_GAP * hudScale
        val padPx = MINI_PADDING * hudScale
        val rowWidth = padPx * 2f + gapPx + maxFrags + maxName

        miniScoreboardTable.top().left()
        miniScoreboardTable.padLeft(MINI_LEFT * hudScale)
        miniScoreboardTable.padTop(MINI_TOP * hudScale)

        shown.forEachIndexed { index, [scoreName, _, teamNumber] ->
            val dim = teamNumber.miniTeamColor().dimmed()
            val row = Table()
            val frags = label(fragsText[index], dim, TEXT_SIZE)
            frags.setAlignment(Align.right)
            val nameLabel =
                colorizedTextLabel(
                    scoreName.colorize(dim, halfLifeOrAg).toColorizedString(),
                    TEXT_SIZE,
                )

            row.add(frags).width(maxFrags).right().padLeft(padPx).padRight(padPx)
            row.add(nameLabel).width(maxName).left().padRight(padPx)
            miniScoreboardTable.add(row).width(rowWidth).height(heightPx).row()
        }
    }

    private fun updateScoreboard(map: String?, players: List<PlayerInfo>) {
        val show = Gdx.input.isKeyPressed(Input.Keys.TAB)
        scoreboardTable.isVisible = show
        if (!show) {
            scoreboardPlayers = null
            return
        }

        if (players == scoreboardPlayers && scoreboardTable.children.size > 0) return
        scoreboardPlayers = players
        scoreboardTable.clearChildren()

        val side = width * SCOREBOARD_SIDE / SCOREBOARD_WIDTH
        val top = SCOREBOARD_TOP * hudScale
        scoreboardTable.padLeft(side).padRight(side).padTop(top).padBottom(top)
        val panelWidth = width - side * 2f
        val panel = Table()
        panel.setBackground(
            TextureRegionDrawable(TextureRegion(white)).tint(Color(0f, 0f, 0f, 140f / 255f))
        )
        panel.pad(12f * hudScale)
        scoreboardTable.add(panel).grow()

        val title =
            colorizedTextLabel(
                (map ?: "SCOREBOARD").colorize(HUD_COLOR, halfLifeOrAg).toColorizedString(),
                8f,
            )
        panel.add(title).colspan(5).left().row()

        val headings = listOf("PLAYER", "TEAM", "FRAGS", "DEATHS")
        panel.add(label("", HUD_COLOR, 6f)).width(panelWidth * 0.05f)
        for ([index, heading] in headings.withIndex()) {
            val cell = label(heading, HUD_COLOR, 6f)
            if (index >= 2) cell.setAlignment(Align.right)
            val share =
                when (index) {
                    0 -> 0.42f
                    1 -> 0.20f
                    2 -> 0.14f
                    3 -> 0.14f
                    else -> 0.05f
                }
            panel.add(cell).width(panelWidth * share).right().padRight(6f * hudScale)
        }
        panel.row()

        val shown =
            players
                .filter { it.name.isNotEmpty() }
                .sortedWith(
                    compareByDescending<PlayerInfo> { it.frags }
                        .thenBy { it.deaths }
                        .thenBy { it.name }
                )
        shown.forEachIndexed { index, [_, _, playerName, _, fragsCount, deathsCount, teamName, _] ->
            val color = teamName.teamColor().dimmed()
            panel.add(label((index + 1).toString(), color, 9.5f)).width(panelWidth * 0.05f)

            val nameLabel =
                colorizedTextLabel(
                    playerName.colorize(color, halfLifeOrAg).toColorizedString(),
                    9.5f,
                )
            panel.add(nameLabel).width(panelWidth * 0.42f).left().padRight(6f * hudScale)
            val teamLabel =
                label((teamName ?: "").colorize(color, halfLifeOrAg).plain(), color, 9.5f)
            panel.add(teamLabel).width(panelWidth * 0.20f).left().padRight(6f * hudScale)
            val fragsLabel = label(fragsCount.toString(), color, 9.5f)
            fragsLabel.setAlignment(Align.right)
            panel.add(fragsLabel).width(panelWidth * 0.14f).right().padRight(6f * hudScale)
            val deathsLabel = label(deathsCount.toString(), color, 9.5f)
            deathsLabel.setAlignment(Align.right)
            panel.add(deathsLabel).width(panelWidth * 0.14f).right()

            panel.row()
        }
    }

    private fun label(text: String, color: Color, rows: Float): Label {
        val style = Label.LabelStyle(font, color)

        return Label(text, style).apply {
            setFontScale(fontScale(rows))
            setAlignment(Align.left)
        }
    }

    private fun colorizedTextLabel(text: String, rows: Float): Label =
        label(text, Color.WHITE, rows)

    private fun fontScale(rows: Float): Float = rows / TEXT_SIZE

    private fun textWidth(text: String, scale: Float): Float = GlyphLayout(font, text).width * scale
}

private fun PlayerInfo?.nameAndTeam(): Pair<String?, String?> {
    if (this == null) return null to null

    val [_, _, name, _, _, _, team, _] = this
    return name to team
}

private fun Float.isFresh(serverTime: Float, seconds: Float): Boolean {
    if (serverTime <= 0f) return true

    val age = serverTime - this
    return age >= -0.05f && age <= seconds
}

private fun FreeTypeFontGenerator.createHudFont(size: Int): BitmapFont {
    val parameter =
        FreeTypeFontParameter().apply {
            this.size = size
            kerning = true
            minFilter = Texture.TextureFilter.Linear
            magFilter = Texture.TextureFilter.Linear
        }

    return generateFont(parameter).apply {
        data.markupEnabled = true
        setUseIntegerPositions(false)
    }
}

private fun whiteTexture(): Texture {
    val pixmap = Pixmap(1, 1, Pixmap.Format.RGBA8888)
    pixmap.drawPixel(0, 0, 0xFFFFFFFF.toInt())

    val texture = Texture(pixmap)
    pixmap.dispose()
    return texture
}
