package io.github.nanamochi.gsdem.ui.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.InputMultiplexer
import com.badlogic.gdx.ScreenAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.ProgressBar
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.ScreenUtils
import com.badlogic.gdx.utils.viewport.ExtendViewport
import io.github.nanamochi.gsdem.VideoExportCancelled
import io.github.nanamochi.gsdem.dem.demo.types.Header
import io.github.nanamochi.gsdem.export.DEFAULT_SIZE
import io.github.nanamochi.gsdem.export.ExportPlan
import io.github.nanamochi.gsdem.export.ExportRequest
import io.github.nanamochi.gsdem.export.ExportRunner
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Bsp
import io.github.nanamochi.gsdem.graphics.world.World
import io.github.nanamochi.gsdem.graphics.world.WorldRenderer
import io.github.nanamochi.gsdem.simulation.PresentedScene
import io.github.nanamochi.gsdem.simulation.Simulation
import io.github.nanamochi.gsdem.simulation.state.Status
import io.github.nanamochi.gsdem.ui.Playback
import io.github.nanamochi.gsdem.ui.hud.Hud
import io.github.nanamochi.gsdem.ui.hud.HudProfile
import io.github.nanamochi.gsdem.ui.hud.scoreboard.ScoreboardStyle
import io.github.nanamochi.gsdem.ui.i18n.Localization
import io.github.nanamochi.gsdem.ui.input.onClick
import io.github.nanamochi.gsdem.ui.theme.textButton
import io.github.nanamochi.gsdem.ui.util.Format
import io.github.nanamochi.gsdem.ui.widget.ExportDialog
import io.github.nanamochi.gsdem.ui.widget.PlaybackControls
import io.github.nanamochi.gsdem.ui.widget.PovSelector
import io.github.nanamochi.gsdem.ui.widget.TimelinePreview
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.math.roundToInt

private const val INDEX_SLICE = 1000

