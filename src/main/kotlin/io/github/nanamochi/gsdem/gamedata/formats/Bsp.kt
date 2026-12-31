package io.github.nanamochi.gsdem.gamedata.formats

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.AssetException
import io.github.nanamochi.gsdem.dem.binary.BinaryReader
import io.github.nanamochi.gsdem.gamedata.GameContent
import kotlin.math.ceil
import kotlin.math.floor

private const val BSP_VERSION = 30
private const val BSP_LUMPS = 15
private const val HEADER_SIZE = 4 + BSP_LUMPS * 8
private const val PLANE_SIZE = 20
private const val VERTEX_SIZE = 12
private const val TEXINFO_SIZE = 40
private const val FACE_SIZE = 20
private const val EDGE_SIZE = 4
private const val SURFACE_EDGE_SIZE = 4
private const val MODEL_SIZE = 64
private const val NODE_SIZE = 24
private const val LEAF_SIZE = 28
private const val MAX_RECORDS = 16 * 1024 * 1024
private const val MAX_TEXTURES = 16 * 1024
private const val MAX_ENTITY_BYTES = 16 * 1024 * 1024
private const val LUXEL = 16
private const val MAX_LUXELS = 64

/** Parsed BSP30 map data. */
class Bsp(bytes: ByteArray) {
    val entities: List<Entity>
    val planes: List<Plane>
    val textures: List<Texture>
    val vertices: List<Vector3>
    val textureInfo: List<TexInfo>
    val faces: List<Face>
    val lighting: ByteArray
    val edges: List<Edge>
    val surfaceEdges: List<Int>
    val models: List<Model>
    val nodes: List<Node>
    val leafContents: List<Int>

