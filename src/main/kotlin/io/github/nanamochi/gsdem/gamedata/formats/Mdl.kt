package io.github.nanamochi.gsdem.gamedata.formats

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.AssetException
import io.github.nanamochi.gsdem.gamedata.GameContent

private const val VERSION = 10
private const val HEADER_SIZE = 244
private const val HEADER_DECLARED_SIZE = 72
private const val BONE_SIZE = 112
private const val BONE_CONTROLLER_SIZE = 24
private const val HITBOX_SIZE = 32
private const val SEQUENCE_GROUP_SIZE = 104
private const val SEQUENCE_SIZE = 176
private const val EVENT_SIZE = 76
private const val ANIMATION_OFFSETS_SIZE = 12
private const val ATTACHMENT_SIZE = 88
private const val TEXTURE_SIZE = 80
private const val BODY_PART_SIZE = 76
private const val SUBMODEL_SIZE = 112
private const val MESH_SIZE = 20
private const val MAX_STUDIO_BONES = 128
private const val MAX_STUDIO_BONE_CONTROLLERS = 8
private const val MAX_STUDIO_HITBOXES = 512
private const val MAX_STUDIO_SEQUENCES = 2048
private const val MAX_STUDIO_SEQUENCE_GROUPS = 16
private const val MAX_STUDIO_EVENTS = 1024
private const val MAX_STUDIO_FRAMES = 8192
private const val MAX_STUDIO_ATTACHMENTS = 512
private const val MAX_STUDIO_MODEL_BYTES = 32 * 1024 * 1024
private const val MAX_STUDIO_ANIMATION_BYTES = 32 * 1024 * 1024
private const val MAX_STUDIO_BODY_PARTS = 32
private const val MAX_STUDIO_MODELS = 32
private const val MAX_STUDIO_MESHES = 256
private const val MAX_STUDIO_VERTICES = 2048
private const val MAX_STUDIO_TRIANGLES = 20_000
private const val MAX_STUDIO_TEXTURES = 100
private const val MAX_STUDIO_SKIN_FAMILIES = 100
private const val MAX_STUDIO_TEXTURE_DIMENSION = 1024
private const val MAX_STUDIO_ASSET_TRIANGLES = 32_768
private const val MAX_STUDIO_ASSET_POINTS = 65_536
private const val MAX_STUDIO_ASSET_TEXTURE_PIXELS = 4 * 1024 * 1024
private const val MAX_PALETTE_COLOURS = 256
private const val PALETTE_SIZE = MAX_PALETTE_COLOURS * 3
private const val MAX_CONTROLLER_INDEX = 4
private const val STUDIO_RLOOP = 0x8000
private const val MOTION_BONE_FLAGS = 0x01 or 0x02 or 0x04 or 0x40 or 0x80 or 0x100
private val STUDIO_AXES = setOf(0x01, 0x02, 0x04, 0x08, 0x10, 0x20)
private const val STUDIO_HEADER_ID = "IDST"
private const val SEQUENCE_GROUP_HEADER_ID = "IDSQ"

