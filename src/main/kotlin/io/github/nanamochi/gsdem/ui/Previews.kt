package io.github.nanamochi.gsdem.ui

import com.badlogic.gdx.Gdx
import io.github.nanamochi.gsdem.simulation.Hull
import io.github.nanamochi.gsdem.simulation.PresentedScene
import io.github.nanamochi.gsdem.simulation.Simulation
import java.io.Closeable
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** Background playback for timeline previews. */
internal class Previews(
    simulation: Simulation,
    hull: Hull?,
) : Closeable {
    private val playback = simulation.fork()
    private val asks = LinkedBlockingQueue<PreviewAsk>()
    private val answers = LinkedBlockingQueue<PreviewAnswer>()
    private val newest = AtomicLong(0)

    @Volatile private var closing = false

    private val thread: Thread

    init {
        playback.hull = hull
        thread =
            thread(name = "preview", isDaemon = true) {
                try {
                    run()
                } catch (failure: Throwable) {
                    if (failure !is InterruptedException) {
                        Gdx.app?.error("gsdem", "Preview playback stopped", failure)
                    }
                }
            }
    }

    fun ask(
        number: Long,
        time: Double,
        followedEntity: Int? = null,
    ) {
        newest.set(number)
        asks.offer(PreviewAsk(number, time, followedEntity))
    }

    fun poll(): PreviewAnswer? = answers.poll()

    override fun close() {
        if (closing) return
        closing = true
        asks.clear()
        answers.clear()
        thread.interrupt()
        try {
            thread.join()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun run() {
        while (!closing && !Thread.currentThread().isInterrupted) {
            var ask = asks.take()
            while (true) {
                ask = asks.poll() ?: break
            }

            val wanted = ask.number
            playback.advanceTo(ask.time) { closing || newest.get() != wanted }
            if (closing || newest.get() != wanted || playback.stopped != null) continue
            answers.offer(PreviewAnswer(wanted, snapshot(ask.time, ask.followedEntity)))
        }
    }

    private fun snapshot(
        time: Double,
        followedEntity: Int?,
    ): PreviewFrame {
        val presented = playback.presentedScene(time, followedEntity = followedEntity)
        val camera = presented.camera
        val scene =
            presented.copy(
                camera =
                    camera.copy(
                        origin = camera.origin.cpy(),
                        angles = camera.angles.cpy(),
                        aim = camera.aim.cpy(),
                    ),
                entities = presented.entities.toList(),
                players = presented.players.toList(),
                modelNames = presented.modelNames.toMap(),
                sprites = presented.sprites.toList(),
                dots = presented.dots.toList(),
                beams = presented.beams.toList(),
                trails = presented.trails.map { it.copy() },
                streaks = presented.streaks.toList(),
                modelEffects = presented.modelEffects.toList(),
                lights = presented.lights.toList(),
                decals = presented.decals.toList(),
            )
        val styles = playback.state.lightStyles.mapValues { it.value.copyOf() }
        return PreviewFrame(time, scene, styles)
    }
}

internal data class PreviewFrame(
    val time: Double,
    val scene: PresentedScene,
    val lightStyles: Map<Int, ByteArray>,
)

internal data class PreviewAnswer(val number: Long, val frame: PreviewFrame)

private data class PreviewAsk(
    val number: Long,
    val time: Double,
    val followedEntity: Int?,
)
