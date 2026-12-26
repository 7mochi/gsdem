package io.github.nanamochi.gsdem.graphics

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.PerspectiveCamera
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException
import io.github.nanamochi.gsdem.gamedata.formats.Bsp

private const val VERTEX_FLOATS = 7
private const val ATLAS_WIDTH = 2048
private const val LUXEL = 16f
private const val BSP_WORLD_VERTEX_SHADER = "shaders/bsp_world_batch.vert"
private const val BSP_WORLD_FRAGMENT_SHADER = "shaders/bsp_world_batch.frag"

/** Renders a parsed GoldSrc BSP world using textures and a lightmap atlas. */
class BspWorldRenderer(
    bsp: Bsp,
    textures: List<Bsp.Texture>,
    lightmaps: List<Bsp.Lightmap?>,
) : Disposable {
    private var disposed = false
    private val uniformProjViewTrans: Int
    private val uniformDiffuseTexture: Int
    private val uniformLightmapTexture: Int
    private val lightmapTexture: Texture
    private val mapTextures: List<Texture>
    private val batches: List<Batch>
    private val camera =
        PerspectiveCamera(90f, Gdx.graphics.width.toFloat(), Gdx.graphics.height.toFloat()).apply {
            up.set(0f, 0f, 1f)
            near = 1f
            far = 32768f
            update()
        }
    private val shaderProgram =
        ShaderProgram(
            Gdx.files.internal(BSP_WORLD_VERTEX_SHADER).readString(),
            Gdx.files.internal(BSP_WORLD_FRAGMENT_SHADER).readString(),
        )

    init {
        if (!shaderProgram.isCompiled) {
            shaderProgram.dispose()
            throw GdxRuntimeException("Failed to compile BSP shader: ${shaderProgram.log}")
        }

        uniformProjViewTrans = shaderProgram.fetchUniformLocation("u_projViewTrans", false)
        uniformDiffuseTexture = shaderProgram.fetchUniformLocation("u_diffuseTexture", false)
        uniformLightmapTexture = shaderProgram.fetchUniformLocation("u_lightmapTexture", false)

        var createdLightmap: Texture? = null
        var createdMaps: MutableList<Texture>? = null
        var createdBatches: MutableList<Batch>? = null
        try {
            val faceIndices = bsp.worldFaces()
            val [pixels, height, placements] = buildLightmapAtlas(faceIndices, lightmaps)
            val lightmap = createTexture(ATLAS_WIDTH, height, pixels)
            createdLightmap = lightmap
            lightmap.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
            lightmap.setWrap(
                Texture.TextureWrap.ClampToEdge,
                Texture.TextureWrap.ClampToEdge,
            )

            val maps = ArrayList<Texture>(textures.size)
            createdMaps = maps
            for (texture in textures) {
                val created =
                    when (texture) {
                        is Bsp.Texture.Embedded ->
                            createTexture(
                                texture.texture.width,
                                texture.texture.height,
                                texture.texture.toRgba(),
                            )
                        else -> createMissingTexture()
                    }
                maps.add(created)
                created.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
                created.setWrap(
                    Texture.TextureWrap.Repeat,
                    Texture.TextureWrap.Repeat,
                )
            }

            val built = ArrayList<Batch>()
            createdBatches = built
            bsp.buildBatches(
                faceIndices = faceIndices,
                textures = textures,
                mapTextures = maps,
                lightmaps = lightmaps,
                placements = placements,
                atlasHeight = height,
                out = built,
            )

            lightmapTexture = lightmap
            mapTextures = maps
            batches = built
        } catch (cause: Exception) {
            createdBatches?.forEach { it.mesh.dispose() }
            createdMaps?.forEach { it.dispose() }
            createdLightmap?.dispose()
            shaderProgram.dispose()

            throw cause
        }
    }

    fun render(origin: Vector3, angles: Vector3, fov: Float) {
        applyCamera(origin, angles, fov)
        val gl = Gdx.gl
        gl.glEnable(GL20.GL_DEPTH_TEST)
        gl.glDepthFunc(GL20.GL_LEQUAL)
        gl.glDepthMask(true)
        gl.glDisable(GL20.GL_BLEND)
        gl.glDisable(GL20.GL_CULL_FACE)

        shaderProgram.bind()
        shaderProgram.setUniformMatrix(uniformProjViewTrans, camera.combined)
        shaderProgram.setUniformi(uniformDiffuseTexture, 0)
        shaderProgram.setUniformi(uniformLightmapTexture, 1)
        lightmapTexture.bind(1)
        for ([texture, mesh] in batches) {
            texture.bind(0)
            mesh.render(shaderProgram, GL20.GL_TRIANGLES)
        }

        gl.glDisable(GL20.GL_DEPTH_TEST)
        gl.glDisable(GL20.GL_BLEND)
        gl.glActiveTexture(GL20.GL_TEXTURE0)
    }

    fun resize(width: Int, height: Int) {
        camera.viewportWidth = width.toFloat()
        camera.viewportHeight = height.toFloat()
        camera.update()
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        batches.forEach { it.mesh.dispose() }
        mapTextures.forEach { it.dispose() }
        lightmapTexture.dispose()
        shaderProgram.dispose()
    }

    private fun applyCamera(origin: Vector3, angles: Vector3, fov: Float) {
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

        if (fov > 0f) camera.fieldOfView = fov.coerceIn(1f, 179f)
        camera.update()
    }
}

