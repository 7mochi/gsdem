package io.github.nanamochi.gsdem.graphics.world

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.PerspectiveCamera
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.graphics.effect.EffectRenderer
import io.github.nanamochi.gsdem.graphics.gl.Mesh
import io.github.nanamochi.gsdem.graphics.gl.TextureCache
import io.github.nanamochi.gsdem.graphics.model.ModelRenderer
import io.github.nanamochi.gsdem.simulation.PresentedScene
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

internal class WorldRenderer(
    world: World,
    private val background: Color,
    content: GameContent? = null,
) : Disposable {
    private val shaderProgram =
        ShaderProgram(
            Gdx.files.internal("shaders/world.vert").readString(),
            Gdx.files.internal("shaders/world.frag").readString(),
        )
    private val uniformViewProjection: Int
    private val uniformModel: Int
    private val uniformTexture: Int
    private val uniformLightmap: Int
    private val uniformLightStyles: Int
    private val uniformTime: Int
    private val uniformGamma: Int
    private val uniformLightParams: Int
    private val gammaUniform = Gamma().uniform()
    private val textures = TextureCache()
    private val worldModels: List<Batch> = world.models.getOrNull(0).orEmpty()
    private val brushModels: List<List<Batch>> = world.models
    private val mapTextures: List<Texture>
    private val lightmapTexture: Texture
    private val mesh: Mesh?
    private val lightTree = world.lightTree
    val hull = world.hull
    private val modelRenderer = content?.let { ModelRenderer(it, lightTree) }
    private val effectRenderer = content?.let { EffectRenderer(it) }
    private val camera =
        PerspectiveCamera(
                90f,
                Gdx.graphics.width.toFloat().coerceAtLeast(1f),
                Gdx.graphics.height.toFloat().coerceAtLeast(1f),
            )
            .apply {
                up.set(0f, 0f, 1f)
                near = 1f
                far = 32768f
                update()
            }
    private val lightStyles = FloatArray(FULL_BRIGHT + 1)
    private val identity = Matrix4()
    private var disposed = false

    init {
        if (!shaderProgram.isCompiled) {
            shaderProgram.dispose()
            throw GdxRuntimeException("Failed to compile world shader: ${shaderProgram.log}")
        }

        uniformViewProjection = shaderProgram.fetchUniformLocation("u_viewProjection", false)
        uniformModel = shaderProgram.fetchUniformLocation("u_model", false)
        uniformTexture = shaderProgram.fetchUniformLocation("u_texture", false)
        uniformLightmap = shaderProgram.fetchUniformLocation("u_lightmap", false)
        uniformLightStyles = shaderProgram.fetchUniformLocation("u_lightStyles[0]", false)
        uniformTime = shaderProgram.fetchUniformLocation("u_time", false)
        uniformGamma = shaderProgram.fetchUniformLocation("u_gamma", false)
        uniformLightParams = shaderProgram.fetchUniformLocation("u_lightParams", false)

        mapTextures =
            world.textures.map { image ->
                textures.get(
                    key = image.key,
                    image = image,
                    mipmaps = true,
                    wrap = Texture.TextureWrap.Repeat,
                )
            }
        lightmapTexture =
            textures.get(
                key = world.lightmap.key,
                image = world.lightmap,
                mipmaps = false,
                wrap = Texture.TextureWrap.ClampToEdge,
            )
        mesh =
            if (world.vertices.isNotEmpty()) {
                Mesh(
                    vertices = world.vertices,
                    indices = world.indices,
                    program = shaderProgram,
                    strideBytes = WORLD_VERTEX_FLOATS * 4,
                    attributes =
                        listOf(
                            Mesh.Attribute("a_position", 3, 0),
                            Mesh.Attribute("a_uv", 2, 12),
                            Mesh.Attribute("a_lightmapUv", 2, 20),
                            Mesh.Attribute("a_styleStep", 1, 28),
                            Mesh.Attribute("a_styles", 4, 32),
                            Mesh.Attribute("a_flags", 1, 48),
                        ),
                )
            } else {
                null
            }
    }

    fun render(
        width: Int,
        height: Int,
        scene: PresentedScene,
        styles: Map<Int, ByteArray>,
        time: Float,
    ) {
        val [origin, angles, _, fov] = scene.camera
        val viewWidth = width.coerceAtLeast(1)
        val viewHeight = height.coerceAtLeast(1)
        if (
            camera.viewportWidth != viewWidth.toFloat() ||
                camera.viewportHeight != viewHeight.toFloat()
        ) {
            resize(viewWidth, viewHeight)
        }
        applyCamera(origin, angles, fov)
        val gl = Gdx.gl

        gl.glViewport(0, 0, viewWidth, viewHeight)
        gl.glClearColor(background.r, background.g, background.b, background.a)
        gl.glClearDepthf(1f)
        gl.glColorMask(true, true, true, true)
        gl.glDepthMask(true)
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT or GL20.GL_DEPTH_BUFFER_BIT)
        gl.glEnable(GL20.GL_DEPTH_TEST)
        gl.glDepthFunc(GL20.GL_LEQUAL)
        gl.glEnable(GL20.GL_CULL_FACE)
        gl.glCullFace(GL20.GL_BACK)
        gl.glFrontFace(GL20.GL_CW)
        gl.glDisable(GL20.GL_BLEND)

        shaderProgram.bind()
        shaderProgram.setUniformMatrix(uniformViewProjection, camera.combined)
        shaderProgram.setUniformMatrix(uniformModel, identity)
        shaderProgram.setUniformi(uniformTexture, 0)
        shaderProgram.setUniformi(uniformLightmap, 1)
        shaderProgram.setUniformf(uniformTime, time)
        shaderProgram.setUniform4fv(uniformGamma, gammaUniform, 0, 4)
        shaderProgram.setUniform4fv(uniformLightParams, gammaUniform, 4, 4)
        fillLightStyles(styles, time)
        shaderProgram.setUniform1fv(uniformLightStyles, lightStyles, 0, lightStyles.size)

        lightmapTexture.bind(1)
        mesh?.bind()
        for ([texture, first, count] in worldModels) {
            mapTextures[texture].bind(0)
            mesh?.render(first, count)
        }
        for ([brushModel, brushOrigin, brushAngles] in brushes(scene)) {
            val batches = brushModels.getOrNull(brushModel) ?: continue
            shaderProgram.setUniformMatrix(
                uniformModel,
                entityMatrix(brushOrigin, brushAngles),
            )
            for ([texture, first, count] in batches) {
                mapTextures[texture].bind(0)
                mesh?.render(first, count)
            }
        }
        shaderProgram.setUniformMatrix(uniformModel, identity)
        mesh?.unbind()
        modelRenderer?.render(
            camera.combined,
            scene,
            lightStyles,
            gammaUniform,
            origin,
            angles,
        ) { flashes, guns ->
            effectRenderer?.render(camera.combined, scene, origin, angles, flashes, guns)
        }
        Gdx.gl20.glUseProgram(0)
        gl.glDisable(GL20.GL_DEPTH_TEST)
        gl.glDisable(GL20.GL_CULL_FACE)
        gl.glDisable(GL20.GL_BLEND)
        gl.glDepthMask(true)
        gl.glActiveTexture(GL20.GL_TEXTURE0)
    }

    private fun brushes(scene: PresentedScene): List<RenderBrush> {
        val result = ArrayList<RenderBrush>()

        for ([entity, origin, angles] in scene.entities) {
            if (entity.number == 0 || entity.number == scene.viewEntity) continue
            if ((entity.floatField("effects").toLong() and 128L) != 0L) continue

            val modelIndex = entity.intField("modelindex")
            val modelName = scene.modelNames[modelIndex]?.replace('\\', '/') ?: continue
            if (!modelName.startsWith("*")) continue

            val model = modelName.substring(1).toIntOrNull() ?: continue

            result.add(
                RenderBrush(
                    model = model,
                    origin = origin,
                    angles = angles,
                )
            )
        }

        return result
    }

    fun resize(
        width: Int,
        height: Int,
    ) {
        if (width <= 0 || height <= 0) return
        camera.viewportWidth = width.toFloat()
        camera.viewportHeight = height.toFloat()
        camera.update()
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        mesh?.dispose()
        modelRenderer?.dispose()
        effectRenderer?.dispose()
        textures.dispose()
        shaderProgram.dispose()
    }

    private fun applyCamera(
        origin: Vector3,
        angles: Vector3,
        fov: Float,
    ) {
        val pitch = angles.x * MathUtils.degreesToRadians
        val yaw = angles.y * MathUtils.degreesToRadians
        val roll = angles.z * MathUtils.degreesToRadians

        val sp = MathUtils.sin(pitch)
        val cp = MathUtils.cos(pitch)
        val sy = MathUtils.sin(yaw)
        val cy = MathUtils.cos(yaw)
        val sr = MathUtils.sin(roll)
        val cr = MathUtils.cos(roll)

        camera.position.set(origin)
        camera.direction.set(cp * cy, cp * sy, -sp)
        camera.up.set(cr * sp * cy + sr * sy, cr * sp * sy - sr * cy, cr * cp)

        if (fov > 0f) {
            val baseAspect = 4f / 3f
            val half = fov.coerceIn(1f, 179f) * 0.5f * MathUtils.degreesToRadians
            val vertical = atan(tan(half) / baseAspect) * 2f
            camera.fieldOfView = (vertical * MathUtils.radiansToDegrees).coerceIn(1f, 179f)
        }
        camera.update()
    }

    private fun fillLightStyles(
        styles: Map<Int, ByteArray>,
        time: Float,
    ) {
        for (index in 0 until FULL_BRIGHT) {
            lightStyles[index] = 1f
        }
        for ([index, pattern] in styles) {
            if (index in 0 until FULL_BRIGHT) {
                lightStyles[index] = styleBrightness(pattern, time)
            }
        }
        lightStyles[FULL_BRIGHT] = 1f
    }

    private fun styleBrightness(
        pattern: ByteArray,
        time: Float,
    ): Float {
        if (pattern.isEmpty()) return 1f
        val at = ((max(time, 0f) * 10f).toInt()) % pattern.size
        val raw = pattern[at].toInt() and 0xFF
        val lower = if (raw in 'A'.code..'Z'.code) raw + ('a' - 'A') else raw
        val clamped = lower.coerceIn('a'.code, 'z'.code)
        return (clamped - 'a'.code) * 22f / 256f
    }
}

private fun entityMatrix(
    origin: Vector3,
    angles: Vector3,
): Matrix4 {
    val matrix = Matrix4().idt()
    matrix.translate(origin.x, origin.y, origin.z)
    matrix.rotate(Vector3.Z, angles.y)
    matrix.rotate(Vector3.Y, -angles.x)
    matrix.rotate(Vector3.X, angles.z)

    return matrix
}

private data class RenderBrush(val model: Int, val origin: Vector3, val angles: Vector3)

private data class Gamma(
    val gamma: Float = 2.5f,
    val brightness: Float = 0f,
    val texgamma: Float = 2f,
    val lightgamma: Float = 2.5f,
    val overbright: Boolean = false,
) {
    fun uniform(): FloatArray {
        val raise = if (overbright) 1f else 2f.pow(1f / lightgamma)
        val doubled = if (overbright) 2f else 1f
        return floatArrayOf(
            texgamma / gamma,
            lightgamma,
            1f / gamma,
            kneePoint(),
            brightness,
            raise,
            doubled,
            0f,
        )
    }

    private fun kneePoint(): Float =
        when {
            brightness <= 0f -> 0.125f
            brightness <= 1f -> 0.125f - brightness * brightness * 0.075f
            else -> 0.05f
        }
}
