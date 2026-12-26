package io.github.nanamochi.gsdem.ui.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.List as Scene2dList
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.Value
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.Array as GdxArray
import io.github.nanamochi.gsdem.ui.i18n.Localization
import io.github.nanamochi.gsdem.ui.theme.textButton
import java.nio.file.Files
import java.nio.file.Path

/** Folder browser overlay used by Settings. */
internal class FolderPicker
private constructor(
    private val stage: Stage,
    skin: Skin,
    localization: Localization,
    startDirectory: Path,
    private val onChoose: (Path) -> Unit,
) : Table() {
    private var currentDir = startDirectory
    private val pathLabel = Label("", skin, "hint").apply { setWrap(true) }
    private val fileList = FolderList(skin)

    init {
        setFillParent(true)
        center()
        background = skin.getDrawable("overlay")
        touchable = Touchable.enabled

        val innerTable =
            Table(skin).apply {
                background("card")
                pad(12f)
            }
        innerTable
            .add(Label(localization["folderPicker.title"], skin, "title"))
            .center()
            .padBottom(10f)
            .row()
        innerTable.add(pathLabel).growX().padBottom(10f).row()

        val fileScroll =
            ScrollPane(fileList, skin).apply {
                setScrollingDisabled(true, false)
                setOverscroll(false, false)
                setFlickScroll(false)
                fadeScrollBars = false
            }
        innerTable.add(fileScroll).grow().row()

        fileList.selection.programmaticChangeEvents = false
        fileList.addListener(
            object : ClickListener() {
                override fun clicked(
                    event: InputEvent?,
                    x: Float,
                    y: Float,
                ) {
                    if (tapCount != 2) return
                    val selected = fileList.selected ?: return
                    changeDirectory(selected.path)
                }
            }
        )

        val cancelButton = skin.textButton(localization["folderPicker.cancel"])
        cancelButton.addListener(
            object : ClickListener() {
                override fun clicked(
                    event: InputEvent?,
                    x: Float,
                    y: Float,
                ) {
                    remove()
                }
            }
        )
        val selectButton = skin.textButton(localization["folderPicker.select"])
        selectButton.addListener(
            object : ClickListener() {
                override fun clicked(
                    event: InputEvent?,
                    x: Float,
                    y: Float,
                ) {
                    chooseCurrent()
                }
            }
        )

        val bottomTable = Table()
        bottomTable.add(cancelButton).growX().fillX().padRight(8f)
        bottomTable.add(selectButton).growX().fillX()
        innerTable.add(bottomTable).growX().padTop(12f).row()

        add(innerTable)
            .width(Value.percentWidth(0.75f, this))
            .height(Value.percentHeight(0.6f, this))
        changeDirectory(startDirectory)
    }

    companion object {
        fun open(
            stage: Stage,
            skin: Skin,
            localization: Localization,
            startDirectory: String,
            onChoose: (Path) -> Unit,
        ) {
            val picker =
                FolderPicker(
                    stage,
                    skin,
                    localization,
                    initialDirectory(startDirectory),
                    onChoose,
                )
            stage.addActor(picker)
            picker.toFront()
        }

        private fun initialDirectory(startDirectory: String): Path {
            val parsed =
                startDirectory
                    .trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let {
                        runCatching { Path.of(it).toAbsolutePath().normalize() }.getOrNull()
                    }
            if (parsed != null) {
                if (Files.isDirectory(parsed)) return parsed
                val parent = parsed.parent
                if (parent != null && Files.isDirectory(parent)) return parent
            }
            val home =
                System.getProperty("user.home")?.let {
                    runCatching { Path.of(it).toAbsolutePath().normalize() }.getOrNull()
                }
            if (home != null && Files.isDirectory(home)) return home

            return Path.of("").toAbsolutePath()
        }
    }

    private fun changeDirectory(directory: Path) {
        currentDir = directory.toAbsolutePath().normalize()
        pathLabel.setText(currentDir.toString())

        val items = GdxArray<FolderItem>()
        currentDir.parent?.let { items.add(FolderItem("..", it)) }
        for (child in directories(currentDir)) {
            val name = child.fileName?.toString() ?: child.toString()
            items.add(FolderItem(name, child))
        }
        fileList.selected = null
        fileList.setItems(items)
    }

    private fun chooseCurrent() {
        val chosen = currentDir
        remove()
        onChoose(chosen)
    }

    private fun directories(directory: Path): List<Path> =
        try {
            Files.list(directory).use { stream ->
                stream
                    .filter {
                        Files.isDirectory(it) &&
                            !runCatching { Files.isHidden(it) }.getOrDefault(false)
                    }
                    .map { it.toAbsolutePath().normalize() }
                    .toList()
                    .sortedBy { it.fileName.toString().lowercase() }
            }
        } catch (_: Exception) {
            emptyList()
        }

    private class FolderItem(
        val label: String,
        val path: Path,
    ) {
        override fun toString(): String = label
    }

    private class FolderList(skin: Skin) : Scene2dList<FolderItem>(skin) {
        private val folderColor = Color(1f, 0.86f, 0.5f, 1f)
        private val savedColor = Color()

        override fun drawItem(
            batch: Batch,
            font: BitmapFont,
            index: Int,
            item: FolderItem,
            x: Float,
            y: Float,
            width: Float,
        ): GlyphLayout {
            savedColor.set(font.color)

            font.color = folderColor
            val layout = super.drawItem(batch, font, index, item, x, y, width)
            font.color = savedColor

            return layout
        }
    }
}
