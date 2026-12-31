package io.github.nanamochi.gsdem.graphics.world

import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Bsp
import io.github.nanamochi.gsdem.graphics.gl.TextureImage
import io.github.nanamochi.gsdem.graphics.light.LightTree
import io.github.nanamochi.gsdem.simulation.Hull
import io.github.nanamochi.gsdem.simulation.Materials
import io.github.nanamochi.gsdem.simulation.buildHull
import kotlin.math.abs
import kotlin.math.max

internal const val WORLD_VERTEX_FLOATS = 13
internal const val ATLAS_WIDTH = 2048
internal const val LUXEL = 16f
internal const val FULL_BRIGHT = 64
private const val DECAL_DISTANCE = 4f
private const val DECAL_LIFT = 0.1f

internal class World(
    bsp: Bsp,
    content: GameContent,
) {
    val vertices: FloatArray
    val indices: IntArray
    val models: List<List<Batch>>
    val textures: List<TextureImage>
    val lightmap: TextureImage
    val missingTextures: List<String>
    val lightTree: LightTree = LightTree(bsp)
    val hull: Hull
    val skyName: String
    private val atlasHeight: Int
    private val surfaces: List<MutableList<WorldSurface>>

    init {
        val materials =
            Materials(
                runCatching { content.read("sound/materials.txt").decodeToString() }
                    .getOrNull()
                    .orEmpty(),
            )
        hull = buildHull(bsp, materials)
        skyName =
            bsp.entities
                .firstOrNull { it.properties["classname"] == "worldspawn" }
                ?.properties
                ?.get("skyname")
                ?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "desert"
        val bspTextures = bsp.loadTextures(content)
        val lightmaps = bsp.loadLightmaps()
        val textures = ArrayList<TextureImage>()
        val textureIndices = IntArray(bspTextures.size) { -1 }
        val missingNames = ArrayList<String>()
        val invisibleTextures =
            setOf(
                "clip",
                "null",
                "hint",
                "trigger",
                "aaatrigger",
                "nodraw",
                "invisible",
                "skip",
                "fog",
            )
        val missingIndex =
            if (bspTextures.any { it !is Bsp.Texture.Embedded }) {
                textures.size.also {
                    textures.add(
                        TextureImage(
                            key = "missing",
                            width = 16,
                            height = 16,
                            pixels = missingPixels(),
                        ),
                    )
                }
            } else {
                -1
            }

        for ([index, texture] in bspTextures.withIndex()) {
            when (texture) {
                is Bsp.Texture.Embedded -> {
                    val mip = texture.texture
                    textureIndices[index] = textures.size
                    textures.add(
                        TextureImage(
                            key = "world/${texture.name.lowercase()}",
                            width = mip.width,
                            height = mip.height,
                            pixels = mip.toRgba(),
                        ),
                    )
                }

                else -> {
                    missingNames.add(texture.name)
                    textureIndices[index] = missingIndex
                }
            }
        }

        val packer = ShelfPacker(ATLAS_WIDTH)
        packer.place(3, 3)

        val polygons = ArrayList<Polygon>()
        val lights = HashMap<Int, FaceLight>()

        for ([modelIndex, model] in bsp.models.withIndex()) {
            val first = model.firstFace.coerceAtLeast(0)
            val end = (first + model.faceCount.coerceAtLeast(0)).coerceAtMost(bsp.faces.size)
            for (faceIndex in first until end) {
                val face = bsp.faces.getOrNull(faceIndex) ?: continue
                val info = bsp.textureInfo.getOrNull(face.textureInfo) ?: continue

                val bspTextureIndex = info.textureIndex
                val textureIndex = textureIndices.getOrNull(bspTextureIndex) ?: continue

                val name = bspTextures.getOrNull(bspTextureIndex)?.name.orEmpty()
                val lowerName = name.lowercase()
                if (lowerName.startsWith("sky") || lowerName in invisibleTextures) continue

                val points = bsp.facePoints(face) ?: continue
                if (points.size < 3) continue

                val normal =
                    bsp.planes.getOrNull(face.plane)?.normal?.let {
                        if (face.planeSide != 0) Vector3(it).scl(-1f) else Vector3(it)
                    } ?: Vector3.Zero
                val warp = name.startsWith("!") || (info.flags and 1) != 0
                val scroll = modelIndex > 0 && lowerName.startsWith("scroll")
                val twoSided = modelIndex > 0 && warp
                val light =
                    lightmaps.getOrNull(faceIndex)?.let { map ->
                        faceLight(map, packer)
                    }
                if (light != null) lights[faceIndex] = light

                polygons.add(
                    Polygon(
                        model = modelIndex,
                        texture = textureIndex,
                        points = points,
                        info = info,
                        light = light,
                        warp = warp,
                        scroll = scroll,
                        twoSided = twoSided,
                        normal = normal,
                    ),
                )
            }
        }

        atlasHeight = MathUtils.nextPowerOfTwo(max(packer.height, 4))
        val atlasPixels = ByteArray(ATLAS_WIDTH * atlasHeight * 4)
        fillAtlas(atlasPixels, lights)
        surfaces = List(bsp.models.size) { ArrayList() }

        val vertices = ArrayList<Float>()
        val indicesByModel = List(bsp.models.size) { LinkedHashMap<Int, ArrayList<Int>>() }
        for ([model, texture, points, info, light, warp, scroll, twoSided, normal] in polygons) {
            (val textureWidth = width, val textureHeight = height) = textures[texture]
            val base = vertices.size / WORLD_VERTEX_FLOATS
            val styleStep =
                if (light != null) (light.width + 2).toFloat() / ATLAS_WIDTH.toFloat() else 0f
            val styles = light?.styles ?: floatArrayOf(FULL_BRIGHT.toFloat(), 255f, 255f, 255f)
            val flags =
                when {
                    warp -> 1f
                    scroll -> 2f
                    else -> 0f
                }
            if (!warp) {
                surfaces[model].add(
                    WorldSurface(
                        points = points,
                        normal = normal,
                        sAxis = info.sAxis,
                        sShift = info.sShift,
                        tAxis = info.tAxis,
                        tShift = info.tShift,
                        light = light,
                        styleStep = styleStep,
                        styles = styles,
                    ),
                )
            }

            for (point in points) {
                val s =
                    point.x * info.sAxis.x +
                        point.y * info.sAxis.y +
                        point.z * info.sAxis.z +
                        info.sShift
                val t =
                    point.x * info.tAxis.x +
                        point.y * info.tAxis.y +
                        point.z * info.tAxis.z +
                        info.tShift
                val diffuseS = if (warp) s else s / textureWidth.toFloat()
                val diffuseT = if (warp) t else t / textureHeight.toFloat()
                val lightS: Float
                val lightT: Float
                if (light != null) {
                    lightS = (light.x + 1f + s / LUXEL - light.minS + 0.5f) / ATLAS_WIDTH.toFloat()
                    lightT = (light.y + 1f + t / LUXEL - light.minT + 0.5f) / atlasHeight.toFloat()
                } else {
                    lightS = 1.5f / ATLAS_WIDTH.toFloat()
                    lightT = 1.5f / atlasHeight.toFloat()
                }

                vertices.add(point.x)
                vertices.add(point.y)
                vertices.add(point.z)
                vertices.add(diffuseS)
                vertices.add(diffuseT)
                vertices.add(lightS)
                vertices.add(lightT)
                vertices.add(styleStep)
                vertices.add(styles[0])
                vertices.add(styles[1])
                vertices.add(styles[2])
                vertices.add(styles[3])
                vertices.add(flags)
            }

            val list = indicesByModel[model].getOrPut(texture) { ArrayList() }
            for (i in 1 until points.size - 1) {
                list.add(base)
                list.add(base + i)
                list.add(base + i + 1)
                if (twoSided) {
                    list.add(base)
                    list.add(base + i + 1)
                    list.add(base + i)
                }
            }
        }

        val indices = ArrayList<Int>()
        val models = ArrayList<List<Batch>>(indicesByModel.size)
        for (byTexture in indicesByModel) {
            val batches = ArrayList<Batch>()
            for ([texture, list] in byTexture) {
                if (list.isEmpty()) continue

                batches.add(Batch(texture, indices.size, list.size))
                indices.addAll(list)
            }

            models.add(batches)
        }

        missingNames.sort()
        this.vertices = vertices.toFloatArray()
        this.indices = indices.toIntArray()
        this.models = models
        this.textures = textures
        this.lightmap =
            TextureImage(
                key = "lightmap",
                width = ATLAS_WIDTH,
                height = atlasHeight,
                pixels = atlasPixels,
            )
        this.missingTextures = missingNames.distinct()
    }

    fun decal(
        model: Int,
        centre: Vector3,
        size: FloatArray,
    ): FloatArray {
        val list = surfaces.getOrNull(model) ?: return FloatArray(0)
        val reach = max(size[0], size[1]) * 0.5f
        var total = 0
        val parts = ArrayList<FloatArray>()
        for (surface in list) {
            if (
                centre.x < surface.minimum.x - reach - DECAL_DISTANCE ||
                    centre.x > surface.maximum.x + reach + DECAL_DISTANCE ||
                    centre.y < surface.minimum.y - reach - DECAL_DISTANCE ||
                    centre.y > surface.maximum.y + reach + DECAL_DISTANCE ||
                    centre.z < surface.minimum.z - reach - DECAL_DISTANCE ||
                    centre.z > surface.maximum.z + reach + DECAL_DISTANCE
            ) {
                continue
            }
            val part = surface.decal(centre, size, atlasHeight)
            if (part.isNotEmpty()) {
                parts.add(part)
                total += part.size
            }
        }
        val out = FloatArray(total)
        var at = 0
        for (part in parts) {
            part.copyInto(out, at)
            at += part.size
        }
        return out
    }

    private fun faceLight(
        light: Bsp.Lightmap,
        packer: ShelfPacker,
    ): FaceLight? {
        val styles = light.styles.takeWhile { (it.toInt() and 0xFF) != 255 }
        if (styles.isEmpty()) return null

        val styleValues = FloatArray(4) { 255f }
        for (index in styles.indices.take(4)) {
            styleValues[index] = (styles[index].toInt() and 0xFF).toFloat()
        }

        val [packerX, packerY] = packer.place((light.width + 2) * styles.size, light.height + 2)

        return FaceLight(
            minS = light.minS,
            minT = light.minT,
            width = light.width,
            height = light.height,
            styles = styleValues,
            x = packerX,
            y = packerY,
            data = light,
        )
    }

    private fun fillAtlas(
        pixels: ByteArray,
        lights: Map<Int, FaceLight>,
    ) {
        for (y in 0 until 3) {
            for (x in 0 until 3) {
                val at = (y * ATLAS_WIDTH + x) * 4
                pixels[at] = -1
                pixels[at + 1] = -1
                pixels[at + 2] = -1
                pixels[at + 3] = -1
            }
        }

        for ((
            val width,
            val mapHeight = height,
            val lightX = x,
            val lightY = y,
            val lightData = data) in lights.values) {
            val styleCount = lightData.styles.count { (it.toInt() and 0xFF) != 255 }
            val perStyle = width * mapHeight * 3
            val data = lightData.data

            for (style in 0 until styleCount) {
                val left = lightX + style * (width + 2)
                val base = style * perStyle

                for (y in 0 until mapHeight + 2) {
                    val sourceY = (y - 1).coerceIn(0, mapHeight - 1)

                    for (x in 0 until width + 2) {
                        val sourceX = (x - 1).coerceIn(0, width - 1)
                        val source = base + (sourceY * width + sourceX) * 3
                        val target = ((lightY + y) * ATLAS_WIDTH + left + x) * 4
                        if (source + 2 < data.size) {
                            pixels[target] = data[source]
                            pixels[target + 1] = data[source + 1]
                            pixels[target + 2] = data[source + 2]
                            pixels[target + 3] = -1
                        }
                    }
                }
            }
        }
    }

    private fun missingPixels(): ByteArray {
        val pixels = ByteArray(16 * 16 * 4)
        for (y in 0 until 16) {
            for (x in 0 until 16) {
                val magenta = ((x / 8) + (y / 8)) % 2 == 0
                val at = (y * 16 + x) * 4
                pixels[at] = if (magenta) -1 else 0
                pixels[at + 1] = 0
                pixels[at + 2] = if (magenta) -1 else 0
                pixels[at + 3] = -1
            }
        }

        return pixels
    }
}

