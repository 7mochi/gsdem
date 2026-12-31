package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.gamedata.formats.Bsp
import kotlin.math.ceil
import kotlin.math.floor

const val SOLID: Int = -2
private const val DIST_EPSILON = 0.03125f
private const val MATERIAL_NAME = 12

/** Map point hull and brush models. */
class Hull(
    val planes: List<Bsp.Plane>,
    val nodes: List<HullNode>,
    val models: List<Child>,
    val nodeFaces: List<IntRange>,
    val faces: List<HullFace>,
) {
    private val world: Child = models.firstOrNull() ?: Child.Contents(SOLID)

    fun trace(
        start: Vector3,
        end: Vector3,
        model: Int = 0,
    ): TraceResult {
        val root =
            models.getOrNull(model)
                ?: return TraceResult(
                    1f,
                    end.cpy(),
                    Vector3.Zero,
                    startSolid = false,
                    allSolid = false,
                )

        val trace =
            MutableTrace(
                1f,
                end.cpy(),
                Vector3.Zero,
                startSolid = false,
                allSolid = true,
            )
        traceNode(root, 0f, 1f, start, end, trace, 0)
        if (trace.allSolid) {
            trace.startSolid = true
            trace.end = start.cpy()
        }
        if (trace.startSolid) trace.fraction = 0f

        return TraceResult(
            trace.fraction,
            trace.end,
            trace.normal,
            trace.startSolid,
            trace.allSolid,
        )
    }

    /** Contents at [point] in the world model. */
    fun contents(point: Vector3): Int = contentsFrom(world, point)

    fun material(
        model: Int,
        start: Vector3,
        end: Vector3,
    ): Int? {
        val root = models.getOrNull(model) ?: return null
        val face = faceAlong(root, start, end, 0) ?: return null

        return faces.getOrNull(face)?.material
    }

    /** Result of a trace. */
    data class TraceResult(
        val fraction: Float,
        val end: Vector3,
        val normal: Vector3,
        val startSolid: Boolean,
        val allSolid: Boolean,
    )

    /** BSP node child: another node or leaf contents. */
    sealed interface Child {
        data class Node(val index: Int) : Child

        data class Contents(val contents: Int) : Child
    }

    /** Face texture axes, extents and material. */
    data class HullFace(
        val axes: Array<FloatArray>,
        val mins: FloatArray,
        val extents: FloatArray,
        val material: Int,
    )

    /** BSP node plane and children. */
    data class HullNode(
        val plane: Int,
        val children: List<Child>,
    )

    private fun contentsFrom(
        start: Child,
        point: Vector3,
    ): Int {
        var at = start
        var steps = 0
        while (at is Child.Node) {
            val [planeIndex, children] = nodes.getOrNull(at.index) ?: return SOLID

            (val normal, val distance) =
                planes.getOrNull(planeIndex) ?: Bsp.Plane(Vector3.Zero, 0f, 0)
            val side = if (normal.dot(point) - distance < 0f) 1 else 0
            at = children[side]
            steps++
            if (steps > nodes.size) return SOLID
        }

        return (at as? Child.Contents)?.contents ?: SOLID
    }

    private fun faceAlong(
        at: Child,
        start: Vector3,
        end: Vector3,
        depth: Int,
    ): Int? {
        val nodeIndex = (at as? Child.Node)?.index ?: return null
        if (depth > nodes.size) return null
        val [planeIndex, children] = nodes.getOrNull(nodeIndex) ?: return null
        (val normal, val distance) = planes.getOrNull(planeIndex) ?: return null

        val front = normal.dot(start) - distance
        val back = normal.dot(end) - distance
        val side = if (front < 0f) 1 else 0
        if ((back < 0f) == (front < 0f)) {
            return faceAlong(children.getOrNull(side) ?: return null, start, end, depth + 1)
        }

        val mid = Vector3(start).lerp(end, front / (front - back))
        faceAlong(children.getOrNull(side) ?: return null, start, mid, depth + 1)?.let {
            return it
        }

        for (faceIndex in nodeFaces.getOrNull(nodeIndex) ?: IntRange.EMPTY) {
            (val axes, val mins, val extents) = faces.getOrNull(faceIndex) ?: continue

            val inside =
                (0..1).all { k ->
                    val axis = axes[k]
                    val st = axis[0] * mid.x + axis[1] * mid.y + axis[2] * mid.z + axis[3]
                    val d = st - mins[k]
                    d >= 0f && d <= extents[k]
                }
            if (inside) return faceIndex
        }

        return faceAlong(children.getOrNull(side xor 1) ?: return null, mid, end, depth + 1)
    }

    private fun traceNode(
        at: Child,
        f1: Float,
        f2: Float,
        p1: Vector3,
        p2: Vector3,
        trace: MutableTrace,
        depth: Int,
    ): Boolean {
        val nodeIndex =
            when (at) {
                is Child.Contents -> {
                    if (at.contents == SOLID) {
                        trace.startSolid = true
                    } else {
                        trace.allSolid = false
                    }
                    return true
                }
                is Child.Node -> at.index
            }
        val [planeIndex, children] = nodes.getOrNull(nodeIndex) ?: return true
        if (depth > nodes.size) return true

        (val normal, val distance) = planes.getOrNull(planeIndex) ?: Bsp.Plane(Vector3.Zero, 0f, 0)
        val t1 = normal.dot(p1) - distance
        val t2 = normal.dot(p2) - distance
        if (t1 >= 0f && t2 >= 0f) {
            return traceNode(children[0], f1, f2, p1, p2, trace, depth + 1)
        }

        if (t1 < 0f && t2 < 0f) {
            return traceNode(children[1], f1, f2, p1, p2, trace, depth + 1)
        }

        var frac =
            if (t1 < 0f) {
                (t1 + DIST_EPSILON) / (t1 - t2)
            } else {
                (t1 - DIST_EPSILON) / (t1 - t2)
            }
        frac = frac.coerceIn(0f, 1f)
        var midF = f1 + (f2 - f1) * frac
        var mid = Vector3(p1).lerp(p2, frac)
        val side = if (t1 < 0f) 1 else 0

        if (!traceNode(children[side], f1, midF, p1, mid, trace, depth + 1)) {
            return false
        }

        if (contentsFrom(children[side xor 1], mid) != SOLID) {
            return traceNode(
                children[side xor 1],
                midF,
                f2,
                mid,
                p2,
                trace,
                depth + 1,
            )
        }

        if (trace.allSolid) return false

        trace.normal =
            if (side == 0) {
                normal.cpy()
            } else {
                normal.cpy().scl(-1f)
            }
        while (contents(mid) == SOLID) {
            frac -= 0.1f
            if (frac < 0f) {
                trace.fraction = midF
                trace.end = mid
                return false
            }
            midF = f1 + (f2 - f1) * frac
            mid = Vector3(p1).lerp(p2, frac)
        }
        trace.fraction = midF
        trace.end = mid

        return false
    }
}

