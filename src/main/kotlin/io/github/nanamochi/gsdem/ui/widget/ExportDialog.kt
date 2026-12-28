package io.github.nanamochi.gsdem.ui.widget

import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Slider
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.ui.Value
import io.github.nanamochi.gsdem.export.DEFAULT_FPS
import io.github.nanamochi.gsdem.export.DEFAULT_SIZE
import io.github.nanamochi.gsdem.export.ExportAvailability
import io.github.nanamochi.gsdem.export.ExportBackend
import io.github.nanamochi.gsdem.export.ExportPlan
import io.github.nanamochi.gsdem.export.ExportRequest
import io.github.nanamochi.gsdem.export.ffmpeg.EncodingPreset
import io.github.nanamochi.gsdem.ui.i18n.Localization
import io.github.nanamochi.gsdem.ui.input.onChange
import io.github.nanamochi.gsdem.ui.input.onClick
import io.github.nanamochi.gsdem.ui.theme.textButton
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

private val ASPECT_PRESETS =
    mapOf(
        // 4:3
        Aspect.FourThree to
            listOf(
                ResolutionPreset(640, 480),
                ResolutionPreset(800, 600),
                ResolutionPreset(1024, 768),
                ResolutionPreset(1280, 960),
                ResolutionPreset(1400, 1050),
                ResolutionPreset(1600, 1200),
                ResolutionPreset(1920, 1440),
                ResolutionPreset(2048, 1536),
            ),
        // 16:9
        Aspect.Wide to
            listOf(
                ResolutionPreset(640, 360),
                ResolutionPreset(854, 480),
                ResolutionPreset(1280, 720),
                ResolutionPreset(1600, 900),
                ResolutionPreset(1920, 1080),
                ResolutionPreset(2560, 1440),
                ResolutionPreset(3200, 1800),
                ResolutionPreset(3840, 2160),
                ResolutionPreset(5120, 2880),
                ResolutionPreset(7680, 4320),
            ),
        // Ultrawide
        Aspect.UltraWide to
            listOf(
                ResolutionPreset(2560, 1080),
                ResolutionPreset(3440, 1440),
                ResolutionPreset(3840, 1080),
                ResolutionPreset(3840, 1600),
                ResolutionPreset(5120, 1440),
                ResolutionPreset(5120, 2160),
                ResolutionPreset(7680, 2160),
                ResolutionPreset(7680, 3200),
            ),
        // Custom
        Aspect.Custom to emptyList(),
    )

