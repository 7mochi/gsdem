package io.github.nanamochi.gsdem.graphics.light

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.gamedata.formats.Bsp
import kotlin.math.ceil
import kotlin.math.floor

/** Samples the map's lightmaps through its BSP tree. */
internal class LightTree(bsp: Bsp) {
    private val planes: List<Bsp.Plane> = bsp.planes
    private val nodes: List<Node> =
        bsp.nodes.map { (plane, children, firstFace, faceCount) ->
            Node(
                plane = plane.coerceAtLeast(0),
                children = children,
                firstFace = firstFace,
                faceCount = faceCount,
            )
        }
    private val faces: List<LitFace?>
    private val lighting: ByteArray

    init {
        val names =
            bsp.textures.map {
                when (it) {
                    Bsp.Texture.Missing -> ""
                    else -> it.name.lowercase()
                }
            }
        faces = bsp.faces.map { face -> litFace(face, bsp, names) }
        lighting = bsp.lighting.copyOf()
    }

    /** Lightmap color under [point] for [styles]. */
    fun at(point: Vector3, styles: FloatArray): Vector3? {
        if (nodes.isEmpty()) return null

        return trace(0, point, Vector3(point.x, point.y, point.z - 2048f), styles)
    }

    private fun trace(
        nodeIndex: Int,
        start: Vector3,
        end: Vector3,
        styles: FloatArray,
    ): Vector3? {
        if (nodeIndex < 0) return null
        val [planeIndex, children, firstFace, faceCount] = nodes.getOrNull(nodeIndex) ?: return null
        (val normal, val distance) = planes.getOrNull(planeIndex) ?: return null

        val front = start.x * normal.x + start.y * normal.y + start.z * normal.z - distance
        val back = end.x * normal.x + end.y * normal.y + end.z * normal.z - distance
        val side = if (front < 0f) 1 else 0
        if ((back < 0f) == (front < 0f)) {
            return trace(children.getOrNull(side) ?: return null, start, end, styles)
        }

        val fraction = front / (front - back)
        val mid =
            Vector3(
                start.x + (end.x - start.x) * fraction,
                start.y + (end.y - start.y) * fraction,
                start.z + (end.z - start.z) * fraction,
            )
        trace(children.getOrNull(side) ?: return null, start, mid, styles)?.let {
            return it
        }

        for (offset in 0 until faceCount) {
            val [sAxis, sShift, tAxis, tShift, mins, extents, faceStyles, faceData] =
                faces.getOrNull(firstFace + offset) ?: continue

            val s = mid.x * sAxis.x + mid.y * sAxis.y + mid.z * sAxis.z + sShift
            val t = mid.x * tAxis.x + mid.y * tAxis.y + mid.z * tAxis.z + tShift
            val ds = s.toInt() - mins[0]
            val dt = t.toInt() - mins[1]
            if (ds < 0 || dt < 0 || ds > extents[0] || dt > extents[1]) continue

            val data = faceData ?: return Vector3(0f, 0f, 0f)
            val width = (extents[0] shr 4) + 1
            val height = (extents[1] shr 4) + 1
            var at = data + ((dt shr 4) * width + (ds shr 4)) * 3
            var red = 0f
            var green = 0f
            var blue = 0f

            for (style in faceStyles) {
                if (style == 255) break

                val scale = if (style in styles.indices) styles[style] else 1f
                if (at < 0 || at + 3 > lighting.size) return null

                red += (lighting[at].toInt() and 0xFF) * scale
                green += (lighting[at + 1].toInt() and 0xFF) * scale
                blue += (lighting[at + 2].toInt() and 0xFF) * scale
                at += width * height * 3
            }

            return Vector3(red, green, blue)
        }

        return trace(children.getOrNull(1 - side) ?: return null, mid, end, styles)
    }

    private fun litFace(
        face: Bsp.Face,
        bsp: Bsp,
        names: List<String>,
    ): LitFace? {
        val [sAxis, sShift, tAxis, tShift, textureIndex, flags] =
            bsp.textureInfo.getOrNull(face.textureInfo) ?: return null

        val name = names.getOrNull(textureIndex).orEmpty()
        if (name.startsWith("sky") || name.startsWith("!") || (flags and 1) != 0) return null

        val points = bsp.facePoints(face) ?: return null

        var loS = Float.POSITIVE_INFINITY
        var hiS = Float.NEGATIVE_INFINITY
        var loT = Float.POSITIVE_INFINITY
        var hiT = Float.NEGATIVE_INFINITY

        for (point in points) {
            val s = point.x * sAxis.x + point.y * sAxis.y + point.z * sAxis.z + sShift
            val t = point.x * tAxis.x + point.y * tAxis.y + point.z * tAxis.z + tShift
            if (s < loS) loS = s
            if (s > hiS) hiS = s
            if (t < loT) loT = t
            if (t > hiT) hiT = t
        }
        val lowS = floor(loS / 16f).toInt()
        val lowT = floor(loT / 16f).toInt()
        val highS = ceil(hiS / 16f).toInt()
        val highT = ceil(hiT / 16f).toInt()

        return LitFace(
            sAxis = sAxis,
            sShift = sShift,
            tAxis = tAxis,
            tShift = tShift,
            mins = intArrayOf(lowS * 16, lowT * 16),
            extents = intArrayOf((highS - lowS) * 16, (highT - lowT) * 16),
            styles = IntArray(4) { face.styles[it].toInt() and 0xFF },
            data = if (face.lightmapOffset >= 0) face.lightmapOffset else null,
        )
    }
}

private data class Node(
    val plane: Int,
    val children: List<Int>,
    val firstFace: Int,
    val faceCount: Int,
)

private data class LitFace(
    val sAxis: Vector3,
    val sShift: Float,
    val tAxis: Vector3,
    val tShift: Float,
    val mins: IntArray,
    val extents: IntArray,
    val styles: IntArray,
    val data: Int?,
)
