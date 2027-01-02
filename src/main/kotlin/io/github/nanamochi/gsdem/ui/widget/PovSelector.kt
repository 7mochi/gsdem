package io.github.nanamochi.gsdem.ui.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.utils.Align
import io.github.nanamochi.gsdem.simulation.state.PlayerInfo
import io.github.nanamochi.gsdem.ui.hud.colorize
import io.github.nanamochi.gsdem.ui.hud.plain
import io.github.nanamochi.gsdem.ui.i18n.Localization
import io.github.nanamochi.gsdem.ui.input.onChange
import io.github.nanamochi.gsdem.ui.input.onClick
import io.github.nanamochi.gsdem.ui.theme.textButton

internal class PovSelector(
    skin: Skin,
    private val localization: Localization,
    private val onSelect: (Int?) -> Unit,
    private val onActivity: () -> Unit,
) : Table(skin) {
    private val previousButton = iconButton(skin, "◀", -1)
    private val nextButton = iconButton(skin, "▶", 1)
    private val selectBox = SelectBox<PovChoice>(skin, "control")
    private var choices: List<PovChoice> = emptyList()
    private var selectedEntity: Int? = null
    private var syncing = false
    private var lastPlayers: List<PlayerInfo>? = null
    private var lastSpectatorEntities: Set<Int>? = null
    private var lastLocalEntity = 0
    private var lastHltv = false

    init {
        add(Label(localization["viewer.pov"], skin, "hint")).padRight(6f)
        add(previousButton).size(28f)
        add(selectBox).width(170f).padLeft(4f).padRight(4f)
        add(nextButton).size(28f)
        selectBox.onChange {
            if (!syncing) {
                select(selectBox.selected?.entity)
            }
        }
    }

    fun update(
        players: List<PlayerInfo>,
        spectatorEntities: Set<Int>,
        localEntity: Int,
        hltv: Boolean,
    ) {
        if (
            players == lastPlayers &&
                spectatorEntities == lastSpectatorEntities &&
                localEntity == lastLocalEntity &&
                hltv == lastHltv
        ) {
            return
        }

        lastPlayers = players
        lastSpectatorEntities = spectatorEntities
        lastLocalEntity = localEntity
        lastHltv = hltv

        val updated = ArrayList<PovChoice>(players.size + 1)
        updated.add(
            PovChoice(
                null,
                localization[if (hltv) "viewer.pov.hltv" else "viewer.pov.recorder"],
            ),
        )
        for (player in players.sortedBy { it.name.lowercase() }) {
            val entity = player.slot + 1
            if (
                entity == localEntity ||
                    entity in spectatorEntities ||
                    player.hltv ||
                    player.name.isBlank()
            ) {
                continue
            }
            updated.add(
                PovChoice(
                    entity,
                    player.name.colorize(Color.WHITE, true).plain(),
                ),
            )
        }
        val activeEntity = selectedEntity?.takeIf { entity -> updated.any { it.entity == entity } }
        val reset = activeEntity != selectedEntity
        selectedEntity = activeEntity
        if (updated == choices && !reset) return

        choices = updated
        syncing = true
        selectBox.setItems(*updated.toTypedArray())
        selectBox.selectedIndex =
            updated.indexOfFirst { it.entity == selectedEntity }.coerceAtLeast(0)
        syncing = false
        previousButton.isDisabled = updated.size <= 1
        nextButton.isDisabled = updated.size <= 1

        if (reset) onSelect(selectedEntity)
    }

    fun cycle(step: Int) {
        if (choices.size <= 1) return

        val current = choices.indexOfFirst { it.entity == selectedEntity }.coerceAtLeast(0)
        val next = Math.floorMod(current + step, choices.size)
        select(choices[next].entity)
    }

    fun selectedName(): String? = choices.firstOrNull { it.entity == selectedEntity }?.label

    private fun select(entity: Int?) {
        if (entity == selectedEntity) return

        selectedEntity = entity
        syncing = true
        selectBox.selectedIndex =
            choices.indexOfFirst { it.entity == selectedEntity }.coerceAtLeast(0)
        syncing = false
        onActivity()
        onSelect(selectedEntity)
    }

    private fun iconButton(
        skin: Skin,
        text: String,
        step: Int,
    ): TextButton =
        skin.textButton(text, "icon", small = true).apply {
            label.setAlignment(Align.center)
            onClick { cycle(step) }
        }

    private data class PovChoice(val entity: Int?, val label: String) {
        override fun toString(): String = label
    }
}
