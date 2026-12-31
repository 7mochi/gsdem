package io.github.nanamochi.gsdem.graphics.model

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.gamedata.formats.Mdl
import io.github.nanamochi.gsdem.graphics.gl.TextureImage

internal class Model(
    val mdl: Mdl,
    path: String,
) {
    val textures: List<TextureImage>
    private val meshes = HashMap<Pair<Int, Int>, ModelMesh?>()

    init {
        val key = path.replace('\\', '/').lowercase()
        val modelTextures = ArrayList<TextureImage>(mdl.textures.size)

        for ([index, texture] in mdl.textures.withIndex()) {
            val transparent = if ((texture.flags and 0x40) != 0) 255 else -1
            val pixels = runCatching {
                texture.palette.toRgba(texture.pixels, transparent)
            }
                .getOrElse { ByteArray(texture.width * texture.height * 4) { 0xFF.toByte() } }
            modelTextures.add(
                TextureImage(
                    key = "model/$key/$index",
                    width = texture.width,
                    height = texture.height,
                    pixels = pixels,
                ),
            )
        }

        if (modelTextures.isEmpty()) {
            modelTextures.add(
                TextureImage(
                    key = "model/$key/fallback",
                    width = 1,
                    height = 1,
                    pixels = byteArrayOf(-1, -1, -1, -1),
                ),
            )
        }

        textures = modelTextures
    }

    fun mesh(body: Int, skin: Int): ModelMesh? {
        val key = body to skin
        if (meshes.containsKey(key)) return meshes[key]

        val built = buildMesh(body, skin)
        meshes[key] = built

        return built
    }

    private fun buildMesh(body: Int, skin: Int): ModelMesh? {
        val family =
            mdl.skinFamilies.getOrNull(skin.coerceAtLeast(0)) ?: mdl.skinFamilies.firstOrNull()
        val perTexture = LinkedHashMap<Int, ArrayList<TemplateVertex>>()

        for ((val base, val submodels = models) in mdl.bodyParts) {
            val count = submodels.size
            if (count == 0) continue

            val divisor = base.coerceAtLeast(1)
            val index = ((body / divisor) % count + count) % count
            (val vertices, val normals, val modelMeshes = meshes) =
                submodels.getOrNull(index) ?: continue

            for ([skinReference, triangles] in modelMeshes) {
                val texture =
                    (family?.getOrNull(skinReference) ?: skinReference).coerceIn(
                        0,
                        textures.lastIndex.coerceAtLeast(0),
                    )
                val textureData = mdl.textures.getOrNull(texture)
                val width = textureData?.width?.coerceAtLeast(1)?.toFloat() ?: 1f
                val height = textureData?.height?.coerceAtLeast(1)?.toFloat() ?: 1f

                val flags = textureData?.flags ?: 0
                val chrome = (flags and 0x02) != 0
                val flat = (flags and 1) != 0

                for (triangle in triangles) {
                    for ([vertex, normalIndex, s, t] in triangle) {
                        val [position, bone] = vertices.getOrNull(vertex) ?: continue

                        val normal = normals.getOrNull(normalIndex)
                        perTexture
                            .getOrPut(texture) { ArrayList() }
                            .add(
                                TemplateVertex(
                                    point = position,
                                    bone =
                                        bone.coerceIn(
                                            0,
                                            mdl.bones.size.coerceAtLeast(1) - 1,
                                        ),
                                    normal = normal?.position?.cpy() ?: Vector3(0f, 0f, 1f),
                                    normalBone =
                                        (normal?.bone ?: bone).coerceIn(
                                            0,
                                            mdl.bones.size.coerceAtLeast(1) - 1,
                                        ),
                                    u = s / width,
                                    v = t / height,
                                    scaleU = 32f / width,
                                    scaleV = 32f / height,
                                    chrome = chrome,
                                    flat = flat,
                                ),
                            )
                    }
                }
            }
        }

        if (perTexture.isEmpty()) return null

        val template = ArrayList<TemplateVertex>()
        val batches = ArrayList<Batch>()

        for (additivePass in listOf(false, true)) {
            for ([texture, list] in perTexture) {
                if (list.isEmpty()) continue

                val additive = ((mdl.textures.getOrNull(texture)?.flags ?: 0) and 0x20) != 0
                if (additive != additivePass) continue

                batches.add(Batch(texture, template.size, list.size, additive))
                template.addAll(list)
            }
        }

        val vertices = FloatArray(template.size * 8)
        for ([index, vertex] in template.withIndex()) {
            val at = index * 8
            vertices[at] = vertex.point.x
            vertices[at + 1] = vertex.point.y
            vertices[at + 2] = vertex.point.z
            vertices[at + 3] = vertex.u
            vertices[at + 4] = vertex.v
            vertices[at + 5] = 1f
            vertices[at + 6] = 1f
            vertices[at + 7] = 1f
        }

        val indices = IntArray(template.size) { it }

        return ModelMesh(template, batches, vertices, indices)
    }
}

internal class ModelMesh(
    val template: List<TemplateVertex>,
    val batches: List<Batch>,
    val vertices: FloatArray,
    val indices: IntArray,
)

internal data class TemplateVertex(
    val point: Vector3,
    val bone: Int,
    val normal: Vector3,
    val normalBone: Int,
    val u: Float,
    val v: Float,
    val scaleU: Float,
    val scaleV: Float,
    val chrome: Boolean,
    val flat: Boolean,
)

internal data class Batch(
    val texture: Int,
    val first: Int,
    val count: Int,
    val additive: Boolean,
)