/** Material letters by texture name from `sound/materials.txt`. */
internal class Materials(text: String) {
    private val map = HashMap<String, Int>()

    init {
        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("//")) continue

            val parts = trimmed.split(Regex("\\s+"))
            val kind = parts.getOrNull(0)?.takeIf { it.length == 1 } ?: continue
            val name = parts.getOrNull(1) ?: continue

            map[materialKey(name)] = kind[0].uppercaseChar().code
        }
    }

    fun material(name: String): Int {
        var bare = name
        if (bare.startsWith('-') || bare.startsWith('+')) {
            bare = if (bare.length >= 2) bare.substring(2) else ""
        }
        if (
            bare.startsWith('{') ||
                bare.startsWith('!') ||
                bare.startsWith('~') ||
                bare.startsWith(' ')
        ) {
            bare = bare.substring(1)
        }

        return map[materialKey(bare)] ?: 'C'.code
    }
}

/** Builds the point hull from BSP30 data. */
internal fun buildHull(bsp: Bsp, materials: Materials): Hull {
    val leaves = bsp.leafContents
    val nodes =
        bsp.nodes.map { (val plane, val children) ->
            Hull.HullNode(
                plane = plane,
                children = children.map { hullChild(leaves, it) },
            )
        }
    val nodeFaces =
        bsp.nodes.map { (val firstFace, val faceCount) ->
            val first = firstFace.coerceAtLeast(0)
            val end = (first + faceCount.coerceAtLeast(0)).coerceAtMost(bsp.faces.size)
            first until end
        }
    val names =
        bsp.textures.map { texture ->
            if (texture is Bsp.Texture.Missing) "" else texture.name
        }
    val faces =
        bsp.faces.map { face ->
            val info = bsp.textureInfo.getOrNull(face.textureInfo)
            val axes =
                if (info == null) {
                    arrayOf(FloatArray(4), FloatArray(4))
                } else {
                    arrayOf(
                        floatArrayOf(
                            info.sAxis.x,
                            info.sAxis.y,
                            info.sAxis.z,
                            info.sShift,
                        ),
                        floatArrayOf(
                            info.tAxis.x,
                            info.tAxis.y,
                            info.tAxis.z,
                            info.tShift,
                        ),
                    )
                }
            val points = bsp.facePoints(face).orEmpty()
            var loS = Float.MAX_VALUE
            var hiS = Float.MIN_VALUE
            var loT = Float.MAX_VALUE
            var hiT = Float.MIN_VALUE
            for (point in points) {
                val s =
                    point.x * axes[0][0] + point.y * axes[0][1] + point.z * axes[0][2] + axes[0][3]
                val t =
                    point.x * axes[1][0] + point.y * axes[1][1] + point.z * axes[1][2] + axes[1][3]
                if (s < loS) loS = s
                if (s > hiS) hiS = s
                if (t < loT) loT = t
                if (t > hiT) hiT = t
            }
            val minS = floor(loS / 16f) * 16f
            val minT = floor(loT / 16f) * 16f
            val maxS = ceil(hiS / 16f) * 16f
            val maxT = ceil(hiT / 16f) * 16f
            val name = info?.textureIndex?.let { names.getOrNull(it) }.orEmpty()
            Hull.HullFace(
                axes = axes,
                mins = floatArrayOf(minS, minT),
                extents = floatArrayOf(maxS - minS, maxT - minT),
                material = materials.material(name),
            )
        }
    return Hull(
        planes =
            bsp.planes.map { [normal, distance, type] ->
                Bsp.Plane(normal.cpy(), distance, type)
            },
        nodes = nodes,
        models =
            bsp.models.map { (val headNodes) ->
                hullChild(leaves, headNodes[0])
            },
        nodeFaces = nodeFaces,
        faces = faces,
    )
}

private fun hullChild(
    leaves: List<Int>,
    value: Int,
): Hull.Child =
    if (value >= 0) {
        Hull.Child.Node(value)
    } else {
        Hull.Child.Contents(leaves.getOrElse(-1 - value) { SOLID })
    }

private fun materialKey(name: String): String = name.take(MATERIAL_NAME).uppercase()

private class MutableTrace(
    var fraction: Float,
    var end: Vector3,
    var normal: Vector3,
    var startSolid: Boolean,
    var allSolid: Boolean,
)