/** Parsed GoldSrc studio model data. */
class Mdl(
    mainBytes: ByteArray,
    companionBytes: ByteArray? = null,
    sequenceGroupBytes: Map<Int, ByteArray> = emptyMap(),
) {
    val name: String
    val eyePosition: Vector3
    val hullMin: Vector3
    val hullMax: Vector3
    val boundsMin: Vector3
    val boundsMax: Vector3
    val flags: Int
    val bones: List<Bone>
    val boneControllers: List<BoneController>
    val hitboxes: List<Hitbox>
    val sequenceGroups: List<SequenceGroup>
    val sequences: List<Sequence>
    val attachments: List<Attachment>
    val textureCompanion: Boolean
    val textures: List<Texture>
    val skinFamilies: List<List<Int>>
    val bodyParts: List<BodyPart>

    init {
        checkFile(mainBytes, "header", STUDIO_HEADER_ID)

        name = mainBytes.headerName()
        eyePosition = mainBytes.finiteVec3(76, "header", 0)
        hullMin = mainBytes.finiteVec3(88, "header", 0)
        hullMax = mainBytes.finiteVec3(100, "header", 0)
        boundsMin = mainBytes.finiteVec3(112, "header", 0)
        boundsMax = mainBytes.finiteVec3(124, "header", 0)
        flags = mainBytes.intAt(136)

        bones = parseBones(mainBytes, mainBytes.headerField(0), mainBytes.headerField(1))
        boneControllers =
            parseBoneControllers(
                mainBytes,
                mainBytes.headerField(2),
                mainBytes.headerField(3),
                bones.size,
            )
        for ([boneIndex, bone] in bones.withIndex()) {
            for ([channel, controller] in bone.controllers.withIndex()) {
                if (controller != null && controller >= boneControllers.size) {
                    throw AssetException(
                        "invalid MDL: bone $boneIndex channel $channel names invalid controller $controller",
                    )
                }
            }
        }
        hitboxes =
            parseHitboxes(mainBytes, mainBytes.headerField(4), mainBytes.headerField(5), bones.size)
        val [sequenceCount, sequenceStart] =
            table(
                mainBytes,
                "sequence",
                mainBytes.headerField(6),
                mainBytes.headerField(7),
                SEQUENCE_SIZE,
                MAX_STUDIO_SEQUENCES,
            )
        sequenceGroups =
            parseSequenceGroups(
                mainBytes,
                mainBytes.headerField(8),
                mainBytes.headerField(9),
            )

        if (sequenceCount > 0 && sequenceGroups.isEmpty()) {
            throw AssetException("invalid MDL: sequence group 0 is invalid")
        }

        textureCompanion = mainBytes.headerField(10) == 0
        attachments =
            parseAttachments(
                mainBytes,
                mainBytes.headerField(18),
                mainBytes.headerField(19),
                bones.size,
            )

        val budget = AnimationBudget(MAX_STUDIO_ANIMATION_BYTES)
        val parsedSequences = ArrayList<ParsedSequence>(sequenceCount)
        val pending = ArrayList<Int>()
        for (index in 0 until sequenceCount) {
            val at = sequenceStart + index * SEQUENCE_SIZE
            val parsed =
                parseSequence(
                    mainBytes,
                    at,
                    index,
                    bones.size,
                    sequenceCount,
                    sequenceGroups.size,
                )
            if (parsed.sequence.group == 0) {
                val animation =
                    decodeAnimation(
                        mainBytes,
                        parsed.animationOffset,
                        parsed.blends,
                        bones.size,
                        parsed.sequence.frames,
                        index,
                        budget,
                    )
                parsedSequences.add(
                    parsed.copy(sequence = parsed.sequence.copy(animation = animation)),
                )
            } else {
                pending.add(index)
                parsedSequences.add(parsed)
            }
        }

        val dependencyIndexes = pending.mapTo(HashSet()) { parsedSequences[it].sequence.group }
        for (index in sequenceGroupBytes.keys) {
            if (index !in dependencyIndexes) {
                throw AssetException(
                    "invalid MDL: studio sequence group $index is not a dependency",
                )
            }
        }

        for (index in dependencyIndexes) {
            val bytes =
                sequenceGroupBytes[index]
                    ?: throw AssetException("invalid MDL: studio sequence group $index is missing")
            checkFile(bytes, "sequence group", SEQUENCE_GROUP_HEADER_ID)
        }

        for (sequenceIndex in pending) {
            val parsed = parsedSequences[sequenceIndex]
            val bytes = sequenceGroupBytes.getValue(parsed.sequence.group)
            val decoded =
                decodeAnimation(
                    bytes,
                    parsed.animationOffset,
                    parsed.blends,
                    bones.size,
                    parsed.sequence.frames,
                    sequenceIndex,
                    budget,
                )
            parsedSequences[sequenceIndex] =
                parsed.copy(sequence = parsed.sequence.copy(animation = decoded))
        }
        sequences = parsedSequences.map { it.sequence }

        val textureBytes: ByteArray
        if (mainBytes.headerField(10) != 0) {
            if (companionBytes != null) {
                throw AssetException(
                    "invalid MDL: model with textures has an unexpected texture companion",
                )
            }

            textureBytes = mainBytes
        } else {
            val companion =
                companionBytes
                    ?: throw AssetException(
                        "invalid MDL: model has no textures and no texture companion",
                    )

            checkFile(companion, "texture companion", STUDIO_HEADER_ID)

            if (companion.headerField(10) == 0) {
                throw AssetException("invalid MDL: the texture companion has no textures")
            }

            textureBytes = companion
        }

        textures =
            parseTextures(
                textureBytes,
                textureBytes.headerField(10),
                textureBytes.headerField(11),
            )
        skinFamilies =
            parseSkinFamilies(
                textureBytes,
                textureBytes.headerField(13),
                textureBytes.headerField(14),
                textureBytes.headerField(15),
                textures.size,
            )
        val renderBudget = RenderBudget(MAX_STUDIO_ASSET_TRIANGLES, MAX_STUDIO_ASSET_POINTS)
        bodyParts =
            parseBodyParts(
                mainBytes,
                mainBytes.headerField(16),
                mainBytes.headerField(17),
                bones.size,
                skinFamilies.firstOrNull()?.size ?: 0,
                renderBudget,
            )
    }

    /** Studio skeleton bone. */
    data class Bone(
        val name: String,
        val parent: Int?,
        val flags: Int,
        val controllers: List<Int?>,
        val value: List<Float>,
        val scale: List<Float>,
    )

    /** Bone controller for one axis or axis pair. */
    data class BoneController(
        val bone: Int,
        val axis: Int,
        val wraps: Boolean,
        val start: Float,
        val end: Float,
        val rest: Int,
        val index: Int,
    )

    /** Bounding box attached to a bone. */
    data class Hitbox(val bone: Int, val group: Int, val min: Vector3, val max: Vector3)

    /** Sequence group label and file name. */
    data class SequenceGroup(val label: String, val name: String)

    /** Sequence event at one frame. */
    data class Event(val frame: Int, val event: Int, val kind: Int, val options: String)

    /** Sequence descriptor, events and decoded animation tracks. */
    data class Sequence(
        val label: String,
        val fps: Float,
        val flags: Int,
        val activity: Int,
        val activityWeight: Int,
        val events: List<Event>,
        val frames: Int,
        val motionType: Int,
        val motionBone: Int,
        val linearMovement: Vector3,
        val min: Vector3,
        val max: Vector3,
        val blendType: List<Int>,
        val blendStart: List<Float>,
        val blendEnd: List<Float>,
        val blendParent: Int,
        val group: Int,
        val entryNode: Int,
        val exitNode: Int,
        val nodeFlags: Int,
        val nextSequence: Int,
        val animation: List<List<List<Track?>>>,
    ) {
        /** Motion bone selected by motion flags, or null. */
        fun activeMotionBone(): Int? =
            if (motionType and MOTION_BONE_FLAGS != 0) motionBone else null
    }

    /** Animation values for a bone channel in a blend. */
    data class Track(val values: List<Int>, val lastExplicit: List<Boolean>) {
        fun frames(): Int = values.size

        fun translation(frame: Int): Pair<Int, Int> {
            val value = values[frame]

            return if (lastExplicit[frame] || frame + 1 == values.size) {
                value to value
            } else {
                value to values[frame + 1]
            }
        }

        fun rotation(frame: Int): Pair<Int, Int> {
            val value = values[frame]

            return value to values.getOrElse(frame + 1) { value }
        }
    }

    /** Named point fixed to a bone. */
    data class Attachment(val name: String, val bone: Int, val origin: Vector3)

    /** Studio model texture with indexed pixels and palette. */
    data class Texture(
        val name: String,
        val flags: Int,
        val width: Int,
        val height: Int,
        val pixels: ByteArray,
        val palette: Palette,
    )

    /** Studio body part with base divisor and submodels. */
    data class BodyPart(val name: String, val base: Int, val models: List<Submodel>)

    /** Body part model choice. */
    data class Submodel(
        val name: String,
        val vertices: List<Point>,
        val normals: List<Point>,
        val meshes: List<Mesh>,
    )

    /** Studio model vertex or normal in bone space. */
    data class Point(val position: Vector3, val bone: Int)

    /** Mesh triangles and skin reference. */
    data class Mesh(val skinReference: Int, val triangles: List<List<Corner>>)

    /** Mesh triangle corner. */
    data class Corner(val vertex: Int, val normal: Int, val s: Int, val t: Int)
}