    init {
        if (bytes.size < HEADER_SIZE) throw AssetException("invalid BSP30: header is truncated")

        val header = BinaryReader(bytes)
        val version = header.readInt()
        if (version != BSP_VERSION)
            throw AssetException("invalid BSP30: version is $version, expected $BSP_VERSION")

        val lumps =
            Array(BSP_LUMPS) { index ->
                val offset = header.readInt()
                val length = header.readInt()
                val end = offset.toLong() + length.toLong()
                if (offset < 0 || length < 0 || end > bytes.size) {
                    throw AssetException(
                        "invalid BSP30: ${BspLump.entries[index].label} lump $offset..$end is outside the file",
                    )
                }
                LumpRange(offset, length)
            }
        val lightingRange = lumps[BspLump.Lighting.index]

        entities = bytes.readEntities(lumps[BspLump.Entities.index])
        planes =
            bytes.readRecords(lumps[BspLump.Planes.index], PLANE_SIZE, "planes") { reader ->
                val normal = Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())
                val distance = reader.readFloat()
                Plane(normal, distance, reader.readInt())
            }
        textures = bytes.readTextures(lumps[BspLump.Textures.index])
        vertices =
            bytes.readRecords(lumps[BspLump.Vertices.index], VERTEX_SIZE, "vertices") { reader ->
                Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())
            }
        textureInfo =
            bytes.readRecords(
                lumps[BspLump.TextureInfo.index],
                TEXINFO_SIZE,
                "texinfo",
            ) { reader ->
                val sAxis = Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())
                val sShift = reader.readFloat()
                val tAxis = Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())
                val tShift = reader.readFloat()
                TexInfo(sAxis, sShift, tAxis, tShift, reader.readInt(), reader.readInt())
            }
        faces =
            bytes.readRecords(lumps[BspLump.Faces.index], FACE_SIZE, "faces") { reader ->
                Face(
                    plane = reader.readUShort(),
                    planeSide = reader.readUShort(),
                    firstEdge = reader.readInt(),
                    edgeCount = reader.readUShort(),
                    textureInfo = reader.readUShort(),
                    styles = reader.readBytes(4),
                    lightmapOffset = reader.readInt(),
                )
            }
        lighting = bytes.copyOfRange(lightingRange.offset, lightingRange.end)
        edges =
            bytes.readRecords(lumps[BspLump.Edges.index], EDGE_SIZE, "edges") { reader ->
                Edge(reader.readUShort(), reader.readUShort())
            }
        surfaceEdges =
            bytes.readRecords(
                lumps[BspLump.SurfaceEdges.index],
                SURFACE_EDGE_SIZE,
                "surfedges",
            ) { reader ->
                reader.readInt()
            }
        models =
            bytes.readRecords(lumps[BspLump.Models.index], MODEL_SIZE, "models") { reader ->
                val minimum = Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())
                val maximum = Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())
                val origin = Vector3(reader.readFloat(), reader.readFloat(), reader.readFloat())
                val headNodes = IntArray(4) { reader.readInt() }
                Model(
                    minimum = minimum,
                    maximum = maximum,
                    origin = origin,
                    headNodes = headNodes,
                    visibilityLeaves = reader.readInt(),
                    firstFace = reader.readInt(),
                    faceCount = reader.readInt(),
                )
            }
        nodes =
            bytes.readRecords(lumps[BspLump.Nodes.index], NODE_SIZE, "nodes") { reader ->
                val plane = reader.readInt()
                val children =
                    listOf(
                        reader.readUShort().toShort().toInt(),
                        reader.readUShort().toShort().toInt(),
                    )
                reader.readBytes(12)
                Node(
                    plane = plane,
                    children = children,
                    firstFace = reader.readUShort(),
                    faceCount = reader.readUShort(),
                )
            }
        leafContents =
            bytes.readRecords(lumps[BspLump.Leaves.index], LEAF_SIZE, "leaves") { reader ->
                val contents = reader.readInt()
                reader.readBytes(LEAF_SIZE - 4)
                contents
            }
    }

    /**
     * Replaces external miptex references with textures from the WADs listed on the worldspawn.
     * External references not found in those WADs become [Texture.Missing].
     */
    fun loadTextures(content: GameContent): List<Texture> {
        if (textures.none { it is Texture.External }) return textures

        val worldspawn = entities.firstOrNull { it.properties["classname"] == "worldspawn" }
        val names =
            worldspawn
                ?.properties
                ?.get("wad")
                ?.split(';')
                ?.map { it.trim().replace('\\', '/').substringAfterLast('/') }
                ?.filter { it.isNotEmpty() }
                ?.distinctBy { it.lowercase() }
                .orEmpty()
        val wads = ArrayList<Wad>(names.size)
        for (name in names) {
            val path = content.find(name) ?: continue
            wads.add(Wad(content.read(path)))
        }

        return textures.map { texture ->
            when (texture) {
                is Texture.External ->
                    wads
                        .firstNotNullOfOrNull { wad ->
                            wad.find(texture.name)?.let { entry -> wad.mipTexture(entry) }
                        }
                        ?.let { Texture.Embedded(it) } ?: Texture.Missing
                else -> texture
            }
        }
    }

    /** Loads one [Lightmap] per face, or null for faces without a lightmap. */
    fun loadLightmaps(): List<Lightmap?> = faces.map { face ->
        val [sAxis, sShift, tAxis, tShift, textureIndex, flags] =
            textureInfo.getOrNull(face.textureInfo) ?: return@map null
        val name = textures.getOrNull(textureIndex)?.name?.lowercase().orEmpty()
        val turbulent = name.startsWith("!") || (flags and 1) != 0
        if (name.startsWith("sky") || turbulent || face.lightmapOffset < 0) return@map null

        val points = facePoints(face) ?: return@map null

        var loS = Float.POSITIVE_INFINITY
        var hiS = Float.NEGATIVE_INFINITY
        var loT = Float.POSITIVE_INFINITY
        var hiT = Float.NEGATIVE_INFINITY

        for (point in points) {
            val s = point.dot(sAxis) + sShift
            val t = point.dot(tAxis) + tShift
            if (s < loS) loS = s
            if (s > hiS) hiS = s
            if (t < loT) loT = t
            if (t > hiT) hiT = t
        }

        val minS = floor(loS / LUXEL).toInt()
        val minT = floor(loT / LUXEL).toInt()
        val width = ceil(hiS / LUXEL).toInt() - minS + 1
        val height = ceil(hiT / LUXEL).toInt() - minT + 1
        if (width !in 1..MAX_LUXELS || height !in 1..MAX_LUXELS) return@map null

        val styles = face.styles.takeWhile { (it.toInt() and 0xFF) != 255 }
        if (styles.isEmpty()) return@map null

        val bytes = width.toLong() * height.toLong() * 3L * styles.size.toLong()
        val end = face.lightmapOffset.toLong() + bytes
        if (end > lighting.size.toLong()) return@map null

        Lightmap(
            minS = minS,
            minT = minT,
            width = width,
            height = height,
            styles = styles.toByteArray(),
            data = lighting.copyOfRange(face.lightmapOffset, end.toInt()),
        )
    }

    /** An entity from the BSP entity lump. */
    data class Entity(val properties: Map<String, String>)

    /** A BSP plane. */
    data class Plane(val normal: Vector3, val distance: Float, val type: Int)

    /** A map texture that is embedded in the BSP, references an external name, or is missing. */
    sealed interface Texture {
        val name: String
        val width: Int
        val height: Int

        data class Embedded(val texture: MipTexture) : Texture {
            override val name: String
                get() = texture.name

            override val width: Int
                get() = texture.width

            override val height: Int
                get() = texture.height
        }

        data class External(
            override val name: String,
            override val width: Int,
            override val height: Int,
        ) : Texture

        data object Missing : Texture {
            override val name: String
                get() = "ERROR404"

            override val width: Int
                get() = 1

            override val height: Int
                get() = 1
        }
    }

    /** Texture projection for a BSP face. */
    data class TexInfo(
        val sAxis: Vector3,
        val sShift: Float,
        val tAxis: Vector3,
        val tShift: Float,
        val textureIndex: Int,
        val flags: Int,
    )

    /** A BSP tree node. */
    data class Node(
        val plane: Int,
        val children: List<Int>,
        val firstFace: Int,
        val faceCount: Int,
    )

    /** A BSP face. */
    data class Face(
        val plane: Int,
        val planeSide: Int,
        val firstEdge: Int,
        val edgeCount: Int,
        val textureInfo: Int,
        val styles: ByteArray,
        val lightmapOffset: Int,
    )

    /**
     * A face's lightmap grid with [width] x [height] luxels. [minS] and [minT] are the first
     * luxel's texture coordinates divided by 16. [data] contains one RGB block of `width * height *
     * 3` bytes per style in [styles].
     */
    data class Lightmap(
        val minS: Int,
        val minT: Int,
        val width: Int,
        val height: Int,
        val styles: ByteArray,
        val data: ByteArray,
    )

    /** A BSP edge between two vertices. */
    data class Edge(val v0: Int, val v1: Int)

    /** A BSP model. Model 0 is the world. */
    data class Model(
        val minimum: Vector3,
        val maximum: Vector3,
        val origin: Vector3,
        val headNodes: IntArray,
        val visibilityLeaves: Int,
        val firstFace: Int,
        val faceCount: Int,
    )

    internal fun facePoints(face: Face): List<Vector3>? {
        if (face.edgeCount < 3) return null

        val points = ArrayList<Vector3>(face.edgeCount)
        for (index in 0 until face.edgeCount) {
            val surfaceEdge = surfaceEdges.getOrNull(face.firstEdge + index) ?: return null
            val forward = surfaceEdge >= 0
            val [v0, v1] =
                edges.getOrNull(if (forward) surfaceEdge else -surfaceEdge) ?: return null
            val vertex = vertices.getOrNull(if (forward) v0 else v1) ?: return null
            points.add(vertex)
        }

        return points
    }
}

