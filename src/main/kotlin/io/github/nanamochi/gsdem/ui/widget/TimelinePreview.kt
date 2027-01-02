package io.github.nanamochi.gsdem.ui.widget

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Cell
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Disposable
import io.github.nanamochi.gsdem.simulation.Hull
import io.github.nanamochi.gsdem.simulation.PresentedScene
import io.github.nanamochi.gsdem.simulation.Simulation
import io.github.nanamochi.gsdem.ui.PreviewFrame
import io.github.nanamochi.gsdem.ui.Previews
import io.github.nanamochi.gsdem.ui.util.Format
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val PREVIEW_WIDTH_FRACTION = 0.10f
private const val PREVIEW_HEIGHT_FRACTION = 0.16f
private const val PREVIEW_MARGIN = 4f
private const val PREVIEW_GAP = 8f

internal class TimelinePreview(
    skin: Skin,
    private val duration: Double,
    private val renderFrame: (PresentedScene, Map<Int, ByteArray>, Int, Int) -> Unit,
    private val selectedPov: () -> Int?,
) : Table(skin), Disposable {
    private val image = Image()
    private val timeLabel = Label("", skin, "control").apply { setAlignment(Align.center) }
    private val imageCell: Cell<Image>
    private var previews: Previews? = null
    private var frame: PreviewFrame? = null
    private var hoverTime: Double? = null
    private var hoverPov: Int? = null
    private var nextAsk = 0L
    private var requested = 0L
    private var anchorX = 0f
    private var anchorY = 0f
    private var trackLeft = 0f
    private var trackRight = 0f
    private var buffer: FrameBuffer? = null
    private var bufferWidth = 0
    private var bufferHeight = 0
    private var drawnWidth = 0f
    private var drawnAspect = 0f

    private val aspect: Float
        get() =
            Gdx.graphics.width.coerceAtLeast(1).toFloat() /
                Gdx.graphics.height.coerceAtLeast(1).toFloat()

    init {
        background = skin.getDrawable("card")
        pad(PREVIEW_MARGIN)
        touchable = Touchable.disabled
        image.isVisible = false
        imageCell = add(image)
        imageCell.row()
        add(timeLabel).growX()
        isVisible = false
    }

    fun start(
        simulation: Simulation,
        hull: Hull?,
    ) {
        if (previews == null) previews = Previews(simulation, hull)
    }

    fun hover(
        time: Double,
        anchorX: Float,
        anchorY: Float,
        trackLeft: Float,
        trackRight: Float,
    ) {
        val pov = selectedPov()
        val changed = hoverTime != time || hoverPov != pov
        if (hoverTime == null) {
            frame = null
            image.isVisible = false
        }

        hoverTime = time
        hoverPov = pov
        this.anchorX = anchorX
        this.anchorY = anchorY
        this.trackLeft = trackLeft
        this.trackRight = trackRight

        if (changed) {
            val number = ++nextAsk
            requested = number
            previews?.ask(number, time, pov)
        }

        timeLabel.setText(Format.time(time, decimals = 3, useHours = duration > 3600.0))
        isVisible = true
        place()
    }

    fun leave() {
        hoverTime = null
        hoverPov = null
        frame = null
        image.isVisible = false
        isVisible = false
    }

    fun update() {
        val previews = previews ?: return
        while (true) {
            val answer = previews.poll() ?: break
            if (hoverTime != null && answer.number == requested) {
                frame = answer.frame
                drawFrame(answer.frame)
            }
        }

        val current = frame
        if (
            current != null &&
                hoverTime != null &&
                (aspect != drawnAspect || previewWidth() != drawnWidth)
        ) {
            drawFrame(current)
        }
    }

    override fun dispose() {
        previews?.close()
        previews = null
        buffer?.dispose()
        buffer = null
    }

    private fun drawFrame(frame: PreviewFrame) {
        val width = previewWidth()
        val viewAspect = aspect
        val pixelWidth = pixelsFor(width)
        val pixelHeight = max(1, (pixelWidth / viewAspect).roundToInt())
        val buffer = ensureFrameBuffer(pixelWidth, pixelHeight)
        buffer.begin()
        try {
            renderFrame(frame.scene, frame.lightStyles, pixelWidth, pixelHeight)
        } finally {
            buffer.end()
        }
        drawnWidth = width
        drawnAspect = viewAspect
        val region = TextureRegion(buffer.colorBufferTexture).apply { flip(false, true) }
        image.drawable = TextureRegionDrawable(region)
        image.isVisible = true
        imageCell.width(width).height(width / viewAspect)
        place()
    }

    private fun ensureFrameBuffer(
        width: Int,
        height: Int,
    ): FrameBuffer {
        val current = buffer
        if (current != null && bufferWidth == width && bufferHeight == height) return current
        current?.dispose()

        val created = FrameBuffer(Pixmap.Format.RGBA8888, width, height, true)
        created.colorBufferTexture.setFilter(
            Texture.TextureFilter.Linear,
            Texture.TextureFilter.Linear,
        )

        buffer = created
        bufferWidth = width
        bufferHeight = height

        return created
    }

    private fun place() {
        invalidate()
        pack()

        val half = width / 2f
        val minX = trackLeft + half
        val maxX = max(minX, trackRight - half)
        val center = anchorX.coerceIn(minX, maxX)
        setPosition(center - half, anchorY + PREVIEW_GAP)
    }

    private fun previewWidth(): Float {
        val viewport = stage?.viewport
        val worldWidth = viewport?.worldWidth?.takeIf { it > 0f } ?: Gdx.graphics.width.toFloat()
        val worldHeight = viewport?.worldHeight?.takeIf { it > 0f } ?: Gdx.graphics.height.toFloat()

        return min(
            worldWidth * PREVIEW_WIDTH_FRACTION,
            worldHeight * PREVIEW_HEIGHT_FRACTION,
        )
    }

    private fun pixelsFor(width: Float): Int {
        val viewport = stage?.viewport
        val screenWidth = viewport?.screenWidth?.takeIf { it > 0 } ?: Gdx.graphics.width
        val worldWidth = viewport?.worldWidth?.takeIf { it > 0f } ?: screenWidth.toFloat()

        return max(1, (width * screenWidth / worldWidth).roundToInt())
    }
}