internal fun loadMdl(content: GameContent, path: String): Mdl {
    val displayPath = path.replace('\\', '/')
    val key = displayPath.lowercase()
    val main = content.read(key)

    checkFile(main, "header", STUDIO_HEADER_ID)

    val groups = LinkedHashMap<Int, ByteArray>()
    val groupCount = main.headerField(8)
    val groupOffset = main.headerField(9)

    for (index in 1 until groupCount) {
        val at = groupOffset + index * SEQUENCE_GROUP_SIZE
        val name = main.nameAt(at + 32, 64, "sequence group", index)
        content.find(name.replace('\\', '/'))?.let(content::read)?.let { groups[index] = it }
    }

    val companion =
        if (main.headerField(10) == 0) {
            content.find(displayPath.dropLast(4) + "T.mdl")?.let(content::read)
        } else {
            null
        }

    return Mdl(main, companion, groups)
}

private fun ByteArray.intAt(at: Int): Int =
    (this[at].toInt() and 0xFF) or
        ((this[at + 1].toInt() and 0xFF) shl 8) or
        ((this[at + 2].toInt() and 0xFF) shl 16) or
        (this[at + 3].toInt() shl 24)

private fun ByteArray.u16At(at: Int): Int =
    (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.i16At(at: Int): Int =
    ((this[at].toInt() and 0xFF) or (this[at + 1].toInt() shl 8)).toShort().toInt()

private fun ByteArray.finiteAt(at: Int, what: String, index: Int): Float {
    val value = Float.fromBits(intAt(at))
    if (!value.isFinite()) throw AssetException("invalid MDL: $what $index has a nonfinite value")
    return value
}

private fun ByteArray.finiteFloats(at: Int, count: Int, what: String, index: Int): List<Float> =
    List(count) { finiteAt(at + it * 4, what, index) }

private fun ByteArray.finiteVec3(at: Int, what: String, index: Int): Vector3 =
    Vector3(finiteAt(at, what, index), finiteAt(at + 4, what, index), finiteAt(at + 8, what, index))

private fun ByteArray.nameAt(at: Int, length: Int, what: String, index: Int): String {
    var end = -1
    for (offset in 0 until length) {
        if (this[at + offset] == 0.toByte()) {
            end = offset
            break
        }
    }
    if (end < 0) throw AssetException("invalid MDL: $what $index has an invalid name")
    for (offset in 0 until end) {
        val value = this[at + offset].toInt() and 0xFF
        if (value !in 0x20..0x7E)
            throw AssetException("invalid MDL: $what $index has an invalid name")
    }
    return decodeToString(at, at + end)
}

private fun ByteArray.headerField(index: Int): Int = intAt(140 + index * 4)

private fun ByteArray.headerName(): String {
    val start = 8
    var end = 72
    for (at in start until 72) {
        if (this[at] == 0.toByte()) {
            end = at
            break
        }
    }

    return decodeToString(start, end)
}

private fun checkFile(bytes: ByteArray, what: String, id: String) {
    if (bytes.size > MAX_STUDIO_MODEL_BYTES) {
        throw AssetException(
            "invalid MDL: $what of ${bytes.size} bytes exceeds $MAX_STUDIO_MODEL_BYTES",
        )
    }

    if (bytes.size < HEADER_SIZE) throw AssetException("invalid MDL: $what is truncated")

    val magic = String(bytes, 0, 4, Charsets.US_ASCII)
    if (magic != id) throw AssetException("invalid MDL: $what has the wrong identifier")

    val version = bytes.intAt(4)
    if (version != VERSION)
        throw AssetException("invalid MDL: $what version $version is not $VERSION")

    val declared = bytes.intAt(HEADER_DECLARED_SIZE)
    if (declared.toLong() != bytes.size.toLong()) {
        throw AssetException("invalid MDL: $what declares $declared bytes but has ${bytes.size}")
    }
}

private fun table(
    bytes: ByteArray,
    what: String,
    count: Int,
    offset: Int,
    size: Int,
    limit: Int,
): TableRange {
    if (count < 0) throw AssetException("invalid MDL: $what count $count is invalid")
    if (count > limit) throw AssetException("invalid MDL: $what count $count exceeds $limit")
    if (count == 0) return TableRange(0, 0)
    if (offset < 0) throw AssetException("invalid MDL: $what table lies outside the file")

    val end = offset.toLong() + count.toLong() * size.toLong()
    if (end > bytes.size.toLong())
        throw AssetException("invalid MDL: $what table lies outside the file")

    return TableRange(count, offset)
}

private fun parseBones(bytes: ByteArray, count: Int, offset: Int): List<Mdl.Bone> {
    val [boneCount, boneStart] = table(bytes, "bone", count, offset, BONE_SIZE, MAX_STUDIO_BONES)
    val bones = ArrayList<Mdl.Bone>(boneCount)
    for (index in 0 until boneCount) {
        val at = boneStart + index * BONE_SIZE
        val name = bytes.nameAt(at, 32, "bone", index)
        val parent =
            when (val parentRaw = bytes.intAt(at + 32)) {
                -1 -> null
                in 0 until index -> parentRaw
                else ->
                    throw AssetException("invalid MDL: bone $index has invalid parent $parentRaw")
            }

        val controllers =
            List(6) { channel ->
                when (val raw = bytes.intAt(at + 40 + channel * 4)) {
                    -1 -> null
                    in 0..Int.MAX_VALUE -> raw
                    else ->
                        throw AssetException(
                            "invalid MDL: bone $index channel $channel names invalid controller $raw",
                        )
                }
            }
        bones.add(
            Mdl.Bone(
                name = name,
                parent = parent,
                flags = bytes.intAt(at + 36),
                controllers = controllers,
                value = bytes.finiteFloats(at + 64, 6, "bone", index),
                scale = bytes.finiteFloats(at + 88, 6, "bone", index),
            ),
        )
    }

    return bones
}

private fun parseBoneControllers(
    bytes: ByteArray,
    count: Int,
    offset: Int,
    bones: Int,
): List<Mdl.BoneController> {
    val [controllerCount, controllerStart] =
        table(
            bytes,
            "bone controller",
            count,
            offset,
            BONE_CONTROLLER_SIZE,
            MAX_STUDIO_BONE_CONTROLLERS,
        )
    return List(controllerCount) { index ->
        val at = controllerStart + index * BONE_CONTROLLER_SIZE
        if (bones == 0) throw AssetException("invalid MDL: bone controller $index is invalid")

        val bone =
            when (val boneRaw = bytes.intAt(at)) {
                -1 -> 0
                in 0 until bones -> boneRaw
                else -> throw AssetException("invalid MDL: bone controller $index is invalid")
            }

        val kind = bytes.intAt(at + 4)
        val axis = kind and STUDIO_RLOOP.inv()
        if (axis !in STUDIO_AXES)
            throw AssetException("invalid MDL: bone controller $index is invalid")

        val controllerIndex = bytes.intAt(at + 20)
        if (controllerIndex !in 0..MAX_CONTROLLER_INDEX)
            throw AssetException("invalid MDL: bone controller $index is invalid")

        Mdl.BoneController(
            bone = bone,
            axis = axis,
            wraps = kind and STUDIO_RLOOP != 0,
            start = bytes.finiteAt(at + 8, "bone controller", index),
            end = bytes.finiteAt(at + 12, "bone controller", index),
            rest = bytes.intAt(at + 16),
            index = controllerIndex,
        )
    }
}

private fun parseHitboxes(bytes: ByteArray, count: Int, offset: Int, bones: Int): List<Mdl.Hitbox> {
    val [hitboxCount, hitboxStart] =
        table(bytes, "hitbox", count, offset, HITBOX_SIZE, MAX_STUDIO_HITBOXES)

    return List(hitboxCount) { index ->
        val at = hitboxStart + index * HITBOX_SIZE
        val bone = bytes.intAt(at)
        if (bone !in 0 until bones) throw AssetException("invalid MDL: hitbox $index is invalid")

        val min = bytes.finiteVec3(at + 8, "hitbox", index)
        val max = bytes.finiteVec3(at + 20, "hitbox", index)
        if (min.x > max.x || min.y > max.y || min.z > max.z)
            throw AssetException("invalid MDL: hitbox $index is invalid")

        Mdl.Hitbox(bone, bytes.intAt(at + 4), min, max)
    }
}

private fun parseSequenceGroups(
    bytes: ByteArray,
    count: Int,
    offset: Int,
): List<Mdl.SequenceGroup> {
    val [groupCount, groupStart] =
        table(
            bytes,
            "sequence group",
            count,
            offset,
            SEQUENCE_GROUP_SIZE,
            MAX_STUDIO_SEQUENCE_GROUPS,
        )

    return List(groupCount) { index ->
        val at = groupStart + index * SEQUENCE_GROUP_SIZE
        Mdl.SequenceGroup(
            label = bytes.nameAt(at, 32, "sequence group", index),
            name = bytes.nameAt(at + 32, 64, "sequence group", index),
        )
    }
}

private fun parseSequence(
    bytes: ByteArray,
    at: Int,
    index: Int,
    bones: Int,
    sequences: Int,
    groups: Int,
): ParsedSequence {
    val label = bytes.nameAt(at, 32, "sequence", index)
    val fps = bytes.finiteAt(at + 32, "sequence", index)
    if (fps < 0f) throw AssetException("invalid MDL: sequence $index has a negative frame rate")

    val framesRaw = bytes.intAt(at + 56)
    if (framesRaw !in 1..MAX_STUDIO_FRAMES)
        throw AssetException("invalid MDL: sequence $index has invalid frame count")

    val blends = bytes.intAt(at + 120)
    if (blends != 1 && blends != 2 && blends != 4) {
        throw AssetException(
            "invalid MDL: sequence $index has $blends blends; only 1, 2 and 4 are supported",
        )
    }

    val group = bytes.intAt(at + 156)
    if (group !in 0 until groups)
        throw AssetException("invalid MDL: sequence $index has invalid sequence group")

    val nextSequence = bytes.intAt(at + 172)
    if (nextSequence !in 0 until sequences)
        throw AssetException("invalid MDL: sequence $index has invalid next sequence")

    val motionType = bytes.intAt(at + 72)
    val motionBone = bytes.intAt(at + 76)
    if (motionType and MOTION_BONE_FLAGS != 0 && motionBone !in 0 until bones) {
        throw AssetException("invalid MDL: sequence $index has invalid motion bone")
    }

    val [eventCount, eventStart] =
        table(
            bytes,
            "event",
            bytes.intAt(at + 48),
            bytes.intAt(at + 52),
            EVENT_SIZE,
            MAX_STUDIO_EVENTS,
        )
    val parsedEvents =
        List(eventCount) { eventIndex ->
            val eventAt = eventStart + eventIndex * EVENT_SIZE
            Mdl.Event(
                frame = bytes.intAt(eventAt),
                event = bytes.intAt(eventAt + 4),
                kind = bytes.intAt(eventAt + 8),
                options = bytes.nameAt(eventAt + 12, 64, "event", eventIndex),
            )
        }
    val sequence =
        Mdl.Sequence(
            label = label,
            fps = fps,
            flags = bytes.intAt(at + 36),
            activity = bytes.intAt(at + 40),
            activityWeight = bytes.intAt(at + 44),
            events = parsedEvents,
            frames = framesRaw,
            motionType = motionType,
            motionBone = motionBone,
            linearMovement = bytes.finiteVec3(at + 80, "sequence", index),
            min = bytes.finiteVec3(at + 100, "sequence", index),
            max = bytes.finiteVec3(at + 112, "sequence", index),
            blendType = listOf(bytes.intAt(at + 128), bytes.intAt(at + 132)),
            blendStart = bytes.finiteFloats(at + 136, 2, "sequence", index),
            blendEnd = bytes.finiteFloats(at + 144, 2, "sequence", index),
            blendParent = bytes.intAt(at + 152),
            group = group,
            entryNode = bytes.intAt(at + 160),
            exitNode = bytes.intAt(at + 164),
            nodeFlags = bytes.intAt(at + 168),
            nextSequence = nextSequence,
            animation = emptyList(),
        )

    return ParsedSequence(sequence, bytes.intAt(at + 124), blends)
}

private fun decodeAnimation(
    bytes: ByteArray,
    offset: Int,
    blends: Int,
    bones: Int,
    frames: Int,
    sequence: Int,
    budget: AnimationBudget,
): List<List<List<Mdl.Track?>>> {
    if (bones == 0) return List(blends) { emptyList() }

    val count = blends * bones
    val animationStart =
        try {
            table(bytes, "animation", count, offset, ANIMATION_OFFSETS_SIZE, MAX_STUDIO_BONES * 4)
                .start
        } catch (_: AssetException) {
            throw AssetException(
                "invalid MDL: sequence $sequence animation offsets lie outside the file",
            )
        }

    return List(blends) { blend ->
        List(bones) { bone ->
            val block = animationStart + (blend * bones + bone) * ANIMATION_OFFSETS_SIZE
            MutableList<Mdl.Track?>(6) { null }
                .also { channels ->
                    for (channel in 0 until 6) {
                        val relative = bytes.u16At(block + channel * 2)
                        if (relative == 0) continue
                        budget.consume(frames)
                        val context = "sequence $sequence blend $blend bone $bone channel $channel"
                        channels[channel] = decodeTrack(bytes, block + relative, frames, context)
                    }
                }
        }
    }
}

private fun decodeTrack(bytes: ByteArray, start: Int, frames: Int, context: String): Mdl.Track {
    val values = ArrayList<Int>(frames)
    val lastExplicit = ArrayList<Boolean>(frames)
    var at = start
    while (values.size < frames) {
        if (at < 0 || at.toLong() + 2 > bytes.size.toLong())
            throw AssetException("invalid MDL: $context: run lies outside the file")

        val valid = bytes[at].toInt() and 0xFF
        val total = bytes[at + 1].toInt() and 0xFF
        if (total == 0) throw AssetException("invalid MDL: $context: run covers no frames")
        if (valid == 0) throw AssetException("invalid MDL: $context: run has no values")

        if (valid > total)
            throw AssetException("invalid MDL: $context: run has more values than frames")

        val explicitEnd = at.toLong() + 2 + valid.toLong() * 2
        if (explicitEnd > bytes.size.toLong())
            throw AssetException("invalid MDL: $context: run lies outside the file")

        val covered = minOf(total, frames - values.size)
        for (frame in 0 until covered) {
            val slot = minOf(frame, valid - 1)
            values.add(bytes.i16At(at + 2 + slot * 2))
            lastExplicit.add(frame == valid - 1)
        }
        at += 2 + valid * 2
    }

    return Mdl.Track(values, lastExplicit)
}

private fun parseAttachments(
    bytes: ByteArray,
    count: Int,
    offset: Int,
    bones: Int,
): List<Mdl.Attachment> {
    val [attachmentCount, attachmentStart] =
        try {
            table(bytes, "attachment", count, offset, ATTACHMENT_SIZE, MAX_STUDIO_ATTACHMENTS)
        } catch (_: AssetException) {
            return emptyList()
        }

    val attachments = ArrayList<Mdl.Attachment>()
    for (index in 0 until attachmentCount) {
        val at = attachmentStart + index * ATTACHMENT_SIZE
        val bone = bytes.intAt(at + 36)
        if (bone !in 0 until bones) continue
        val name =
            try {
                bytes.nameAt(at, 32, "attachment", index)
            } catch (_: AssetException) {
                continue
            }
        val origin =
            try {
                bytes.finiteVec3(at + 40, "attachment", index)
            } catch (_: AssetException) {
                continue
            }
        attachments.add(Mdl.Attachment(name, bone, origin))
    }

    return attachments
}

private fun parseTextures(bytes: ByteArray, count: Int, offset: Int): List<Mdl.Texture> {
    val [textureCount, textureStart] =
        table(bytes, "texture", count, offset, TEXTURE_SIZE, MAX_STUDIO_TEXTURES)
    var pixelsLeft = MAX_STUDIO_ASSET_TEXTURE_PIXELS
    val textures = ArrayList<Mdl.Texture>(textureCount)
    for (index in 0 until textureCount) {
        val at = textureStart + index * TEXTURE_SIZE
        val name = bytes.nameAt(at, 64, "texture", index)
        val width = textureDimension(bytes, at + 68, index, "width")
        val height = textureDimension(bytes, at + 72, index, "height")
        val pixelsCount = width.toLong() * height.toLong()
        if (pixelsCount > pixelsLeft.toLong())
            throw AssetException(
                "invalid MDL: texture pixels exceed $MAX_STUDIO_ASSET_TEXTURE_PIXELS",
            )

        pixelsLeft -= pixelsCount.toInt()
        val pixelsAt = bytes.intAt(at + 76)
        if (pixelsAt < 0)
            throw AssetException("invalid MDL: texture $index data lies outside the file")

        val paletteEnd = pixelsAt.toLong() + pixelsCount + PALETTE_SIZE
        if (paletteEnd > bytes.size.toLong())
            throw AssetException("invalid MDL: texture $index data lies outside the file")

        val pixelsEnd = pixelsAt + pixelsCount.toInt()
        textures.add(
            Mdl.Texture(
                name = name,
                flags = bytes.intAt(at + 64),
                width = width,
                height = height,
                pixels = bytes.copyOfRange(pixelsAt, pixelsEnd),
                palette = Palette(bytes.copyOfRange(pixelsEnd, paletteEnd.toInt())),
            ),
        )
    }

    return textures
}

private fun textureDimension(bytes: ByteArray, at: Int, index: Int, axis: String): Int {
    val value = bytes.intAt(at)
    if (value !in 1..MAX_STUDIO_TEXTURE_DIMENSION)
        throw AssetException("invalid MDL: texture $index has invalid $axis $value")

    return value
}

private fun parseSkinFamilies(
    bytes: ByteArray,
    referencesRaw: Int,
    familiesRaw: Int,
    offset: Int,
    textures: Int,
): List<List<Int>> {
    if (referencesRaw < 0)
        throw AssetException("invalid MDL: skin reference count $referencesRaw is invalid")

    if (referencesRaw > MAX_STUDIO_TEXTURES) {
        throw AssetException(
            "invalid MDL: skin reference count $referencesRaw exceeds $MAX_STUDIO_TEXTURES",
        )
    }

    if (referencesRaw == 0) return emptyList()
    if (familiesRaw < 0)
        throw AssetException("invalid MDL: skin family count $familiesRaw is invalid")

    if (familiesRaw == 0) throw AssetException("invalid MDL: skin family count 0 is invalid")
    val [familyCount, familyStart] =
        table(
            bytes,
            "skin family",
            familiesRaw,
            offset,
            referencesRaw * 2,
            MAX_STUDIO_SKIN_FAMILIES,
        )

    return List(familyCount) { family ->
        List(referencesRaw) { reference ->
            val at = familyStart + (family * referencesRaw + reference) * 2
            val texture = bytes.i16At(at)
            if (texture !in 0 until textures) {
                throw AssetException(
                    "invalid MDL: skin family $family reference $reference names invalid texture $texture",
                )
            }
            texture
        }
    }
}

private fun parseBodyParts(
    bytes: ByteArray,
    count: Int,
    offset: Int,
    bones: Int,
    skinReferences: Int,
    budget: RenderBudget,
): List<Mdl.BodyPart> {
    val [bodyPartCount, bodyPartStart] =
        table(bytes, "body part", count, offset, BODY_PART_SIZE, MAX_STUDIO_BODY_PARTS)

    return List(bodyPartCount) { index ->
        val at = bodyPartStart + index * BODY_PART_SIZE
        val name = bytes.nameAt(at, 64, "body part", index)
        val modelsCount = bytes.intAt(at + 64)
        if (modelsCount < 1)
            throw AssetException(
                "invalid MDL: body part $index has invalid model count $modelsCount",
            )

        val base = bytes.intAt(at + 68)
        if (base < 1) throw AssetException("invalid MDL: body part $index has invalid base $base")
        val [modelCount, modelStart] =
            table(
                bytes,
                "model",
                modelsCount,
                bytes.intAt(at + 72),
                SUBMODEL_SIZE,
                MAX_STUDIO_MODELS,
            )
        val models =
            List(modelCount) { modelIndex ->
                parseSubmodel(
                    bytes,
                    modelStart + modelIndex * SUBMODEL_SIZE,
                    index,
                    modelIndex,
                    bones,
                    skinReferences,
                    budget,
                )
            }
        Mdl.BodyPart(name, base, models)
    }
}

private fun parsePoints(
    bytes: ByteArray,
    count: Int,
    info: Int,
    data: Int,
    what: String,
    part: Int,
    model: Int,
    bones: Int,
    budget: RenderBudget,
): List<Mdl.Point> {
    val [pointCount, pointStart] = table(bytes, what, count, info, 1, MAX_STUDIO_VERTICES)
    if (pointCount > budget.points)
        throw AssetException(
            "invalid MDL: part $part model $model $what exceeds $MAX_STUDIO_ASSET_POINTS",
        )

    budget.points -= pointCount
    val dataStart = table(bytes, what, pointCount, data, 12, MAX_STUDIO_VERTICES).start

    return List(pointCount) { index ->
        val bone = bytes[pointStart + index].toInt() and 0xFF
        if (bone >= bones) {
            throw AssetException(
                "invalid MDL: part $part model $model $what $index names bone $bone outside the model's bones",
            )
        }
        Mdl.Point(bytes.finiteVec3(dataStart + index * 12, what, index), bone)
    }
}

private fun parseSubmodel(
    bytes: ByteArray,
    at: Int,
    part: Int,
    model: Int,
    bones: Int,
    skinReferences: Int,
    budget: RenderBudget,
): Mdl.Submodel {
    val name = bytes.nameAt(at, 64, "model", model)
    val vertices =
        parsePoints(
            bytes,
            bytes.intAt(at + 80),
            bytes.intAt(at + 84),
            bytes.intAt(at + 88),
            "vertex",
            part,
            model,
            bones,
            budget,
        )
    val normals =
        parsePoints(
            bytes,
            bytes.intAt(at + 92),
            bytes.intAt(at + 96),
            bytes.intAt(at + 100),
            "normal",
            part,
            model,
            bones,
            budget,
        )
    val [meshCount, meshStart] =
        table(
            bytes,
            "mesh",
            bytes.intAt(at + 72),
            bytes.intAt(at + 76),
            MESH_SIZE,
            MAX_STUDIO_MESHES,
        )
    val trianglesLeft = ModelTriangleBudget(MAX_STUDIO_TRIANGLES)
    val meshes =
        List(meshCount) { meshIndex ->
            val meshAt = meshStart + meshIndex * MESH_SIZE
            val declared = bytes.intAt(meshAt)
            if (declared < 0) {
                throw AssetException(
                    "invalid MDL: part $part model $model mesh $meshIndex has invalid triangle count $declared",
                )
            }

            val skinReference = bytes.intAt(meshAt + 8)
            if (skinReference !in 0 until skinReferences) {
                throw AssetException(
                    "invalid MDL: part $part model $model mesh $meshIndex has invalid skin reference $skinReference",
                )
            }

            val commands = bytes.intAt(meshAt + 4)
            if (commands < 0)
                throw AssetException(
                    "invalid MDL: part $part model $model mesh $meshIndex commands lie outside the file",
                )

            val triangles =
                decodeCommands(bytes, commands, vertices.size, normals.size, trianglesLeft, budget)
            if (triangles.size != declared) {
                throw AssetException(
                    "invalid MDL: part $part model $model mesh $meshIndex decoded ${triangles.size} triangles, declared $declared",
                )
            }
            Mdl.Mesh(skinReference, triangles)
        }

    return Mdl.Submodel(name, vertices, normals, meshes)
}

private fun meshValue(bytes: ByteArray, at: Int): Int {
    if (at < 0 || at.toLong() + 2L > bytes.size.toLong()) {
        throw AssetException("invalid MDL: mesh commands lie outside the file")
    }

    return bytes.i16At(at)
}

private fun decodeCommands(
    bytes: ByteArray,
    start: Int,
    vertices: Int,
    normals: Int,
    modelBudget: ModelTriangleBudget,
    assetBudget: RenderBudget,
): List<List<Mdl.Corner>> {
    val triangles = ArrayList<List<Mdl.Corner>>()
    var at = start
    while (true) {
        val count = meshValue(bytes, at)
        at += 2
        if (count == 0) return triangles

        val corners = if (count < 0) -count else count
        if (corners < 3)
            throw AssetException("invalid MDL: a mesh command has fewer than three corners")

        val decoded = ArrayList<Mdl.Corner>(corners)
        repeat(corners) {
            val vertex = meshValue(bytes, at)
            val normal = meshValue(bytes, at + 2)
            val s = meshValue(bytes, at + 4)
            val t = meshValue(bytes, at + 6)
            if (vertex !in 0 until vertices || normal !in 0 until normals) {
                throw AssetException(
                    "invalid MDL: a mesh corner lies outside the model's vertices or normals",
                )
            }

            decoded.add(Mdl.Corner(vertex, normal, s, t))
            at += 8
        }
        val cost = corners - 2
        if (cost > modelBudget.remaining)
            throw AssetException("invalid MDL: more triangles than the model may have")

        if (cost > assetBudget.triangles)
            throw AssetException("invalid MDL: triangles exceed $MAX_STUDIO_ASSET_TRIANGLES")

        modelBudget.remaining -= cost
        assetBudget.triangles -= cost
        for (k in 0 until cost) {
            val triangle =
                if (count < 0) {
                    listOf(decoded[0], decoded[k + 1], decoded[k + 2])
                } else if (k % 2 == 0) {
                    listOf(decoded[k], decoded[k + 1], decoded[k + 2])
                } else {
                    listOf(decoded[k + 1], decoded[k], decoded[k + 2])
                }
            triangles.add(triangle)
        }
    }
}

private data class TableRange(val count: Int, val start: Int)

private data class ParsedSequence(
    val sequence: Mdl.Sequence,
    val animationOffset: Int,
    val blends: Int,
)

private class AnimationBudget(var remaining: Int) {
    fun consume(frames: Int) {
        val cost = frames.toLong() * 3L
        if (cost > remaining.toLong())
            throw AssetException(
                "invalid MDL: studio animation exceeds $MAX_STUDIO_ANIMATION_BYTES decoded bytes",
            )
        remaining -= cost.toInt()
    }
}

private class RenderBudget(var triangles: Int, var points: Int)

private class ModelTriangleBudget(var remaining: Int)