private fun decalClip(
    polygon: List<DecalCorner>,
    axis: Int,
    keep: (Float) -> Float,
): List<DecalCorner> {
    val out = ArrayList<DecalCorner>(polygon.size + 2)
    for (index in polygon.indices) {
        val [aPosition, aU, aV] = polygon[index]
        val [bPosition, bU, bV] = polygon[(index + 1) % polygon.size]
        val da = keep(if (axis == 0) aU else aV)
        val db = keep(if (axis == 0) bU else bV)
        if (da >= 0f) out.add(DecalCorner(aPosition, aU, aV))
        if ((da >= 0f) != (db >= 0f)) {
            val f = da / (da - db)
            out.add(
                DecalCorner(
                    position = Vector3(aPosition).lerp(bPosition, f),
                    u = aU + (bU - aU) * f,
                    v = aV + (bV - aV) * f,
                ),
            )
        }
    }
    return out
}

private fun normalOf(value: Vector3): Vector3? {
    val length = value.len()
    return if (length > 1e-6f) Vector3(value).scl(1f / length) else null
}

internal data class Batch(
    val texture: Int,
    val first: Int,
    val count: Int,
)

private data class FaceLight(
    val minS: Int,
    val minT: Int,
    val width: Int,
    val height: Int,
    val styles: FloatArray,
    val x: Int,
    val y: Int,
    val data: Bsp.Lightmap,
)