/** Renders the demo + HUD */
internal class ViewerScreen(
    install: Path,
    private val demo: Path,
    private val skin: Skin,
    private val localization: Localization,
    hudScale: Float = 1f,
    scoreboardStyle: ScoreboardStyle = ScoreboardStyle.Auto,
    private val fov: Float = 90f,
    exportRequest: ExportRequest? = null,
    exportSize: Pair<Int, Int>? = null,
    private val onExportFinished: ((Throwable?) -> Unit)? = null,
    private val onBack: () -> Unit,
) : ScreenAdapter() {
    private val background = Color(skin.get("viewport-color", Color::class.java))
    private val simulation = Simulation(demo)
    private val playback = Playback(simulation)
    private val content = simulation.header.openContent(install)
    private val renderer = simulation.header.openRenderer(content, background)
    private val profile = HudProfile.from(simulation.header, scoreboardStyle)
    private val hud = Hud(content, profile, localization, hudScale)
    private val overlayStage = Stage(ExtendViewport(960f, 720f))
    private val headlessExport = exportRequest != null
    private var followedEntity: Int? = null
    private val preview =
        TimelinePreview(skin, playback.duration, ::renderPreviewFrame) {
            followedEntity
        }
    private val controls = PlaybackControls(skin, playback, preview)
    private val povSelector =
        PovSelector(
            skin = skin,
            localization = localization,
            onSelect = { followedEntity = it },
            onActivity = { controls.activity() },
        )
    private val backOverlay: Table
    private val povNoticeLabel: Label
    private val povNoticeOverlay: Table
    private var lastScene: PresentedScene? = null
    private val exportProgressBar: ProgressBar
    private val exportProgressLabel: Label
    private val exportEtaLabel: Label
    private val exportProgressOverlay: Table
    private val exportNoticeLabel: Label
    private val exportNoticeOverlay: Table
    private val input = InputMultiplexer()
    private var exportDialog: ExportDialog? = null
    private var pendingExport: ExportJob? = null
    private var activeExport: ExportRunner? = null
    private var exportStateSaved = false
    private var exportCancelRequested = false
    private var exportSavedTime = 0.0
    private var exportWasPaused = true
    private var exportSavedWidth = 0
    private var exportSavedHeight = 0
    private var exportStartTimeNanos = 0L
    private var exportDestination: Path? = null
    private var reportedStop = false
    private var exited = false
    private var disposed = false
    private var indexerThread: Thread? = null

    init {
        simulation.spriteFrames = { path -> content.spriteFrames(path) }
        simulation.hull = renderer.hull
        simulation.advanceTo(0.0)
        startIndexer()
        if (!headlessExport) preview.start(simulation, renderer.hull)
        val backButton =
            skin.textButton(localization["viewer.back"], "icon", small = true).apply {
                label.setAlignment(Align.center)
                onClick { exit() }
            }
        val exportButton =
            skin.textButton(localization["viewer.export"], "icon", small = true).apply {
                label.setAlignment(Align.center)
                onClick { openExportDialog() }
            }
        val backBar =
            Table(skin).apply {
                background("control-bar")
                add(backButton)
                add(exportButton).padLeft(8f)
                add(povSelector).padLeft(12f)
            }
        backOverlay =
            Table().apply {
                setFillParent(true)
                top().left()
                pad(10f)
                touchable = Touchable.childrenOnly
                add(backBar)
            }

        povNoticeLabel = Label("", skin, "control")
        povNoticeOverlay =
            Table(skin).apply {
                setFillParent(true)
                top().center()
                padTop(64f)
                touchable = Touchable.childrenOnly
                add(
                    Table(skin).apply {
                        background("card")
                        pad(8f)
                        add(povNoticeLabel)
                    },
                )
                isVisible = false
            }

        exportProgressBar = ProgressBar(0f, 100f, 1f, false, skin)
        exportProgressLabel = Label("", skin, "progress")
        exportEtaLabel = Label("", skin, "hint")
        val progressLabelTable =
            Table().apply {
                add(exportProgressLabel).expand().center()
            }
        val progressStack = Stack(exportProgressBar, progressLabelTable)
        val progressHeight =
            skin
                .get("default-horizontal", ProgressBar.ProgressBarStyle::class.java)
                .knobBefore
                .minHeight
        val progressCard =
            Table(skin).apply {
                background("card")
                pad(16f)
                add(Label(localization["export.title"], skin, "title")).padBottom(10f).row()
                add(progressStack).width(220f).height(progressHeight).padBottom(4f).row()
                add(exportEtaLabel).padBottom(10f).row()
                add(
                        skin.textButton(localization["export.cancel"]).apply {
                            onClick { exportCancelRequested = true }
                        },
                    )
                    .width(180f)
            }
        exportProgressOverlay =
            Table(skin).apply {
                setFillParent(true)
                center()
                background("overlay")
                touchable = Touchable.enabled
                add(progressCard)
                isVisible = false
            }

        exportNoticeLabel = Label("", skin, "control")
        exportNoticeOverlay =
            Table(skin).apply {
                setFillParent(true)
                top().right()
                pad(10f)
                touchable = Touchable.childrenOnly
                add(
                    Table(skin).apply {
                        background("card")
                        pad(10f)
                        add(exportNoticeLabel)
                    },
                )
                isVisible = false
            }

        val controlsOverlay =
            Table().apply {
                setFillParent(true)
                bottom()
                touchable = Touchable.childrenOnly
                add(controls).growX().fillX()
            }

        overlayStage.addActor(backOverlay)
        overlayStage.addActor(povNoticeOverlay)
        overlayStage.addActor(controlsOverlay)
        overlayStage.addActor(preview)
        overlayStage.addActor(exportNoticeOverlay)
        overlayStage.addActor(exportProgressOverlay)
        input.addProcessor(overlayStage)
        input.addProcessor(hud.textStage)
        input.addProcessor(
            object : InputAdapter() {
                override fun keyDown(keycode: Int): Boolean {
                    if (activeExport != null) {
                        if (keycode == Input.Keys.ESCAPE) {
                            exportCancelRequested = true
                        }
                        return true
                    }
                    if (exportDialog != null) {
                        if (keycode == Input.Keys.ESCAPE) {
                            exportDialog?.dismiss()
                            return true
                        }

                        return false
                    }
                    return when (keycode) {
                        Input.Keys.ESCAPE -> {
                            exit()
                            true
                        }
                        Input.Keys.SPACE,
                        Input.Keys.K -> {
                            playback.toggle()
                            controls.activity()
                            controls.refresh()
                            true
                        }
                        Input.Keys.LEFT,
                        Input.Keys.J -> {
                            playback.seek(playback.time - 5.0)
                            controls.activity()
                            controls.refresh()
                            true
                        }
                        Input.Keys.RIGHT,
                        Input.Keys.L -> {
                            playback.seek(playback.time + 5.0)
                            controls.activity()
                            controls.refresh()
                            true
                        }
                        Input.Keys.LEFT_BRACKET -> {
                            povSelector.cycle(-1)
                            controls.activity()
                            true
                        }
                        Input.Keys.RIGHT_BRACKET -> {
                            povSelector.cycle(1)
                            controls.activity()
                            true
                        }
                        else -> false
                    }
                }

                override fun mouseMoved(
                    screenX: Int,
                    screenY: Int,
                ): Boolean {
                    controls.activity()

                    return false
                }

                override fun touchDown(
                    screenX: Int,
                    screenY: Int,
                    pointer: Int,
                    button: Int,
                ): Boolean {
                    controls.activity()

                    return false
                }

                override fun touchDragged(
                    screenX: Int,
                    screenY: Int,
                    pointer: Int,
                ): Boolean {
                    controls.activity()

                    return false
                }
            },
        )

        if (exportRequest != null) {
            pendingExport = ExportJob(exportRequest, exportSize ?: DEFAULT_SIZE)
        }
    }

    override fun show() {
        Gdx.input.inputProcessor = input
    }

    override fun hide() {
        if (Gdx.input.inputProcessor === input) Gdx.input.inputProcessor = null
    }

    override fun render(delta: Float) {
        pendingExport?.let { job ->
            pendingExport = null
            startExport(job)
        }

        val exporter = activeExport
        if (exporter != null) {
            if (exportCancelRequested) exporter.cancel()
            try {
                if (exporter.step()) finishExport()
            } catch (failure: Throwable) {
                finishExport(failure)
            }

            if (!headlessExport) {
                Gdx.gl.glViewport(
                    0,
                    0,
                    Gdx.graphics.width.coerceAtLeast(1),
                    Gdx.graphics.height.coerceAtLeast(1),
                )
                ScreenUtils.clear(background)
                overlayStage.act(delta)
                overlayStage.draw()
            }

            return
        }

        playback.update(delta)
        updatePovSelector()

        val stopped = simulation.stopped
        if (stopped != null && !reportedStop) {
            Gdx.app.error("gsdem", "Simulation stopped: ${stopped.message}", stopped)
            reportedStop = true
        }

        renderScene(Gdx.graphics.width, Gdx.graphics.height, playback.time, delta)
        updatePovNotice()
        preview.update()

        controls.update(delta)
        controls.refresh()

        overlayStage.act(delta)
        backOverlay.isVisible = controls.isVisible && exportDialog == null
        backOverlay.color.a = controls.color.a
        overlayStage.draw()
    }

    private fun updatePovSelector() {
        val state = simulation.state
        povSelector.update(
            state.players,
            state.spectatorEntities,
            simulation.localEntity,
            simulation.hltv,
        )
    }

    private fun updatePovNotice() {
        val selected = followedEntity
        val scene = lastScene
        val waiting = selected != null && scene != null && scene.povEntity == null
        if (waiting) {
            val name = povSelector.selectedName().orEmpty()
            povNoticeLabel.setText(localization.format("viewer.pov.unavailable", name))
        }
        povNoticeOverlay.isVisible =
            waiting && exportDialog == null && activeExport == null && pendingExport == null
    }

    override fun resize(
        width: Int,
        height: Int,
    ) {
        if (width <= 0 || height <= 0) return

        if (activeExport != null || exportStateSaved) {
            exportSavedWidth = width
            exportSavedHeight = height
            overlayStage.viewport.update(width, height, true)
            return
        }

        renderer.resize(width, height)
        hud.resize(width, height)
        overlayStage.viewport.update(width, height, true)
        preview.leave()
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        stopIndexer()
        preview.dispose()
        if (Gdx.input.inputProcessor === input) Gdx.input.inputProcessor = null

        activeExport?.close()
        activeExport = null
        exportDialog = null

        overlayStage.dispose()
        hud.dispose()
        renderer.dispose()
    }

    private fun startIndexer() {
        val indexer = simulation.fork()
        indexer.hull = renderer.hull
        indexerThread =
            thread(name = "gsdem-indexer", isDaemon = true) {
                try {
                    while (!Thread.currentThread().isInterrupted) {
                        if (indexer.index(INDEX_SLICE)) break
                    }
                } catch (failure: Throwable) {
                    Gdx.app?.error("gsdem", "Checkpoint indexer stopped", failure)
                }
            }
    }

    private fun stopIndexer() {
        indexerThread?.interrupt()
        indexerThread = null
    }

    private fun renderScene(
        width: Int,
        height: Int,
        time: Double,
        delta: Float,
    ) {
        val state = simulation.state
        val scene = simulation.presentedScene(time, followedEntity = followedEntity)
        lastScene = scene
        val camera = scene.camera.copy(fov = fov)
        val presented = scene.copy(camera = camera)
        renderer.render(
            width = width,
            height = height,
            scene = presented,
            styles = state.lightStyles,
            time = presented.clientTime,
        )
        val hudState =
            if (scene.povEntity != null) {
                state.copy(camera = camera, status = Status())
            } else {
                state.copy(camera = camera)
            }
        hud.render(delta, hudState, time.toFloat())
    }

    private fun renderPreviewFrame(
        scene: PresentedScene,
        styles: Map<Int, ByteArray>,
        width: Int,
        height: Int,
    ) {
        val camera = scene.camera.copy(fov = fov)
        renderer.render(width, height, scene.copy(camera = camera), styles, scene.clientTime)
    }

    private fun openExportDialog() {
        preview.leave()
        if (activeExport != null || pendingExport != null || exportDialog != null) return
        exportDialog =
            ExportDialog.open(
                stage = overlayStage,
                skin = skin,
                localization = localization,
                duration = simulation.duration,
                defaultPath = ExportPlan.defaultPath(demo),
                currentTime = { playback.time },
                onDismiss = { exportDialog = null },
                onStart = { request, size ->
                    pendingExport = ExportJob(request, size)
                },
            )
    }

    private fun startExport(job: ExportJob) {
        preview.leave()
        exportDestination = job.request.path
        exportSavedTime = playback.time
        exportWasPaused = playback.paused
        exportSavedWidth = Gdx.graphics.width.coerceAtLeast(1)
        exportSavedHeight = Gdx.graphics.height.coerceAtLeast(1)
        exportStateSaved = true
        exportCancelRequested = false

        playback.pause()
        renderer.resize(job.size.first, job.size.second)
        hud.resize(job.size.first, job.size.second)

        if (!headlessExport) Gdx.graphics.setVSync(false)

        backOverlay.isVisible = false
        controls.isVisible = false
        povNoticeOverlay.isVisible = false
        exportStartTimeNanos = 0L
        exportProgressBar.value = 0f
        exportProgressLabel.setText(localization.format("export.progress", 0))
        exportEtaLabel.setText(localization.format("export.eta", Format.eta(null)))
        exportProgressOverlay.isVisible = !headlessExport

        try {
            val runner =
                ExportRunner(
                    simulation = simulation,
                    request = job.request,
                    size = job.size,
                    renderFrame = { time, delta ->
                        renderScene(job.size.first, job.size.second, time, delta)
                    },
                    onProgress = { done, total -> updateExportProgress(done, total) },
                )
            exportStartTimeNanos = System.nanoTime()
            activeExport = runner
            updateExportProgress(0, runner.total)
        } catch (failure: Throwable) {
            finishExport(failure)
        }
    }

    private fun updateExportProgress(
        done: Int,
        total: Int,
    ) {
        val percent =
            if (total <= 0) {
                0
            } else {
                ((done.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            }
        exportProgressBar.value = percent.toFloat()
        exportProgressLabel.setText(localization.format("export.progress", percent))
        exportEtaLabel.setText(
            localization.format("export.eta", Format.eta(exportEtaSeconds(done, total))),
        )
        if (headlessExport && done > 0 && (done % 240 == 0 || done == total)) {
            println("export: $done/$total frames ($percent%)")
        }
    }

    private fun exportEtaSeconds(
        done: Int,
        total: Int,
    ): Double? {
        if (done <= 0 || total <= 0 || exportStartTimeNanos == 0L) return null
        if (done >= total) return 0.0

        val elapsedSeconds = (System.nanoTime() - exportStartTimeNanos) / 1_000_000_000.0
        if (elapsedSeconds <= 0.0) return null

        return elapsedSeconds / done * (total - done)
    }

    private fun finishExport(failure: Throwable? = null) {
        val runner = activeExport
        activeExport = null
        runner?.close()
        restoreExportState()
        if (headlessExport) {
            onExportFinished?.invoke(failure)
        } else {
            when (failure) {
                null ->
                    showExportNotice(
                        exportDestination?.let {
                            localization.format("export.done", it.toString())
                        } ?: localization["export.done"],
                    )
                is VideoExportCancelled -> showExportNotice(localization["export.cancelled"])
                else ->
                    showExportNotice(
                        localization.format(
                            "export.failed",
                            failure.message ?: failure.toString(),
                        ),
                    )
            }
        }
    }

    private fun restoreExportState() {
        if (!exportStateSaved) return

        exportStateSaved = false
        exportCancelRequested = false
        exportStartTimeNanos = 0L
        exportProgressOverlay.isVisible = false

        renderer.resize(exportSavedWidth, exportSavedHeight)
        hud.resize(exportSavedWidth, exportSavedHeight)
        playback.seek(exportSavedTime)

        if (!exportWasPaused) playback.toggle()
        if (!headlessExport) Gdx.graphics.setVSync(true)

        controls.activity()
        backOverlay.isVisible = true
    }

    private fun showExportNotice(message: String) {
        exportNoticeLabel.setText(message)
        exportNoticeOverlay.clearActions()
        exportNoticeOverlay.isVisible = true
        exportNoticeOverlay.addAction(
            Actions.sequence(
                Actions.delay(6f),
                Actions.run { exportNoticeOverlay.isVisible = false },
            ),
        )
    }

    private fun exit() {
        if (exited) return
        exited = true
        Gdx.app.postRunnable(onBack)
    }
}

private data class ExportJob(
    val request: ExportRequest,
    val size: Pair<Int, Int>,
)

private fun Header.openContent(install: Path): GameContent {
    val game = gameDirectory.trim()
    require(game.isNotEmpty()) { "demo header has no game directory" }

    return GameContent(install, game)
}

private fun Header.openRenderer(
    content: GameContent,
    background: Color,
): WorldRenderer {
    val map = mapName.trim()
    require(map.isNotEmpty()) { "demo header has no map name" }
    val bsp = Bsp(content.read("maps/$map.bsp"))

    return WorldRenderer(World(bsp, content), background, content)
}