internal class ExportDialog
private constructor(
    private val stage: Stage,
    private val skin: Skin,
    private val localization: Localization,
    private val duration: Double,
    defaultPath: Path,
    private val currentTime: () -> Double,
    private val onDismiss: () -> Unit,
    private val onStart: (ExportRequest, Pair<Int, Int>) -> Unit,
) : Table() {
    private val outputField = TextField(defaultPath.toString(), skin)
    private val fpsField = TextField(DEFAULT_FPS.toString(), skin)
    private val widthField = TextField(DEFAULT_SIZE.first.toString(), skin)
    private val heightField = TextField(DEFAULT_SIZE.second.toString(), skin)
    private val errorLabel = Label("", skin, "error").apply { isVisible = false }
    private var backends = listOf(ExportBackend.CPU)
    private val backendBox = SelectBox<String>(skin)
    private val sliderMax = duration.toFloat().coerceAtLeast(0.01f)
    private val aspectBox: SelectBox<String>
    private val presetBox: SelectBox<String>
    private val fromSlider: Slider
    private val toSlider: Slider
    private val fromLabel: Label
    private val toLabel: Label
    private val summaryLabel: Label
    private var syncing = false
    private var dismissed = false

    init {
        ExportAvailability.prefetch()
        backends = availableBackends()
        setFillParent(true)
        center()
        background = skin.getDrawable("overlay")
        touchable = Touchable.enabled

        val inner =
            Table(skin).apply {
                background("card")
                pad(16f)
                defaults().left().pad(4f)
            }
        inner
            .add(Label(localization["export.title"], skin, "title"))
            .colspan(2)
            .padBottom(12f)
            .row()

        inner.add(Label(localization["export.output"], skin, "hint")).top()
        val outputRow = Table()
        outputRow.add(outputField).growX().minWidth(280f).padRight(8f)
        outputRow
            .add(
                skin.textButton(localization["common.browse"], small = true).apply {
                    onClick { browseOutput() }
                }
            )
            .right()
        inner.add(outputRow).growX().fillX().row()

        inner
            .add(Label(localization["export.range"], skin, "section"))
            .colspan(2)
            .padTop(12f)
            .padBottom(2f)
            .row()
        summaryLabel = Label("", skin, "hint")
        val wholeButton =
            skin.textButton(localization["export.whole"], small = true).apply {
                onClick { applyRange(0.0, duration, true) }
            }
        val rangeHeader = Table()
        rangeHeader.add(summaryLabel).growX().fillX().left()
        rangeHeader.add(wholeButton).right()
        inner.add(rangeHeader).colspan(2).growX().fillX().row()

        fromSlider = newRangeSlider()
        toSlider = newRangeSlider().apply { value = sliderMax }
        fromLabel = Label("", skin, "control")
        toLabel = Label("", skin, "control")
        fromSlider.onChange {
            if (!syncing) {
                applyRange(fromSlider.value.toDouble(), toSlider.value.toDouble(), true)
            }
        }
        toSlider.onChange {
            if (!syncing) {
                applyRange(fromSlider.value.toDouble(), toSlider.value.toDouble(), false)
            }
        }
        inner
            .add(
                rangeRow(
                    localization["export.from"],
                    fromSlider,
                    fromLabel,
                ) {
                    applyRange(currentTime(), toSlider.value.toDouble(), true)
                }
            )
            .colspan(2)
            .growX()
            .fillX()
            .row()
        inner
            .add(
                rangeRow(
                    localization["export.to"],
                    toSlider,
                    toLabel,
                ) {
                    applyRange(fromSlider.value.toDouble(), currentTime(), false)
                }
            )
            .colspan(2)
            .growX()
            .fillX()
            .row()

        inner
            .add(Label(localization["export.resolution"], skin, "section"))
            .colspan(2)
            .padTop(12f)
            .padBottom(2f)
            .row()

        val aspectLabels =
            Aspect.entries.map { aspect ->
                when (aspect) {
                    Aspect.FourThree -> "4:3"
                    Aspect.Wide -> "16:9"
                    Aspect.UltraWide -> localization["export.aspect.ultrawide"]
                    Aspect.Custom -> localization["export.aspect.custom"]
                }
            }
        aspectBox = SelectBox(skin)
        aspectBox.setItems(*aspectLabels.toTypedArray())
        aspectBox.selectedIndex = Aspect.Wide.ordinal
        presetBox = SelectBox(skin)
        inner.add(Label(localization["export.aspect"], skin, "hint"))
        val selectors = Table()
        selectors.add(aspectBox).growX().minWidth(130f).padRight(8f)
        selectors.add(presetBox).growX().minWidth(130f)
        inner.add(selectors).growX().fillX().row()

        val dimensionRow = Table()
        dimensionRow.add(Label(localization["export.width"], skin, "hint")).padRight(6f)
        dimensionRow.add(widthField).width(80f).padRight(12f)
        dimensionRow.add(Label(localization["export.height"], skin, "hint")).padRight(6f)
        dimensionRow.add(heightField).width(80f)
        inner.add(Label(localization["export.size"], skin, "hint"))
        inner.add(dimensionRow).growX().fillX().row()

        aspectBox.onChange {
            if (!syncing) selectAspect(aspectBox.selectedIndex)
        }
        presetBox.onChange {
            if (!syncing) selectPreset()
        }

        inner.add(Label(localization["export.fps"], skin, "hint"))
        inner.add(fpsField).growX().fillX().row()

        inner.add(Label(localization["export.encoder"], skin, "hint"))
        backendBox.setItems(*backends.map { localization[it.labelKey] }.toTypedArray())
        backendBox.selectedIndex = 0
        inner.add(backendBox).growX().fillX().row()

        inner.add(errorLabel).colspan(2).growX().padTop(8f).row()

        val buttons = Table()
        buttons
            .add(
                skin.textButton(localization["export.start"]).apply {
                    onClick { submit() }
                }
            )
            .growX()
            .fillX()
            .padRight(8f)
        buttons
            .add(
                skin.textButton(localization["export.cancel"]).apply {
                    onClick { dismiss() }
                }
            )
            .growX()
            .fillX()
        inner.add(buttons).colspan(2).growX().fillX().padTop(12f).row()

        add(inner).width(Value.percentWidth(0.78f, this)).pad(12f)
        selectAspect(Aspect.Wide.ordinal)
        refreshRange()
    }

    fun dismiss() {
        if (dismissed) return

        dismissed = true
        remove()
        onDismiss()
    }

    override fun act(delta: Float) {
        super.act(delta)
        refreshBackends()
    }

    private fun availableBackends(): List<ExportBackend> =
        ExportBackend.entries.filter {
            it == ExportBackend.CPU || ExportAvailability.cached(it) == true
        }

    private fun refreshBackends() {
        val available = availableBackends()
        if (available == backends) return

        val selected = backends.getOrNull(backendBox.selectedIndex)
        backends = available
        backendBox.setItems(*backends.map { localization[it.labelKey] }.toTypedArray())
        backendBox.selectedIndex =
            if (selected != null) backends.indexOf(selected).coerceAtLeast(0) else 0
    }

    private fun newRangeSlider(): Slider = Slider(0f, sliderMax, 0.01f, false, skin)

    private fun rangeRow(
        label: String,
        slider: Slider,
        valueLabel: Label,
        useCurrent: () -> Unit,
    ): Table {
        val row = Table()
        row.add(Label(label, skin, "hint")).width(72f)
        row.add(slider).growX().fillX().minWidth(160f).padRight(8f)
        row.add(valueLabel).width(64f).padRight(8f)
        row.add(
                skin.textButton(localization["export.useCurrent"], small = true).apply {
                    onClick { useCurrent() }
                }
            )
            .right()

        return row
    }

    private fun applyRange(
        fromValue: Double,
        toValue: Double,
        movingFrom: Boolean,
    ) {
        val maximum = duration.coerceAtLeast(0.0)
        var from = fromValue.coerceIn(0.0, maximum)
        var to = toValue.coerceIn(0.0, maximum)
        val gap = minOf(0.1, maximum)
        if (gap > 0.0 && to - from < gap) {
            if (movingFrom) {
                from = from.coerceAtMost(maximum - gap)
                to = minOf(maximum, from + gap)
            } else {
                to = to.coerceAtLeast(gap)
                from = (to - gap).coerceAtLeast(0.0)
            }
        }
        if (maximum == 0.0) {
            from = 0.0
            to = 0.0
        }

        syncing = true
        fromSlider.value = from.toFloat().coerceIn(0f, sliderMax)
        toSlider.value = to.toFloat().coerceIn(0f, sliderMax)
        syncing = false

        refreshRange()
    }

    private fun refreshRange() {
        val from = sliderSeconds(fromSlider)
        val to = sliderSeconds(toSlider)
        fromLabel.setText(formatTime(from))
        toLabel.setText(formatTime(to))
        summaryLabel.setText(
            localization.format(
                "export.rangeSummary",
                formatTime(from),
                formatTime(to),
                formatTime((to - from).coerceAtLeast(0.0)),
            )
        )
    }

    private fun sliderSeconds(slider: Slider): Double {
        val raw = slider.value.toDouble().coerceIn(0.0, duration.coerceAtLeast(0.0))

        return ((raw * 1000.0).roundToInt() / 1000.0).coerceAtMost(duration.coerceAtLeast(0.0))
    }

    private fun selectAspect(index: Int) {
        val aspect = Aspect.entries.getOrNull(index) ?: return
        val presets = ASPECT_PRESETS.getValue(aspect)
        syncing = true
        if (aspect == Aspect.Custom || presets.isEmpty()) {
            presetBox.setItems(localization["export.resolution.custom"])
            presetBox.selectedIndex = 0
            presetBox.isDisabled = true
            widthField.isDisabled = false
            heightField.isDisabled = false
        } else {
            presetBox.setItems(*presets.map { it.toString() }.toTypedArray())
            presetBox.selectedIndex = 0
            presetBox.isDisabled = false
            widthField.isDisabled = true
            heightField.isDisabled = true
            applyPreset(presets[presetBox.selectedIndex])
        }
        syncing = false
    }

    private fun selectPreset() {
        val aspect = Aspect.entries.getOrNull(aspectBox.selectedIndex) ?: return
        if (aspect == Aspect.Custom) return

        val presets = ASPECT_PRESETS.getValue(aspect)
        val preset = presets.getOrNull(presetBox.selectedIndex) ?: return

        applyPreset(preset)
    }

    private fun applyPreset(preset: ResolutionPreset) {
        widthField.text = preset.width.toString()
        heightField.text = preset.height.toString()
    }

    private fun browseOutput() {
        val current = runCatching {
            Path.of(outputField.text.trim()).toAbsolutePath().normalize()
        }
            .getOrNull()
        val start =
            current?.parent?.takeIf { Files.isDirectory(it) } ?: Path.of("").toAbsolutePath()
        val fileName = current?.fileName?.toString()?.takeIf { it.isNotBlank() } ?: "demo.mp4"
        FolderPicker.open(stage, skin, localization, start.toString()) { folder ->
            outputField.text = folder.resolve(fileName).toAbsolutePath().normalize().toString()
        }
    }

    private fun submit() {
        val rawPath = outputField.text.trim()
        if (rawPath.isEmpty()) {
            fail(localization["export.error.path"])
            return
        }

        val path =
            try {
                Path.of(rawPath).toAbsolutePath().normalize()
            } catch (_: Exception) {
                fail(localization["export.error.path"])
                return
            }

        if (EncodingPreset.forPath(path) == null) {
            fail(localization["export.error.format"])
            return
        }

        val from = sliderSeconds(fromSlider)
        val to = sliderSeconds(toSlider)
        if (to <= from) {
            fail(localization["export.error.to"])
            return
        }

        val fps = fpsField.text.trim().toDoubleOrNull()
        if (fps == null || !fps.isFinite() || fps <= 0.0) {
            fail(localization["export.error.fps"])
            return
        }

        val backend = backends.getOrNull(backendBox.selectedIndex)
        if (backend == null) {
            fail(localization["export.error.encoder"])
            return
        }
        if (
            backend == ExportBackend.VAAPI &&
                (fps < 1.0 || fps > Int.MAX_VALUE || fps != floor(fps))
        ) {
            fail(localization["export.error.vaapiFps"])
            return
        }

        val width = widthField.text.trim().toIntOrNull()
        val height = heightField.text.trim().toIntOrNull()
        if (width == null || height == null) {
            fail(localization["export.error.size"])
            return
        }

        val size = width to height
        try {
            ExportPlan.requireEvenSize(size)
        } catch (_: IllegalArgumentException) {
            fail(localization["export.error.size"])
            return
        }

        val request =
            try {
                ExportRequest(path, from, to, fps, backend)
            } catch (_: IllegalArgumentException) {
                fail(localization["export.error.range"])
                return
            }

        try {
            ExportPlan.resolve(request, duration)
        } catch (failure: IllegalArgumentException) {
            fail(failure.message ?: localization["export.error.range"])
            return
        }

        if (Files.exists(path)) {
            fail(localization["export.error.exists"])
            return
        }

        dismissed = true
        remove()
        onDismiss()
        onStart(request, size)
    }

    private fun fail(message: String) {
        errorLabel.setText(message)
        errorLabel.isVisible = true
    }

    private fun formatTime(seconds: Double): String {
        val tenths = (seconds.coerceAtLeast(0.0) * 10.0).roundToInt()
        val minutes = tenths / 600
        val secs = (tenths % 600) / 10
        val fraction = tenths % 10

        return String.format(Locale.ROOT, "%d:%02d.%d", minutes, secs, fraction)
    }

    companion object {
        fun open(
            stage: Stage,
            skin: Skin,
            localization: Localization,
            duration: Double,
            defaultPath: Path,
            currentTime: () -> Double,
            onDismiss: () -> Unit,
            onStart: (ExportRequest, Pair<Int, Int>) -> Unit,
        ): ExportDialog {
            val dialog =
                ExportDialog(
                    stage,
                    skin,
                    localization,
                    duration,
                    defaultPath,
                    currentTime,
                    onDismiss,
                    onStart,
                )
            stage.addActor(dialog)
            dialog.toFront()

            return dialog
        }
    }
}

private enum class Aspect {
    FourThree,
    Wide,
    UltraWide,
    Custom,
}

private data class ResolutionPreset(
    val width: Int,
    val height: Int,
) {
    override fun toString(): String = "${width}x$height"
}
