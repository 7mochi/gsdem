package io.github.nanamochi.gsdem.graphics.effect

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Spr
import io.github.nanamochi.gsdem.graphics.gl.Mesh
import io.github.nanamochi.gsdem.graphics.gl.TextureCache
import io.github.nanamochi.gsdem.graphics.gl.TextureImage
import io.github.nanamochi.gsdem.simulation.Hull
import io.github.nanamochi.gsdem.simulation.PresentedScene
import io.github.nanamochi.gsdem.simulation.state.BeamEffect
import io.github.nanamochi.gsdem.simulation.state.DotEffect
import io.github.nanamochi.gsdem.simulation.state.SpriteEffect
import io.github.nanamochi.gsdem.simulation.state.StreakEffect
import io.github.nanamochi.gsdem.simulation.state.TrailEffect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

private const val MAX_VERTICES = 16384
private const val FLOATS_PER_VERTEX = 9
private const val BEAM_TEXTURE_LENGTH = 100f

/** Draws temporary sprites, beams and trails over the world. */
internal class EffectRenderer(
    private val content: GameContent,
    private val hull: Hull? = null,
) : Disposable {
    private val shaderProgram =
        ShaderProgram(
            Gdx.files.internal("shaders/effect.vert").readString(),
            Gdx.files.internal("shaders/effect.frag").readString(),
        )
    private val uniformViewProjection: Int
    private val uniformTexture: Int
    private val textures = TextureCache()
    private val sprites = HashMap<String, SpriteData?>()
    private val palette = runCatching { content.read("gfx/palette.lmp") }.getOrNull()
    private val vertexBuffer = FloatArray(MAX_VERTICES * FLOATS_PER_VERTEX)
    private val mesh: Mesh
    private var disposed = false

    init {
        if (!shaderProgram.isCompiled) {
            shaderProgram.dispose()
            throw GdxRuntimeException("Failed to compile effect shader: ${shaderProgram.log}")
        }

        uniformViewProjection = shaderProgram.fetchUniformLocation("u_viewProjection", false)
        uniformTexture = shaderProgram.fetchUniformLocation("u_texture", false)
        mesh =
            Mesh(
                vertices = FloatArray(MAX_VERTICES * FLOATS_PER_VERTEX),
                indices = IntArray(MAX_VERTICES) { it },
                program = shaderProgram,
                strideBytes = FLOATS_PER_VERTEX * 4,
                attributes =
                    listOf(
                        Mesh.Attribute("a_position", 3, 0),
                        Mesh.Attribute("a_uv", 2, 12),
                        Mesh.Attribute("a_color", 4, 20),
                    ),
            )
    }

    fun render(
        viewProjection: Matrix4,
        scene: PresentedScene,
        eyeOrigin: Vector3,
        eyeAngles: Vector3,
        flashes: List<RenderFlash> = emptyList(),
        guns: Map<Int, Vector3> = emptyMap(),
    ) {
        if (
            scene.sprites.isEmpty() &&
                scene.dots.isEmpty() &&
                scene.beams.isEmpty() &&
                scene.trails.isEmpty() &&
                scene.streaks.isEmpty() &&
                flashes.isEmpty()
        ) {
            return
        }

        val forward = angleForward(eyeAngles)
        val right = angleRight(eyeAngles)
        val up = angleUp(eyeAngles)
        val batches = LinkedHashMap<BatchKey, Batch>()
        for (flash in flashes) {
            addFlash(batches, flash, right, up)
        }
        for (sprite in scene.sprites) {
            addSprite(batches, sprite, scene.time, eyeOrigin, forward, right, up)
        }
        for (dot in scene.dots) {
            addDot(batches, dot, scene.time, eyeOrigin, right, up, forward)
        }
        for (beam in scene.beams) {
            addBeam(batches, beam, scene.time, eyeOrigin, right, guns)
        }
        for (trail in scene.trails) {
            addTrail(batches, trail, scene.time, eyeOrigin, right)
        }
        for (streak in scene.streaks) {
            addStreak(batches, streak, scene.time, eyeOrigin, right)
        }
        if (batches.isEmpty()) return

        val gl = Gdx.gl
        gl.glEnable(GL20.GL_DEPTH_TEST)
        gl.glDepthFunc(GL20.GL_LESS)
        gl.glDisable(GL20.GL_CULL_FACE)
        gl.glDepthMask(false)
        gl.glEnable(GL20.GL_BLEND)
        shaderProgram.bind()
        shaderProgram.setUniformMatrix(uniformViewProjection, viewProjection)
        shaderProgram.setUniformi(uniformTexture, 0)

        for ((key, batch) in batches) {
            val vertexCount = batch.vertices.size / FLOATS_PER_VERTEX
            if (vertexCount == 0) continue
            val floats = batch.vertices.toFloatArray()
            floats.copyInto(vertexBuffer)
            if (floats.size < vertexBuffer.size) {
                vertexBuffer.fill(0f, floats.size, vertexBuffer.size)
            }
            mesh.updateVertices(vertexBuffer)
            mesh.bind()
            gl.glDepthFunc(if (key.depthAlways) GL20.GL_ALWAYS else GL20.GL_LESS)
            gl.glBlendFunc(
                GL20.GL_SRC_ALPHA,
                if (key.additive) GL20.GL_ONE else GL20.GL_ONE_MINUS_SRC_ALPHA,
            )
            batch.texture.bind(0)
            mesh.render(0, vertexCount)
            mesh.unbind()
        }

        Gdx.gl20.glUseProgram(0)
        gl.glDepthFunc(GL20.GL_LESS)
        gl.glDepthMask(true)
        gl.glDisable(GL20.GL_BLEND)
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        mesh.dispose()
        textures.dispose()
        shaderProgram.dispose()
    }

    private fun addFlash(
        batches: MutableMap<BatchKey, Batch>,
        flash: RenderFlash,
        right: Vector3,
        up: Vector3,
    ) {
        val data = sprite(flash.sprite) ?: return
        if (data.frames.isEmpty()) return

        val frame = data.frames[Math.floorMod(flash.frame, data.frames.size)]
        val scale = if (flash.scale > 0f) flash.scale else 1f

        val left = frame.originX * scale
        val rightX = (frame.originX + frame.width) * scale

        val top = frame.originY * scale
        val bottom = (frame.originY - frame.height) * scale

        val color = floatArrayOf(1f, 1f, 1f, 1f)
        val batch = batch(batches, frame, additive = true, repeat = false)

        addQuad(batch.vertices, flash.origin, right, up, left, rightX, bottom, top, color)
    }

    private fun addSprite(
        batches: MutableMap<BatchKey, Batch>,
        effect: SpriteEffect,
        time: Double,
        eye: Vector3,
        forward: Vector3,
        right: Vector3,
        up: Vector3,
    ) {
        val age = (time - effect.born).toFloat()
        if (age < 0f || age > effect.life + effect.fadeDuration) return

        val data = sprite(effect.sprite) ?: return
        if (data.frames.isEmpty()) return

        val frameIndex =
            when {
                effect.randomFrame && data.frames.size > 1 ->
                    1 + Math.floorMod(effect.frame.toInt(), data.frames.size - 1)
                effect.animate && effect.life > 0.0 ->
                    ((age / effect.life.toFloat()) * data.frames.size).toInt()
                effect.frameRate > 0f -> (effect.frame + age * effect.frameRate).toInt()
                else -> effect.frame.toInt()
            }.coerceIn(0, data.frames.lastIndex)
        val frame = data.frames[frameIndex]
        val position =
            if (effect.stepped) {
                Vector3(effect.origin)
            } else {
                Vector3(effect.origin)
                    .add(
                        effect.velocity.x * age,
                        effect.velocity.y * age,
                        effect.velocity.z * age - 0.5f * effect.gravity * age * age,
                    )
            }
        if (effect.glow && hiddenGlow(hull, eye, position)) return
        var scale = if (effect.scale > 0f) effect.scale else 1f
        if (effect.glow && !effect.steady) {
            scale *= position.dst(eye) / 200f
        }
        val left = frame.originX * scale
        val rightX = (frame.originX + frame.width) * scale

        val top = frame.originY * scale
        val bottom = (frame.originY - frame.height) * scale

        val tint = tint(effect)
        val alpha =
            if (effect.fadeOut) {
                effect.alpha * ((effect.life.toFloat() - age) * 16f).coerceIn(0f, 1f)
            } else if (effect.fadeDuration > 0f && age > effect.life) {
                val remaining = effect.life.toFloat() + effect.fadeDuration - age
                effect.alpha * (remaining / effect.fadeDuration).coerceIn(0f, 1f)
            } else {
                effect.alpha
            }

        val color = floatArrayOf(tint.x, tint.y, tint.z, alpha)
        val (spriteRight, spriteUp) =
            spriteAxes(data.orientation, effect, position, eye, forward, right, up)
        val batch =
            batch(batches, frame, effect.additive, repeat = false, depthAlways = effect.glow)

        addQuad(
            batch.vertices,
            position,
            spriteRight,
            spriteUp,
            left,
            rightX,
            bottom,
            top,
            color,
        )
    }

    private fun addDot(
        batches: MutableMap<BatchKey, Batch>,
        dot: DotEffect,
        time: Double,
        eye: Vector3,
        right: Vector3,
        up: Vector3,
        forward: Vector3,
    ) {
        val alpha = dot.alpha(time) ?: return
        val rgb = paletteColor(dot.color) ?: return

        val depth =
            (dot.origin.x - eye.x) * forward.x +
                (dot.origin.y - eye.y) * forward.y +
                (dot.origin.z - eye.z) * forward.z
        val size = if (depth < 20f) 1f else 1f + depth * 0.002f
        val half = size / 2f
        val color = floatArrayOf(rgb.x, rgb.y, rgb.z, alpha)

        val data = sprite("@dot") ?: return
        val frame = data.frames.firstOrNull() ?: return

        val batch = batch(batches, frame, additive = false, repeat = false)

        addQuad(batch.vertices, dot.origin, right, up, -half, half, -half, half, color)
    }

    private fun addBeam(
        batches: MutableMap<BatchKey, Batch>,
        effect: BeamEffect,
        time: Double,
        eye: Vector3,
        right: Vector3,
        guns: Map<Int, Vector3>,
    ) {
        val age = (time - effect.born).toFloat()
        if (age < 0f || age > effect.life) return
        val data = sprite(effect.sprite) ?: return
        if (data.frames.isEmpty()) return

        val frameIndex =
            if (effect.frameRate > 0f) {
                Math.floorMod(
                    (effect.startFrame + age * effect.frameRate).toInt(),
                    data.frames.size,
                )
            } else {
                Math.floorMod(effect.startFrame.toInt(), data.frames.size)
            }
        val frame = data.frames[frameIndex]
        val start = effect.gunHolder?.let { guns[it] }?.let { Vector3(it) } ?: Vector3(effect.start)
        val end = Vector3(effect.end)
        val length = end.dst(start)
        if (length <= 0.001f) return

        val points = listOf(start, end)
        val alphas = listOf(effect.alpha, effect.alpha)
        val startV = (age * effect.scroll).let { it - floor(it) }
        val along = listOf(startV, startV + length / BEAM_TEXTURE_LENGTH)
        val batch = batch(batches, frame, additive = true, repeat = true)

        addRibbon(
            batch.vertices,
            points,
            alphas,
            along,
            effect.width,
            effect.color,
            eye,
            right,
        )
    }

    private fun addTrail(
        batches: MutableMap<BatchKey, Batch>,
        effect: TrailEffect,
        time: Double,
        eye: Vector3,
        right: Vector3,
    ) {
        val data = sprite(effect.sprite) ?: return
        if (data.frames.isEmpty()) return

        val frame = data.frames[0]
        val points = ArrayList<Vector3>(effect.points.size + 1)
        val alphas = ArrayList<Float>(effect.points.size + 1)

        val head = effect.head
        if (head != null) {
            points.add(head)
            alphas.add(1f)
        }

        for ([index, point] in effect.points.asReversed().withIndex()) {
            points.add(point.origin)
            val remaining = (point.expires - time).toFloat()
            val alpha =
                if (index == effect.points.lastIndex) {
                    0f
                } else if (effect.life > 0.0) {
                    (remaining / effect.life.toFloat()).coerceIn(0f, 1f)
                } else {
                    1f
                }
            alphas.add(alpha)
        }

        if (points.size < 2) return

        val along = points.indices.map { it.toFloat() }
        val batch = batch(batches, frame, additive = true, repeat = true)

        addRibbon(
            batch.vertices,
            points,
            alphas,
            along,
            effect.width,
            effect.color,
            eye,
            right,
        )
    }

    private fun addStreak(
        batches: MutableMap<BatchKey, Batch>,
        effect: StreakEffect,
        time: Double,
        eye: Vector3,
        right: Vector3,
    ) {
        if (time < effect.born || time > effect.die) return
        val data = sprite("@dot") ?: return
        if (data.frames.isEmpty()) return

        val frame = data.frames[0]
        val left = (effect.die - time).toFloat().coerceIn(0f, 0.1f)
        if (left <= 0f) return

        val tail =
            if (effect.spark) {
                effect.origin
            } else {
                val age = (time - effect.born).toFloat()
                Vector3(effect.origin).add(Vector3(effect.velocity).scl(age))
            }
        val head = Vector3(tail).add(Vector3(effect.velocity).scl(effect.lengthFactor * left))
        if (head.dst2(tail) <= 0.001f) return

        val points = listOf(tail, head)
        val alphas = listOf(effect.alpha, effect.alpha)
        val along = listOf(0f, 1f)
        val batch = batch(batches, frame, additive = true, repeat = false)

        addRibbon(
            batch.vertices,
            points,
            alphas,
            along,
            effect.width,
            effect.color,
            eye,
            right,
        )
    }

    private fun batch(
        batches: MutableMap<BatchKey, Batch>,
        frame: SpriteFrame,
        additive: Boolean,
        repeat: Boolean,
        depthAlways: Boolean = false,
    ): Batch {
        val texture = texture(frame, repeat)

        return batches.getOrPut(BatchKey(texture, additive, depthAlways)) { Batch(texture) }
    }

    private fun hiddenGlow(hull: Hull?, eye: Vector3, at: Vector3): Boolean {
        if (hull == null) return false
        val trace = hull.trace(eye, at)

        return (1f - trace.fraction) * at.dst(eye) > 8f
    }

    private fun texture(
        frame: SpriteFrame,
        repeat: Boolean,
    ): Texture =
        textures.get(
            key = frame.image.key + if (repeat) "/repeat" else "/clamp",
            image = frame.image,
            mipmaps = false,
            wrap = if (repeat) Texture.TextureWrap.Repeat else Texture.TextureWrap.ClampToEdge,
        )

    private fun tint(effect: SpriteEffect): Vector3 =
        effect.paletteColor?.let(::paletteColor) ?: effect.color

    private fun spriteAxes(
        orientation: Spr.Orientation,
        effect: SpriteEffect,
        position: Vector3,
        eye: Vector3,
        forward: Vector3,
        cameraRight: Vector3,
        cameraUp: Vector3,
    ): Pair<Vector3, Vector3> =
        when (orientation) {
            Spr.Orientation.Parallel -> cameraRight to cameraUp
            Spr.Orientation.ParallelUpright -> {
                val right = Vector3(forward.y, -forward.x, 0f)
                if (right.len2() > 0f) right.nor()
                right to Vector3(0f, 0f, 1f)
            }
            Spr.Orientation.FacingUpright -> {
                val to = Vector3(position).sub(eye)
                val right = Vector3(to.y, -to.x, 0f)
                if (right.len2() > 0f) right.nor()
                right to Vector3(0f, 0f, 1f)
            }
            Spr.Orientation.Oriented -> {
                val angles = Vector3(0f, 0f, effect.roll)
                angleRight(angles) to angleUp(angles)
            }
            Spr.Orientation.ParallelOriented -> {
                val radians = effect.roll * PI.toFloat() / 180f
                val sr = sin(radians)
                val cr = cos(radians)
                val right =
                    Vector3(
                        cameraRight.x * cr + cameraUp.x * sr,
                        cameraRight.y * cr + cameraUp.y * sr,
                        cameraRight.z * cr + cameraUp.z * sr,
                    )
                val up =
                    Vector3(
                        -cameraRight.x * sr + cameraUp.x * cr,
                        -cameraRight.y * sr + cameraUp.y * cr,
                        -cameraRight.z * sr + cameraUp.z * cr,
                    )
                right to up
            }
        }

    private fun paletteColor(index: Int): Vector3? {
        val bytes = palette ?: return null
        val at = index * 3
        if (at < 0 || at + 2 >= bytes.size) return null

        return Vector3(
            (bytes[at].toInt() and 0xFF) / 255f,
            (bytes[at + 1].toInt() and 0xFF) / 255f,
            (bytes[at + 2].toInt() and 0xFF) / 255f,
        )
    }

    private fun sprite(path: String): SpriteData? {
        val key = path.replace('\\', '/').lowercase()
        if (sprites.containsKey(key)) return sprites[key]
        val data =
            if (key == "@dot") {
                dotSprite()
            } else {
                val bytes = runCatching { content.read(key) }.getOrNull()
                bytes
                    ?.let { runCatching { Spr(it) }.getOrNull() }
                    ?.let { sprite ->
                        SpriteData(
                            sprite.frames.mapIndexed { index, frame ->
                                SpriteFrame(
                                    image =
                                        TextureImage(
                                            key = "effect/$key/$index",
                                            width = frame.width,
                                            height = frame.height,
                                            pixels = frameRgba(sprite, frame),
                                        ),
                                    originX = frame.originX.toFloat(),
                                    originY = frame.originY.toFloat(),
                                    width = frame.width,
                                    height = frame.height,
                                )
                            },
                            sprite.orientation,
                        )
                    }
            }
        sprites[key] = data

        return data
    }

    private fun dotSprite(): SpriteData {
        val size = 8
        val pixels = ByteArray(size * size * 4)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x + 0.5f) / size * 2f - 1f
                val dy = (y + 0.5f) / size * 2f - 1f
                val alpha = ((1f - sqrt(dx * dx + dy * dy)).coerceIn(0f, 1f) * 255f).toInt()
                val at = (y * size + x) * 4
                pixels[at] = 0xFF.toByte()
                pixels[at + 1] = 0xFF.toByte()
                pixels[at + 2] = 0xFF.toByte()
                pixels[at + 3] = alpha.toByte()
            }
        }
        val frame =
            SpriteFrame(
                image = TextureImage("effect/@dot", size, size, pixels),
                originX = -0.5f,
                originY = 0.5f,
                width = 1,
                height = 1,
            )

        return SpriteData(listOf(frame))
    }

    private fun frameRgba(
        sprite: Spr,
        frame: Spr.Frame,
    ): ByteArray {
        val pixels = ByteArray(frame.width * frame.height * 4)
        val last = sprite.palette.rgb(sprite.palette.size - 1)
        for (index in frame.indices.indices) {
            val paletteIndex = frame.indices[index].toInt() and 0xFF
            val at = index * 4
            when (sprite.format) {
                Spr.Format.IndexAlpha -> {
                    pixels[at] = ((last ushr 16) and 0xFF).toByte()
                    pixels[at + 1] = ((last ushr 8) and 0xFF).toByte()
                    pixels[at + 2] = (last and 0xFF).toByte()
                    pixels[at + 3] = paletteIndex.toByte()
                }
                Spr.Format.AlphaTest if paletteIndex == 255 -> Unit
                else -> {
                    val rgb = sprite.palette.rgb(paletteIndex)
                    pixels[at] = ((rgb ushr 16) and 0xFF).toByte()
                    pixels[at + 1] = ((rgb ushr 8) and 0xFF).toByte()
                    pixels[at + 2] = (rgb and 0xFF).toByte()
                    pixels[at + 3] = 0xFF.toByte()
                }
            }
        }

        return pixels
    }

    private fun addQuad(
        vertices: ArrayList<Float>,
        origin: Vector3,
        right: Vector3,
        up: Vector3,
        left: Float,
        rightX: Float,
        bottom: Float,
        top: Float,
        color: FloatArray,
    ) {
        val a = corner(origin, right, up, left, bottom)
        val b = corner(origin, right, up, left, top)
        val c = corner(origin, right, up, rightX, top)
        val d = corner(origin, right, up, rightX, bottom)
        addVertex(vertices, a, 0f, 1f, color)
        addVertex(vertices, b, 0f, 0f, color)
        addVertex(vertices, c, 1f, 0f, color)
        addVertex(vertices, a, 0f, 1f, color)
        addVertex(vertices, c, 1f, 0f, color)
        addVertex(vertices, d, 1f, 1f, color)
    }

    private fun corner(
        origin: Vector3,
        right: Vector3,
        up: Vector3,
        horizontal: Float,
        vertical: Float,
    ): Vector3 =
        Vector3(origin)
            .add(right.x * horizontal, right.y * horizontal, right.z * horizontal)
            .add(up.x * vertical, up.y * vertical, up.z * vertical)

    private fun addRibbon(
        vertices: ArrayList<Float>,
        points: List<Vector3>,
        alphas: List<Float>,
        along: List<Float>,
        width: Float,
        color: Vector3,
        eye: Vector3,
        cameraRight: Vector3,
    ) {
        val half = width
        for (index in 0 until points.lastIndex) {
            val start = points[index]
            val end = points[index + 1]
            val segment = Vector3(end).sub(start)
            val length = segment.len()
            if (length <= 0.001f) continue

            val direction = Vector3(segment).scl(1f / length)
            val toEye = Vector3(eye).sub(start)
            val side = Vector3(direction).crs(toEye)
            if (side.len2() < 0.0001f) {
                side.set(cameraRight)
            } else {
                side.nor()
            }
            side.scl(half)

            val startAlpha = alphas[index]
            val endAlpha = alphas[index + 1]
            val startColor = floatArrayOf(color.x, color.y, color.z, startAlpha)
            val endColor = floatArrayOf(color.x, color.y, color.z, endAlpha)

            val a = Vector3(start).sub(side)
            val b = Vector3(start).add(side)
            val c = Vector3(end).add(side)
            val d = Vector3(end).sub(side)

            val startV = along[index]
            val endV = along[index + 1]

            addVertex(vertices, a, 1f, startV, startColor)
            addVertex(vertices, b, 0f, startV, startColor)
            addVertex(vertices, c, 0f, endV, endColor)
            addVertex(vertices, a, 1f, startV, startColor)
            addVertex(vertices, c, 0f, endV, endColor)
            addVertex(vertices, d, 1f, endV, endColor)
        }
    }

    private fun addVertex(
        target: ArrayList<Float>,
        position: Vector3,
        u: Float,
        v: Float,
        color: FloatArray,
    ) {
        if (target.size + FLOATS_PER_VERTEX > MAX_VERTICES * FLOATS_PER_VERTEX) return

        target.add(position.x)
        target.add(position.y)
        target.add(position.z)
        target.add(u)
        target.add(v)
        target.add(color[0])
        target.add(color[1])
        target.add(color[2])
        target.add(color[3])
    }
}