private fun ByteArray.readEntities(range: LumpRange): List<Bsp.Entity> {
    if (range.length == 0) return emptyList()
    if (range.length > MAX_ENTITY_BYTES)
        throw AssetException("invalid BSP30: entity lump has ${range.length} bytes")
    val raw = copyOfRange(range.offset, range.end)
    val terminator = raw.indexOf(0.toByte())
    if (terminator == -1) throw AssetException("invalid BSP30: entity lump is not NUL terminated")
    val text = String(raw, 0, terminator, Charsets.ISO_8859_1)
    return EntityText(text).parse()
}

private fun <T> ByteArray.readRecords(
    range: LumpRange,
    stride: Int,
    label: String,
    read: (BinaryReader) -> T,
): List<T> {
    if (range.length % stride != 0) {
        throw AssetException(
            "invalid BSP30: $label lump length ${range.length} is not a multiple of $stride",
        )
    }
    val count = range.length / stride
    if (count > MAX_RECORDS) throw AssetException("invalid BSP30: $label lump has $count records")
    val reader = BinaryReader(this, start = range.offset, limit = range.end)
    return List(count) { read(reader) }
}

private fun ByteArray.readTextures(range: LumpRange): List<Bsp.Texture> {
    if (range.length == 0) return emptyList()
    if (range.length < 4) throw AssetException("invalid BSP30: texture lump is truncated")
    val start = range.offset
    val end = range.end
    val reader = BinaryReader(this, start = start, limit = end)
    val count = reader.readInt()
    if (count !in 0..MAX_TEXTURES) throw AssetException("invalid BSP30: texture count $count")
    val directoryEnd = start.toLong() + 4L + count.toLong() * 4L
    if (directoryEnd > end)
        throw AssetException("invalid BSP30: texture directory runs past the lump")
    val offsets = IntArray(count) { reader.readInt() }
    val textures = ArrayList<Bsp.Texture>(count)
    for (index in offsets.indices) {
        val offset = offsets[index]
        if (offset == -1) {
            textures.add(Bsp.Texture.Missing)
            continue
        }
        if (offset < 0) throw AssetException("invalid BSP30: texture $index has offset $offset")
        val textureStart = start.toLong() + offset.toLong()
        if (textureStart !in directoryEnd..<end) {
            throw AssetException("invalid BSP30: texture $index offset $offset is outside the lump")
        }
        val textureEnd =
            offsets
                .asSequence()
                .filter { it >= 0 }
                .map { start.toLong() + it.toLong() }
                .filter { it > textureStart }
                .minOrNull()
                ?.coerceAtMost(end.toLong()) ?: end.toLong()
        val [name, width, height, offsets] =
            readMipTextureHeader(textureStart.toInt(), textureEnd.toInt())
        if (offsets.all { it == 0 }) {
            textures.add(Bsp.Texture.External(name, width, height))
        } else {
            textures.add(
                Bsp.Texture.Embedded(readMipTexture(textureStart.toInt(), textureEnd.toInt())),
            )
        }
    }
    return textures
}