private data class Polygon(
    val model: Int,
    val texture: Int,
    val points: List<Vector3>,
    val info: Bsp.TexInfo,
    val light: FaceLight?,
    val warp: Boolean,
    val scroll: Boolean,
    val twoSided: Boolean,
    val normal: Vector3,
)

private class ShelfPacker(private val width: Int) {
    private var x = 0
    private var y = 0
    private var row = 0

    val height: Int
        get() = y + row

    fun place(
        width: Int,
        height: Int,
    ): Pair<Int, Int> {
        if (x + width > this.width) {
            x = 0
            y += row
            row = 0
        }

        val at = x to y
        x += width
        row = max(row, height)

        return at
    }
}

private data class DecalCorner(
    val position: Vector3,
    val u: Float,
    val v: Float,
)

private data class WorldSurface(
    val points: List<Vector3>,
    val normal: Vector3,
    val sAxis: Vector3,
    val sShift: Float,
    val tAxis: Vector3,
    val tShift: Float,
    val light: FaceLight?,
    val styleStep: Float,
    val styles: FloatArray,
) {
    val minimum: Vector3
    val maximum: Vector3

    init {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (point in points) {
            if (point.x < minX) minX = point.x
            if (point.y < minY) minY = point.y
            if (point.z < minZ) minZ = point.z
            if (point.x > maxX) maxX = point.x
            if (point.y > maxY) maxY = point.y
            if (point.z > maxZ) maxZ = point.z
        }
        minimum = Vector3(minX, minY, minZ)
        maximum = Vector3(maxX, maxY, maxZ)
    }

    fun decal(
        centre: Vector3,
        size: FloatArray,
        atlasHeight: Int,
    ): FloatArray {
        val plane = normal.dot(points[0])
        if (abs(normal.dot(centre) - plane) > DECAL_DISTANCE) return FloatArray(0)
        val down = normalOf(Vector3(normal).crs(sAxis)) ?: return FloatArray(0)
        if (down.dot(tAxis) < 0f) down.scl(-1f)
        val right = normalOf(Vector3(down).crs(normal)) ?: return FloatArray(0)
        if (right.dot(sAxis) < 0f) right.scl(-1f)

        val corners = points.map { point ->
            val delta = Vector3(point).sub(centre)
            DecalCorner(
                position = Vector3(point),
                u = delta.dot(right) / size[0] + 0.5f,
                v = delta.dot(down) / size[1] + 0.5f,
            )
        }
        var cut = corners
        for (axis in 0..1) {
            cut = decalClip(cut, axis) { it }
            cut = decalClip(cut, axis) { 1f - it }
            if (cut.size < 3) return FloatArray(0)
        }

        val out = FloatArray((cut.size - 2) * 3 * WORLD_VERTEX_FLOATS)
        var at = 0
        fun put(corner: DecalCorner) {
            val point = corner.position
            val s = point.x * sAxis.x + point.y * sAxis.y + point.z * sAxis.z + sShift
            val t = point.x * tAxis.x + point.y * tAxis.y + point.z * tAxis.z + tShift
            val lightmapS =
                if (light != null) {
                    (light.x + 1f - light.minS + 0.5f + s / LUXEL) / ATLAS_WIDTH
                } else {
                    1.5f / ATLAS_WIDTH
                }
            val lightmapT =
                if (light != null) {
                    (light.y + 1f - light.minT + 0.5f + t / LUXEL) / atlasHeight
                } else {
                    1.5f / atlasHeight
                }
            out[at] = point.x + normal.x * DECAL_LIFT
            out[at + 1] = point.y + normal.y * DECAL_LIFT
            out[at + 2] = point.z + normal.z * DECAL_LIFT
            out[at + 3] = corner.u
            out[at + 4] = corner.v
            out[at + 5] = lightmapS
            out[at + 6] = lightmapT
            out[at + 7] = styleStep
            out[at + 8] = styles[0]
            out[at + 9] = styles[1]
            out[at + 10] = styles[2]
            out[at + 11] = styles[3]
            out[at + 12] = 0f
            at += WORLD_VERTEX_FLOATS
        }
        for (index in 1 until cut.size - 1) {
            put(cut[0])
            put(cut[index])
            put(cut[index + 1])
        }
        return out
    }
}