private class SpriteFrame(
    val image: TextureImage,
    val originX: Float,
    val originY: Float,
    val width: Int,
    val height: Int,
)

private class SpriteData(
    val frames: List<SpriteFrame>,
    val orientation: Spr.Orientation = Spr.Orientation.Parallel,
)

internal data class RenderFlash(
    val sprite: String,
    val origin: Vector3,
    val scale: Float,
    val frame: Int,
    val born: Double,
)

private data class BatchKey(
    val texture: Texture,
    val additive: Boolean,
    val depthAlways: Boolean,
)

private class Batch(val texture: Texture) {
    val vertices = ArrayList<Float>()
}

private fun angleForward(angles: Vector3): Vector3 {
    val pitch = angles.x * PI.toFloat() / 180f
    val yaw = angles.y * PI.toFloat() / 180f
    val cp = cos(pitch)

    return Vector3(cp * cos(yaw), cp * sin(yaw), -sin(pitch))
}

private fun angleRight(angles: Vector3): Vector3 {
    val pitch = angles.x * PI.toFloat() / 180f
    val yaw = angles.y * PI.toFloat() / 180f
    val roll = angles.z * PI.toFloat() / 180f
    val sp = sin(pitch)
    val cp = cos(pitch)
    val sy = sin(yaw)
    val cy = cos(yaw)
    val sr = sin(roll)
    val cr = cos(roll)

    return Vector3(-sr * sp * cy + cr * sy, -sr * sp * sy - cr * cy, -sr * cp)
}

private fun angleUp(angles: Vector3): Vector3 {
    val pitch = angles.x * PI.toFloat() / 180f
    val yaw = angles.y * PI.toFloat() / 180f
    val roll = angles.z * PI.toFloat() / 180f
    val sp = sin(pitch)
    val cp = cos(pitch)
    val sy = sin(yaw)
    val cy = cos(yaw)
    val sr = sin(roll)
    val cr = cos(roll)

    return Vector3(cr * sp * cy + sr * sy, cr * sp * sy - sr * cy, cr * cp)
}