private enum class BspLump(val index: Int, val label: String) {
    Entities(0, "entities"),
    Planes(1, "planes"),
    Textures(2, "textures"),
    Vertices(3, "vertices"),
    Visibility(4, "visibility"),
    Nodes(5, "nodes"),
    TextureInfo(6, "texinfo"),
    Faces(7, "faces"),
    Lighting(8, "lighting"),
    ClipNodes(9, "clipnodes"),
    Leaves(10, "leaves"),
    MarkSurfaces(11, "marksurfaces"),
    Edges(12, "edges"),
    SurfaceEdges(13, "surfedges"),
    Models(14, "models"),
}

private data class LumpRange(val offset: Int, val length: Int) {
    val end: Int
        get() = offset + length
}

private class EntityText(private val text: String) {
    private var at = 0

    fun parse(): List<Bsp.Entity> {
        val entities = ArrayList<Bsp.Entity>()
        while (true) {
            skipWhitespace()
            if (at >= text.length) break
            expectOpenBrace()
            val properties = LinkedHashMap<String, String>()
            while (true) {
                skipWhitespace()
                if (at >= text.length)
                    throw AssetException("invalid BSP30: entity block is not closed")
                if (text[at] == '}') {
                    at++
                    break
                }
                val key = quoted()
                skipWhitespace()
                val value = quoted()
                properties[key] = value
            }
            entities.add(Bsp.Entity(properties))
        }
        return entities
    }

    private fun skipWhitespace() {
        while (at < text.length) {
            val char = text[at]
            if (char.isWhitespace()) {
                at++
                continue
            }
            if (char == '/' && at + 1 < text.length && text[at + 1] == '/') {
                at += 2
                while (at < text.length && text[at] != '\n') at++
                continue
            }
            break
        }
    }

    private fun expectOpenBrace() {
        if (at >= text.length || text[at] != '{') {
            throw AssetException("invalid BSP30: entity text expects '{' at offset $at")
        }
        at++
    }

    private fun quoted(): String {
        if (at >= text.length || text[at] != '"') {
            throw AssetException("invalid BSP30: entity text expects a quoted string at offset $at")
        }
        at++
        val start = at
        while (at < text.length && text[at] != '"') at++
        if (at >= text.length)
            throw AssetException("invalid BSP30: entity text has an unterminated string")
        val value = text.substring(start, at)
        at++
        return value
    }
}
