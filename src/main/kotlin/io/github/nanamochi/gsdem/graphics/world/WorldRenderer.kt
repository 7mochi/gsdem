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
import io.github.nanamochi.gsdem.gamedata.formats.Tga
import io.github.nanamochi.gsdem.gamedata.formats.Wad
import io.github.nanamochi.gsdem.graphics.effect.EffectRenderer
import io.github.nanamochi.gsdem.graphics.gl.Mesh
import io.github.nanamochi.gsdem.graphics.gl.TextureCache
import io.github.nanamochi.gsdem.graphics.gl.TextureImage
import io.github.nanamochi.gsdem.graphics.model.ModelRenderer
import io.github.nanamochi.gsdem.simulation.PresentedScene
import io.github.nanamochi.gsdem.simulation.state.DynamicLight
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

private const val MOST_LIGHTS = 32
private val SKY_FACES = listOf("rt", "lf", "bk", "ft", "up", "dn")
private val SKY_AXES =
    arrayOf(
        intArrayOf(3, -1, 2),
        intArrayOf(-3, 1, 2),
        intArrayOf(1, 3, 2),
        intArrayOf(-1, -3, 2),
        intArrayOf(-2, -1, 3),
        intArrayOf(2, -1, -3),
    )

internal class WorldRenderer(
    private val world: World,
    private val background: Color,
    content: GameContent? = null,
) : Disposable {
    private val shaderProgram =
        ShaderProgram(
            Gdx.files.internal("shaders/world.vert").readString(),
            Gdx.files.internal("shaders/world.frag").readString(),
        )
    private val decalShaderProgram =
        ShaderProgram(
            Gdx.files.internal("shaders/world.vert").readString(),
            Gdx.files.internal("shaders/decal.frag").readString(),
        )
    private val skyShaderProgram =
        ShaderProgram(
            Gdx.files.internal("shaders/sky.vert").readString(),
            Gdx.files.internal("shaders/sky.frag").readString(),
        )
    private val uniformViewProjection: Int
    private val uniformModel: Int
    private val uniformTexture: Int
    private val uniformLightmap: Int
    private val uniformLightStyles: Int
    private val uniformTime: Int
    private val uniformGamma: Int
    private val uniformLightParams: Int
    private val uniformLightCount: Int
    private val uniformLights: Int
    private val uniformDecalViewProjection: Int
    private val uniformDecalModel: Int
    private val uniformDecalTexture: Int
    private val uniformDecalLightmap: Int
    private val uniformDecalLightStyles: Int
    private val uniformDecalGamma: Int
    private val uniformDecalLightParams: Int
    private val uniformDecalLightCount: Int
    private val uniformDecalLights: Int
    private val uniformSkyViewProjection: Int
    private val uniformSkyTexture: Int
    private val gammaUniform = Gamma().uniform()
    private val lightUniforms = FloatArray(2 * MOST_LIGHTS * 4)
    private var lightCount = 0
    private val textures = TextureCache()
    private val worldAttributes =
        listOf(
            Mesh.Attribute("a_position", 3, 0),
            Mesh.Attribute("a_uv", 2, 12),
            Mesh.Attribute("a_lightmapUv", 2, 20),
            Mesh.Attribute("a_styleStep", 1, 28),
            Mesh.Attribute("a_styles", 4, 32),
            Mesh.Attribute("a_flags", 1, 48),
        )
    private val worldModels: List<Batch> = world.models.getOrNull(0).orEmpty()
    private val brushModels: List<List<Batch>> = world.models
    private val mapTextures: List<Texture>
    private val lightmapTexture: Texture
    private val mesh: Mesh?
    private val skyTextures: List<Texture>
    private val skyMesh: Mesh?
    private val decalWad = runCatching {
        content?.read("decals.wad")
    }
        .getOrNull()
        ?.let { runCatching { Wad(it) }.getOrNull() }
    private val decalNames = HashMap<String, Int>()
    private val decalImages = HashMap<Int, DecalImage?>()
    private var decalMesh: Mesh? = null
    private var decalRevision: Long = -1L
    private val decalBatches = ArrayList<DecalBatch>()
    private val decalGeometries = HashMap<Long, DecalGeometry>()
    private val decalOrder = ArrayList<Long>()
    private val decalChunks = ArrayList<FloatArray>()
    private var decalVertexCount = 0
    private val lightTree = world.lightTree
    val hull = world.hull
    private val modelRenderer = content?.let { ModelRenderer(it, lightTree) }
    private val effectRenderer = content?.let { EffectRenderer(it, hull) }
    private val camera =
        PerspectiveCamera(
                90f,
                Gdx.graphics.width.toFloat().coerceAtLeast(1f),
                Gdx.graphics.height.toFloat().coerceAtLeast(1f),
            )
            .apply {
                up.set(0f, 0f, 1f)
                near = 4f
                far = 8192f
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
        if (!decalShaderProgram.isCompiled) {
            shaderProgram.dispose()
            decalShaderProgram.dispose()
            throw GdxRuntimeException("Failed to compile decal shader: ${decalShaderProgram.log}")
        }
        if (!skyShaderProgram.isCompiled) {
            shaderProgram.dispose()
            decalShaderProgram.dispose()
            skyShaderProgram.dispose()
            throw GdxRuntimeException("Failed to compile sky shader: ${skyShaderProgram.log}")
        }

        uniformViewProjection = shaderProgram.fetchUniformLocation("u_viewProjection", false)
        uniformModel = shaderProgram.fetchUniformLocation("u_model", false)
        uniformTexture = shaderProgram.fetchUniformLocation("u_texture", false)
        uniformLightmap = shaderProgram.fetchUniformLocation("u_lightmap", false)
        uniformLightStyles = shaderProgram.fetchUniformLocation("u_lightStyles[0]", false)
        uniformTime = shaderProgram.fetchUniformLocation("u_time", false)
        uniformGamma = shaderProgram.fetchUniformLocation("u_gamma", false)
        uniformLightParams = shaderProgram.fetchUniformLocation("u_lightParams", false)
        uniformLightCount = shaderProgram.fetchUniformLocation("u_lightCount", false)
        uniformLights = shaderProgram.fetchUniformLocation("u_lights[0]", false)
        uniformDecalViewProjection =
            decalShaderProgram.fetchUniformLocation("u_viewProjection", false)
        uniformDecalModel = decalShaderProgram.fetchUniformLocation("u_model", false)
        uniformDecalTexture = decalShaderProgram.fetchUniformLocation("u_texture", false)
        uniformDecalLightmap = decalShaderProgram.fetchUniformLocation("u_lightmap", false)
        uniformDecalLightStyles = decalShaderProgram.fetchUniformLocation("u_lightStyles[0]", false)
        uniformDecalGamma = decalShaderProgram.fetchUniformLocation("u_gamma", false)
        uniformDecalLightParams = decalShaderProgram.fetchUniformLocation("u_lightParams", false)
        uniformDecalLightCount = decalShaderProgram.fetchUniformLocation("u_lightCount", false)
        uniformDecalLights = decalShaderProgram.fetchUniformLocation("u_lights[0]", false)
        uniformSkyViewProjection = skyShaderProgram.fetchUniformLocation("u_viewProjection", false)
        uniformSkyTexture = skyShaderProgram.fetchUniformLocation("u_texture", false)
        decalWad?.entries?.forEachIndexed { index, entry ->
            val name = entry.name.lowercase()
            if (name !in decalNames) decalNames[name] = index
        }

        mapTextures =
            world.textures.map { image ->
                textures.get(
                    key = image.key,
                    image = image,
                    mipmaps = false,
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
                    attributes = worldAttributes,
                )
            } else {
                null
            }
        val skyImages = content?.let { loadSky(it, world.skyName) }.orEmpty()
        skyTextures = skyImages.map { image ->
            textures.get(
                key = image.key,
                image = image,
                mipmaps = false,
                wrap = Texture.TextureWrap.ClampToEdge,
            )
        }
        skyMesh =
            if (skyImages.size == SKY_FACES.size) {
                Mesh(
                    vertices = skyVertices(),
                    indices = IntArray(skyImages.size * 6) { it },
                    program = skyShaderProgram,
                    strideBytes = 5 * 4,
                    attributes =
                        listOf(
                            Mesh.Attribute("a_position", 3, 0),
                            Mesh.Attribute("a_uv", 2, 12),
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
        (val origin, val angles, val fov) = scene.camera
        val viewWidth = width.coerceAtLeast(1)
        val viewHeight = height.coerceAtLeast(1)
        if (
            camera.viewportWidth != viewWidth.toFloat() ||
                camera.viewportHeight != viewHeight.toFloat()
        ) {
            resize(viewWidth, viewHeight)
        }
        applyCamera(origin, angles, fov)
        if (scene.decalRevision != decalRevision) rebuildDecals(scene)
        val gl = Gdx.gl

        gl.glViewport(0, 0, viewWidth, viewHeight)
        gl.glClearColor(background.r, background.g, background.b, background.a)
        gl.glClearDepthf(1f)
        gl.glColorMask(true, true, true, true)
        gl.glDepthMask(true)
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT or GL20.GL_DEPTH_BUFFER_BIT)
        gl.glEnable(GL20.GL_DEPTH_TEST)
        gl.glDepthFunc(GL20.GL_LESS)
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
        fillLights(scene.lights, origin)
        shaderProgram.setUniformi(uniformLightCount, lightCount)
        shaderProgram.setUniform4fv(uniformLights, lightUniforms, 0, lightUniforms.size)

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
        drawDecals(scene)
        drawSky()
        gl.glEnable(GL20.GL_CULL_FACE)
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
                ),
            )
        }

        return result
    }

    private fun rebuildDecals(scene: PresentedScene) {
        decalRevision = scene.decalRevision
        for ((val id, val number, val name, val model, val origin) in scene.decals) {
            if (decalGeometries.containsKey(id)) continue

            val index = if (name != null) decalNames[name.lowercase()] ?: continue else number
            val image = decalImage(index) ?: continue
            val modelIndex = model ?: 0
            val vertices =
                world.decal(
                    modelIndex,
                    origin,
                    floatArrayOf(image.width.toFloat(), image.height.toFloat()),
                )
            decalGeometries[id] = DecalGeometry(modelIndex, index, vertices)
        }
        val alive = scene.decals.mapTo(HashSet()) { it.id }
        decalGeometries.keys.retainAll(alive)

        val ids = scene.decals.map { it.id }
        val onlyAdded =
            decalMesh != null &&
                decalOrder.size <= ids.size &&
                ids.subList(0, decalOrder.size) == decalOrder
        if (!onlyAdded) {
            decalOrder.clear()
            decalChunks.clear()
            decalBatches.clear()
            decalVertexCount = 0
        }
        val start = decalOrder.size
        for (index in start until ids.size) {
            val id = ids[index]
            decalOrder.add(id)
            val geometry = decalGeometries[id] ?: continue
            val count = geometry.vertices.size / WORLD_VERTEX_FLOATS
            if (count == 0) continue

            val first = decalVertexCount
            decalChunks.add(geometry.vertices)
            decalVertexCount += count
            val last = decalBatches.lastOrNull()
            if (last != null && last.model == geometry.model && last.texture == geometry.texture) {
                decalBatches[decalBatches.lastIndex] = last.copy(count = last.count + count)
            } else {
                decalBatches.add(
                    DecalBatch(
                        model = geometry.model,
                        texture = geometry.texture,
                        first = first,
                        count = count,
                    ),
                )
            }
        }

        decalMesh?.dispose()
        decalMesh = null
        if (decalVertexCount == 0) return

        val vertices = FloatArray(decalVertexCount * WORLD_VERTEX_FLOATS)
        var offset = 0
        for (chunk in decalChunks) {
            chunk.copyInto(vertices, offset)
            offset += chunk.size
        }
        decalMesh =
            Mesh(
                vertices = vertices,
                indices = IntArray(decalVertexCount) { it },
                program = decalShaderProgram,
                strideBytes = WORLD_VERTEX_FLOATS * 4,
                attributes = worldAttributes,
            )
    }

    private fun decalImage(index: Int): DecalImage? {
        if (decalImages.containsKey(index)) return decalImages[index]
        val graphics = decalWad?.let { wad ->
            wad.entries.getOrNull(index)?.let { entry ->
                runCatching {
                    val mip = wad.mipTexture(entry)
                    val image =
                        TextureImage(
                            key = "decal/$index",
                            width = mip.width,
                            height = mip.height,
                            pixels = mip.toDecalRgba(),
                        )
                    val texture =
                        textures.get(
                            key = image.key,
                            image = image,
                            mipmaps = false,
                            wrap = Texture.TextureWrap.ClampToEdge,
                        )
                    DecalImage(texture, mip.width, mip.height)
                }
                    .getOrNull()
            }
        }
        decalImages[index] = graphics
        return graphics
    }

    private fun drawDecals(scene: PresentedScene) {
        val mesh = decalMesh ?: return
        val gl = Gdx.gl
        decalShaderProgram.bind()
        decalShaderProgram.setUniformMatrix(uniformDecalViewProjection, camera.combined)
        decalShaderProgram.setUniformi(uniformDecalTexture, 0)
        decalShaderProgram.setUniformi(uniformDecalLightmap, 1)
        decalShaderProgram.setUniform4fv(uniformDecalGamma, gammaUniform, 0, 4)
        decalShaderProgram.setUniform4fv(uniformDecalLightParams, gammaUniform, 4, 4)
        decalShaderProgram.setUniform1fv(
            uniformDecalLightStyles,
            lightStyles,
            0,
            lightStyles.size,
        )
        decalShaderProgram.setUniformi(uniformDecalLightCount, lightCount)
        decalShaderProgram.setUniform4fv(
            uniformDecalLights,
            lightUniforms,
            0,
            lightUniforms.size,
        )
        gl.glEnable(GL20.GL_BLEND)
        gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        gl.glDepthMask(false)
        gl.glDisable(GL20.GL_CULL_FACE)
        lightmapTexture.bind(1)
        mesh.bind()

        decalShaderProgram.setUniformMatrix(uniformDecalModel, identity)
        for ([model, textureIndex, first, count] in decalBatches) {
            if (model != 0) continue
            val texture = decalImage(textureIndex)?.texture ?: continue
            texture.bind(0)
            mesh.render(first, count)
        }
        for ([brushModel, brushOrigin, brushAngles] in brushes(scene)) {
            decalShaderProgram.setUniformMatrix(
                uniformDecalModel,
                entityMatrix(brushOrigin, brushAngles),
            )
            for ([model, textureIndex, first, count] in decalBatches) {
                if (model != brushModel) continue
                val texture = decalImage(textureIndex)?.texture ?: continue
                texture.bind(0)
                mesh.render(first, count)
            }
        }

        mesh.unbind()
        gl.glDepthMask(true)
        gl.glEnable(GL20.GL_CULL_FACE)
        gl.glDisable(GL20.GL_BLEND)
    }

    private fun drawSky() {
        val mesh = skyMesh ?: return

        val gl = Gdx.gl
        skyShaderProgram.bind()
        skyShaderProgram.setUniformMatrix(uniformSkyViewProjection, camera.combined)
        skyShaderProgram.setUniformi(uniformSkyTexture, 0)

        gl.glEnable(GL20.GL_DEPTH_TEST)
        gl.glDepthFunc(GL20.GL_LEQUAL)
        gl.glDepthMask(false)
        gl.glDisable(GL20.GL_CULL_FACE)
        gl.glDisable(GL20.GL_BLEND)

        mesh.bind()
        for (index in skyTextures.indices) {
            skyTextures[index].bind(0)
            mesh.render(index * 6, 6)
        }
        mesh.unbind()

        gl.glDepthMask(true)
    }

    private fun loadSky(
        content: GameContent,
        name: String,
    ): List<TextureImage>? {
        val faces = ArrayList<TextureImage>(SKY_FACES.size)
        for (suffix in SKY_FACES) {
            val bytes =
                runCatching { content.read("gfx/env/${name.lowercase()}$suffix.tga") }.getOrNull()
                    ?: return null
            val image = runCatching { Tga(bytes) }.getOrNull() ?: return null
            faces.add(TextureImage("sky/$name/$suffix", image.width, image.height, image.rgba))
        }

        return faces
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
        decalMesh?.dispose()
        skyMesh?.dispose()
        modelRenderer?.dispose()
        effectRenderer?.dispose()
        textures.dispose()
        shaderProgram.dispose()
        decalShaderProgram.dispose()
        skyShaderProgram.dispose()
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

    private fun fillLights(
        lights: List<DynamicLight>,
        eye: Vector3,
    ) {
        lightUniforms.fill(0f)
        val active = lights.filter { !it.modelsOnly }.sortedBy { it.origin.dst2(eye) }
        lightCount = active.size.coerceAtMost(MOST_LIGHTS)
        for (slot in 0 until lightCount) {
            (val origin, val radius, val color) = active[slot]
            val at = 2 * slot * 4
            lightUniforms[at] = origin.x
            lightUniforms[at + 1] = origin.y
            lightUniforms[at + 2] = origin.z
            lightUniforms[at + 3] = radius
            lightUniforms[at + 4] = color.x / 256f
            lightUniforms[at + 5] = color.y / 256f
            lightUniforms[at + 6] = color.z / 256f
            lightUniforms[at + 7] = 0f
        }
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

private fun skyVertices(): FloatArray {
    val corners =
        arrayOf(
            -1f to -1f,
            -1f to 1f,
            1f to 1f,
            1f to -1f,
        )
    val triangles = intArrayOf(0, 1, 2, 0, 2, 3)
    val out = FloatArray(SKY_AXES.size * triangles.size * 5)
    var at = 0
    for (axis in SKY_AXES) {
        val quad = Array(4) { FloatArray(5) }
        for ([index, corner] in corners.withIndex()) {
            val [s, t] = corner
            val base = floatArrayOf(s, t, 1f)
            val direction =
                FloatArray(3) { k ->
                    val selector = axis[k]
                    if (selector < 0) -base[-selector - 1] else base[selector - 1]
                }
            quad[index][0] = direction[0]
            quad[index][1] = direction[1]
            quad[index][2] = direction[2]
            quad[index][3] = (s + 1f) / 2f
            quad[index][4] = 1f - (t + 1f) / 2f
        }
        for (index in triangles) {
            quad[index].copyInto(out, at)
            at += 5
        }
    }

    return out
}

private data class DecalGeometry(
    val model: Int,
    val texture: Int,
    val vertices: FloatArray,
)

private data class DecalBatch(
    val model: Int,
    val texture: Int,
    val first: Int,
    val count: Int,
)

private data class DecalImage(
    val texture: Texture,
    val width: Int,
    val height: Int,
)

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
