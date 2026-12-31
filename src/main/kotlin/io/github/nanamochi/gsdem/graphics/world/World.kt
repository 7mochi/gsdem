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
import kotlin.math.max

internal const val WORLD_VERTEX_FLOATS = 13
internal const val ATLAS_WIDTH = 2048
internal const val LUXEL = 16f
internal const val FULL_BRIGHT = 64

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

    init {
        val materials =
            Materials(
                runCatching { content.read("sound/materials.txt").decodeToString() }
                    .getOrNull()
                    .orEmpty()
            )
        hull = buildHull(bsp, materials)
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
                        )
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
                        )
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
                    )
                )
            }
        }

        val atlasHeight = MathUtils.nextPowerOfTwo(max(packer.height, 4))
        val atlasPixels = ByteArray(ATLAS_WIDTH * atlasHeight * 4)
        fillAtlas(atlasPixels, lights)

        val vertices = ArrayList<Float>()
        val indicesByModel = List(bsp.models.size) { LinkedHashMap<Int, ArrayList<Int>>() }
        for ([model, texture, points, info, light, warp, scroll, twoSided] in polygons) {
            val [_, textureWidth, textureHeight, _] = textures[texture]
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

        for ([_, _, width, mapHeight, _, lightX, lightY, lightData] in lights.values) {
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