private data class LightmapPlacement(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

private data class LightmapAtlas(
    val pixels: ByteArray,
    val height: Int,
    val placements: Map<Int, LightmapPlacement>,
)

private data class ShelfPacker(private val width: Int) {
    private var x = 0
    private var y = 0
    private var row = 0

    val height: Int
        get() = y + row

    fun place(width: Int, height: Int): Pair<Int, Int> {
        if (x + width > this.width) {
            x = 0
            y += row
            row = 0
        }
        val at = x to y
        x += width
        row = maxOf(row, height)
        return at
    }
}

private data class Batch(val texture: Texture, val mesh: Mesh)

private fun Bsp.worldFaces(): IntRange {
    val [_, _, _, _, _, firstFace, faceCount] = models.firstOrNull() ?: return 0..0
    val first = firstFace.coerceAtLeast(0)

    return first until (first + faceCount.coerceAtLeast(0)).coerceAtMost(faces.size)
}

private fun buildLightmapAtlas(
    faceIndices: IntRange,
    lightmaps: List<Bsp.Lightmap?>,
): LightmapAtlas {
    val packer = ShelfPacker(ATLAS_WIDTH)
    packer.place(3, 3)

    val placements = HashMap<Int, LightmapPlacement>()
    for (faceIndex in faceIndices) {
        val [_, _, width, height, _, _] = lightmaps.getOrNull(faceIndex) ?: continue
        val [x, y] = packer.place(width + 2, height + 2)
        placements[faceIndex] = LightmapPlacement(x, y, width, height)
    }

    val atlasHeight = MathUtils.nextPowerOfTwo(packer.height.coerceAtLeast(4))
    val pixels = ByteArray(ATLAS_WIDTH * atlasHeight * 4)
    for (y in 0 until 3) {
        for (x in 0 until 3) {
            val at = (y * ATLAS_WIDTH + x) * 4
            pixels[at] = -1
            pixels[at + 1] = -1
            pixels[at + 2] = -1
            pixels[at + 3] = -1
        }
    }

    for ([faceIndex, placement] in placements) {
        val [_, _, width, height, _, lightData] = lightmaps.getOrNull(faceIndex) ?: continue
        val styleBytes = width * height * 3
        if (lightData.size < styleBytes) continue

        for (y in 0 until placement.height + 2) {
            for (x in 0 until placement.width + 2) {
                val sourceX = (x - 1).coerceIn(0, width - 1)
                val sourceY = (y - 1).coerceIn(0, height - 1)
                val source = (sourceY * width + sourceX) * 3
                val target = ((placement.y + y) * ATLAS_WIDTH + placement.x + x) * 4
                pixels[target] = lightData[source]
                pixels[target + 1] = lightData[source + 1]
                pixels[target + 2] = lightData[source + 2]
                pixels[target + 3] = -1
            }
        }
    }

    return LightmapAtlas(pixels, atlasHeight, placements)
}

private fun Bsp.buildBatches(
    faceIndices: IntRange,
    textures: List<Bsp.Texture>,
    mapTextures: List<Texture>,
    lightmaps: List<Bsp.Lightmap?>,
    placements: Map<Int, LightmapPlacement>,
    atlasHeight: Int,
    out: MutableList<Batch>,
) {
    val verticesByTexture = LinkedHashMap<Int, ArrayList<Float>>()
    for (faceIndex in faceIndices) {
        val face = faces.getOrNull(faceIndex) ?: continue
        val info = textureInfo.getOrNull(face.textureInfo) ?: continue
        val textureIndex = info.textureIndex
        val texture = textures.getOrNull(textureIndex) ?: continue
        if (texture.name.lowercase().startsWith("sky")) continue

        val points = facePoints(face) ?: continue
        if (points.size < 3) continue

        val textureWidth = texture.width.coerceAtLeast(1).toFloat()
        val textureHeight = texture.height.coerceAtLeast(1).toFloat()

        val lightmap = lightmaps.getOrNull(faceIndex)
        val placement = placements[faceIndex]
        val out = verticesByTexture.getOrPut(textureIndex) { ArrayList() }
        val root = points[0]
        for (i in 1 until points.size - 1) {
            out.appendVertex(
                root,
                info,
                textureWidth,
                textureHeight,
                lightmap,
                placement,
                atlasHeight,
            )
            out.appendVertex(
                points[i],
                info,
                textureWidth,
                textureHeight,
                lightmap,
                placement,
                atlasHeight,
            )
            out.appendVertex(
                points[i + 1],
                info,
                textureWidth,
                textureHeight,
                lightmap,
                placement,
                atlasHeight,
            )
        }
    }

    for ([textureIndex, values] in verticesByTexture) {
        if (values.isEmpty()) continue

        val vertexCount = values.size / VERTEX_FLOATS
        val mesh =
            Mesh(
                false,
                vertexCount,
                0,
                VertexAttribute.Position(),
                VertexAttribute.TexCoords(0),
                VertexAttribute.TexCoords(1),
            )
        out.add(Batch(mapTextures[textureIndex], mesh))
        mesh.setVertices(values.toFloatArray())
    }
}

private fun MutableList<Float>.appendVertex(
    point: Vector3,
    info: Bsp.TexInfo,
    textureWidth: Float,
    textureHeight: Float,
    lightmap: Bsp.Lightmap?,
    placement: LightmapPlacement?,
    atlasHeight: Int,
) {
    val s = point.dot(info.sAxis) + info.sShift
    val t = point.dot(info.tAxis) + info.tShift
    add(point.x)
    add(point.y)
    add(point.z)
    add(s / textureWidth)
    add(t / textureHeight)
    if (lightmap != null && placement != null) {
        add((placement.x + 1f + s / LUXEL - lightmap.minS + 0.5f) / ATLAS_WIDTH)
        add((placement.y + 1f + t / LUXEL - lightmap.minT + 0.5f) / atlasHeight)
    } else {
        add(0.5f / ATLAS_WIDTH)
        add(0.5f / atlasHeight)
    }
}

private fun Bsp.facePoints(face: Bsp.Face): List<Vector3>? {
    if (face.edgeCount < 3) return null

    val points = ArrayList<Vector3>(face.edgeCount)
    for (index in 0 until face.edgeCount) {
        val surfaceEdge = surfaceEdges.getOrNull(face.firstEdge + index) ?: return null
        val forward = surfaceEdge >= 0
        val [v0, v1] = edges.getOrNull(if (forward) surfaceEdge else -surfaceEdge) ?: return null
        val vertex = vertices.getOrNull(if (forward) v0 else v1) ?: return null
        points.add(vertex)
    }

    return points
}

private fun createTexture(width: Int, height: Int, rgba: ByteArray): Texture {
    val pixmap = Pixmap(width, height, Pixmap.Format.RGBA8888)
    val buffer = pixmap.pixels
    buffer.clear()
    buffer.put(rgba)
    buffer.flip()

    val texture = Texture(pixmap)
    pixmap.dispose()

    return texture
}

private fun createMissingTexture(): Texture {
    val pixmap = Pixmap(16, 16, Pixmap.Format.RGBA8888)
    for (y in 0 until 16) {
        for (x in 0 until 16) {
            val magenta = ((x / 8) + (y / 8)) % 2 == 0
            pixmap.drawPixel(x, y, if (magenta) 0xFF00FFFF.toInt() else 0x000000FF)
        }
    }
    val texture = Texture(pixmap)
    pixmap.dispose()

    return texture
}
