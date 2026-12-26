package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.ui.Value
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import io.github.nanamochi.gsdem.ui.GsdemGame
import io.github.nanamochi.gsdem.ui.theme.textButton
import io.github.nanamochi.gsdem.ui.util.DemoFile
import io.github.nanamochi.gsdem.ui.util.DemoScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class Column(val titleKey: String) {
    Name("home.column.name"),
    Map("home.column.map"),
    Mod("home.column.mod"),
    Protocol("home.column.protocol"),
    Date("home.column.date"),
    Type("home.column.type"),
}

internal class HomeScreen(game: GsdemGame) : BaseScreen(game) {
    private var demos: List<DemoFile> = emptyList()
    private var loading = true
    private var disposed = false
    private val scanScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sortColumn = Column.Date
    private var descending = true
    private val rowsTable =
        Table().apply {
            top()
            defaults().growX().left()
        }
    private val countLabel = Label("", skin)
    private val mapWidth = Value.percentWidth(0.15f, root)
    private val modWidth = Value.percentWidth(0.08f, root)
    private val protocolWidth = Value.percentWidth(0.075f, root)
    private val dateWidth = Value.percentWidth(0.17f, root)
    private val typeWidth = Value.percentWidth(0.06f, root)

    init {
        root.pad(0f)

        val top =
            Table().apply {
                top()
                defaults().growX().left()
            }
        top.add(Label(localization["home.title"], skin, "title")).left().pad(10f).row()

        if (game.settings.installDirectory == null) {
            top.add(Label(localization["home.setInstall"], skin, "warning"))
                .left()
                .pad(10f, 10f, 4f, 10f)
                .row()
        }

        top.add(rowsTable).growX().fillX().row()
        rebuildRows()

        val scroll =
            ScrollPane(top, skin).apply {
                setScrollingDisabled(true, false)
                setOverscroll(false, false)
                setFlickScroll(false)
                fadeScrollBars = false
            }

        val bottom = Table().apply { pad(10f) }
        bottom.add(countLabel).left().growX()
        bottom
            .add(button(localization["home.settings"]) { schedule { game.showSettings() } })
            .right()

        root.add(scroll).grow().row()
        root.add(bottom).growX().row()

        // scan demos off the UI thread, then update the table on the render thread
        scanScope.launch {
            val scanned = DemoScanner.find(game.settings.demoFolders)
            if (!isActive) return@launch

            Gdx.app.postRunnable {
                if (disposed) return@postRunnable

                demos = scanned
                loading = false
                rebuildRows()
            }
        }
    }

    override fun dispose() {
        disposed = true
        scanScope.cancel()
        super.dispose()
    }

    private fun rebuildRows() {
        if (loading) {
            rowsTable.add(Label(localization["home.loading"], skin, "hint")).pad(10f).left().row()
            countLabel.setText("")
            return
        }

        rowsTable.clearChildren()
        if (demos.isEmpty()) {
            val message =
                if (game.settings.demoFolders.isEmpty()) localization["home.noFolders"]
                else localization["home.noDemos"]
            rowsTable.add(Label(message, skin, "hint")).pad(10f).left().row()
            countLabel.setText(localization.format("home.demoCount", 0))
            return
        }

        rowsTable.add(headerRow()).growX().fillX().row()
        orderedDemos().forEachIndexed { index, demo ->
            rowsTable.add(demoRow(demo, index)).growX().fillX().row()
        }
        countLabel.setText(localization.format("home.demoCount", demos.size))
    }

    private fun headerRow(): Table {
        val row =
            Table(skin).apply {
                background("alternate-row")
                touchable = Touchable.enabled
                pad(4f, 10f, 4f, 10f)
            }
        row.add(header(Column.Name)).left().growX().fillX().minWidth(0f)
        row.add(header(Column.Map)).left().width(mapWidth).fillX()
        row.add(header(Column.Mod)).left().width(modWidth).fillX()
        row.add(header(Column.Protocol)).left().width(protocolWidth).fillX()
        row.add(header(Column.Date)).left().width(dateWidth).fillX()
        row.add(header(Column.Type)).left().width(typeWidth).fillX()

        return row
    }

    private fun header(column: Column): TextButton {
        val styleName = if (column == sortColumn) "column-header-selected" else "column-header"
        val arrow = if (column == sortColumn) (if (descending) " ▼" else " ▲") else ""

        return skin.textButton(localization[column.titleKey] + arrow, styleName).apply {
            pad(2f, 0f, 2f, 0f)
            addListener(
                object : ClickListener() {
                    override fun clicked(
                        event: InputEvent?,
                        x: Float,
                        y: Float,
                    ) {
                        sortBy(column)
                    }
                }
            )
        }
    }

    private fun demoRow(
        demo: DemoFile,
        index: Int,
    ): Table {
        val row =
            Table(skin).apply {
                background(if (index % 2 == 1) "alternate-row" else "background")
                touchable = Touchable.enabled
                pad(6f, 10f, 6f, 10f)
            }
        row.add(cellLabel(demo.name, "default")).left().growX().fillX().minWidth(0f)
        row.add(cellLabel(demo.mapName.ifEmpty { "?" }, "hint")).left().width(mapWidth).fillX()
        row.add(cellLabel(demo.gameDirectory.ifEmpty { "?" }, "hint"))
            .left()
            .width(modWidth)
            .fillX()
        row.add(cellLabel(demo.networkProtocol.toString(), "hint"))
            .left()
            .width(protocolWidth)
            .fillX()
        row.add(cellLabel(demo.recordedAtText ?: "", "hint")).left().width(dateWidth).fillX()
        row.add(cellLabel(demo.kind, "hint")).left().width(typeWidth).fillX()
        row.addListener(
            object : ClickListener() {
                override fun clicked(
                    event: InputEvent?,
                    x: Float,
                    y: Float,
                ) {
                    schedule { game.openDemo(demo.path) }
                }
            }
        )

        return row
    }

    private fun cellLabel(
        text: String,
        styleName: String,
    ): Label =
        Label(text, skin, styleName).apply {
            touchable = Touchable.disabled
            setEllipsis(true)
        }

    private fun sortBy(column: Column) {
        if (sortColumn == column) {
            descending = !descending
        } else {
            sortColumn = column
            descending = column == Column.Date
        }
        rebuildRows()
    }

    private fun orderedDemos(): List<DemoFile> = demos.sortedWith { left, right ->
        val order =
            when (sortColumn) {
                Column.Name -> compareText(left.name, right.name)
                Column.Map -> compareText(left.mapName, right.mapName)
                Column.Mod -> compareText(left.gameDirectory, right.gameDirectory)
                Column.Protocol -> left.networkProtocol.compareTo(right.networkProtocol)
                Column.Date -> compareDates(left, right)
                Column.Type -> left.hltv.compareTo(right.hltv)
            }
        when {
            sortColumn == Column.Date && (left.recordedAt == null) != (right.recordedAt == null) ->
                if (left.recordedAt == null) 1 else -1
            order == 0 -> compareText(left.name, right.name)
            descending -> -order
            else -> order
        }
    }

    private fun compareText(
        left: String,
        right: String,
    ): Int = String.CASE_INSENSITIVE_ORDER.compare(left, right)

    private fun compareDates(
        left: DemoFile,
        right: DemoFile,
    ): Int =
        when {
            left.recordedAt == null && right.recordedAt == null -> 0
            left.recordedAt == null -> 1
            right.recordedAt == null -> -1
            else -> left.recordedAt.compareTo(right.recordedAt)
        }
}
