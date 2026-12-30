package io.github.nanamochi.gsdem.graphics.model

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.gamedata.formats.Mdl
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.truncate

private const val ROWS = 3
private const val COLUMNS = 4
private const val SEQUENCE_FADE = 0.2

internal object ModelPose {
    fun estimateFrame(
        sequence: Mdl.Sequence,
        cycle: Double,
        advance: Double,
    ): Double {
        val last = sequence.frames.toDouble() - 1.0
        var frame = if (sequence.frames <= 1) 0.0 else cycle * last / 256.0
        frame += advance

        if (sequence.flags and 0x01 != 0) {
            if (sequence.frames > 1) {
                frame -= truncate(frame / last) * last
            }
            if (frame < 0.0) frame += last
        } else {
            if (frame >= sequence.frames.toDouble() - 1.001) {
                frame = sequence.frames.toDouble() - 1.001
            }
            if (frame < 0.0) frame = 0.0
        }

        return frame
    }

    fun evaluatePose(
        model: Mdl,
        sequenceIndex: Int,
        frame: Double,
        blending: List<Double>,
        controllers: List<Double>,
        origin: Vector3,
        angles: Vector3,
        player: Boolean = false,
        gait: GaitPose? = null,
        previous: PreviousPose? = null,
    ): List<BoneTransform>? {
        val placement = placementMatrix(origin, angles)
        if (model.bones.isEmpty()) return listOf(placement)

        val sequence =
            model.sequences.getOrNull(sequenceIndex.coerceAtLeast(0))
                ?: model.sequences.firstOrNull()
                ?: return null

        if (sequence.animation.isEmpty()) return null
        if (sequence.animation.any { it.size != model.bones.size }) return null

        val blend = blending.toMutableList()
        var controls = controllers.toMutableList()
        val poseAngles = angles.cpy()
        var gaitState: GaitState? = null

        if (player) {
            if (gait == null) {
                controls = MutableList(4) { 127.0 }
            } else {
                val [aim, rest] = playerBlend(sequence, halfTurn(poseAngles.x))
                blend[0] = aim
                poseAngles.x = rest.toFloat()
                controls = MutableList(4) { gait.torso.toDouble() }
                poseAngles.y = if (gait.yaw < 0f) gait.yaw + 360f else gait.yaw
                val legs = model.sequences.getOrNull(gait.sequence)
                if (legs != null) {
                    gaitState = GaitState(gait.sequence, gaitFrame(legs, gait))
                }
            }
        }

        val adjustments = controllerAdjustments(model, controls)
        val current = sequencePose(model, sequence, frame, blend, adjustments)

        if (previous != null && previous.since.isFinite() && previous.since < SEQUENCE_FADE) {
            val oldSequence = model.sequences.getOrNull(previous.sequence)
            if (
                oldSequence != null &&
                    oldSequence.animation.isNotEmpty() &&
                    oldSequence.animation.all { it.size == model.bones.size }
            ) {
                val advance =
                    previous.elapsed.coerceAtLeast(0.0) * previous.framerate * oldSequence.fps
                val oldBlend = previous.blending.toMutableList()
                if (player && gait != null && oldBlend.isNotEmpty()) {
                    oldBlend[0] = blend[0]
                }

                val old =
                    sequencePose(
                        model,
                        oldSequence,
                        estimateFrame(oldSequence, previous.cycle, advance),
                        oldBlend,
                        adjustments,
                    )
                slerpBones(
                    current.rotations,
                    current.positions,
                    old.rotations,
                    old.positions,
                    1.0 - previous.since / SEQUENCE_FADE,
                )
            }
        }

        if (gaitState != null) {
            val gaitSequence = model.sequences.getOrNull(gaitState.sequence)
            if (gaitSequence != null) {
                val gaitPose = calcRotations(model, gaitSequence, 0, gaitState.frame, adjustments)
                var copy = true
                for ([index, bone] in model.bones.withIndex()) {
                    val parent = bone.parent
                    if (bone.name == "Bip01 Spine") {
                        copy = false
                    } else if (parent != null && model.bones[parent].name == "Bip01 Pelvis") {
                        copy = true
                    }
                    if (copy) {
                        current.rotations[index] = gaitPose.rotations[index]
                        current.positions[index] = gaitPose.positions[index]
                    }
                }
            }
        }

        val finalPlacement = placementMatrix(origin, poseAngles)
        val bones = ArrayList<BoneTransform>(model.bones.size)
        for ([index, bone] in model.bones.withIndex()) {
            val local = boneMatrix(current.rotations[index], current.positions[index])
            val parent = bone.parent?.let { bones.getOrNull(it) } ?: finalPlacement
            bones.add(parent.concat(local))
        }

        return bones
    }

    private fun playerBlend(
        sequence: Mdl.Sequence,
        pitch: Double,
    ): Pair<Double, Double> {
        val start = sequence.blendStart[0].toDouble()
        val end = sequence.blendEnd[0].toDouble()

        var blend = truncate(pitch * 3.0)
        var remaining = pitch

        if (blend < start) {
            remaining -= start / 3.0
            blend = 0.0
        } else if (blend > end) {
            remaining -= end / 3.0
            blend = 255.0
        } else {
            blend =
                if (end - start < 0.1) 127.0 else truncate(255.0 * (blend - start) / (end - start))
            remaining = 0.0
        }

        return blend to remaining
    }

    private fun gaitFrame(sequence: Mdl.Sequence, gait: GaitPose): Double {
        val frames = sequence.frames.toDouble()
        if (frames <= 0.0) return 0.0

        val linear = sequence.linearMovement.x.toDouble()
        val raw =
            if (linear > 0.0) {
                gait.distance / linear * frames
            } else {
                sequence.fps.toDouble() * gait.elapsed
            }

        val frame = raw - truncate(raw / frames) * frames
        return if (frame < 0.0) frame + frames else frame
    }

    private fun halfTurn(x: Float): Double {
        val wrapped = x.toDouble() - truncate(x.toDouble() / 360.0) * 360.0

        return when {
            wrapped > 180.0 -> wrapped - 360.0
            wrapped < -180.0 -> wrapped + 360.0
            else -> wrapped
        }
    }

    private fun controllerAdjustments(
        model: Mdl,
        controllers: List<Double>,
    ): List<Double> =
        model.boneControllers.map { [_, axis, wraps, start, end, _, index] ->
            val startValue = start.toDouble()
            val endValue = end.toDouble()
            val value =
                if (index <= 3) {
                    val controller = controllers.getOrElse(index) { 127.0 }
                    if (wraps) {
                        controller * (360.0 / 256.0) + startValue
                    } else {
                        val fraction = (controller / 255.0).coerceIn(0.0, 1.0)
                        (1.0 - fraction) * startValue + fraction * endValue
                    }
                } else {
                    startValue
                }

            when (axis) {
                0x08,
                0x10,
                0x20 -> value * (PI / 180.0)
                else -> value
            }
        }

    private fun sequencePose(
        model: Mdl,
        sequence: Mdl.Sequence,
        frame: Double,
        blending: List<Double>,
        adjustments: List<Double>,
    ): BonePose {
        val pose = calcRotations(model, sequence, 0, frame, adjustments)
        if (sequence.animation.size > 1) {
            val second = calcRotations(model, sequence, 1, frame, adjustments)
            slerpBones(
                pose.rotations,
                pose.positions,
                second.rotations,
                second.positions,
                (blending.getOrElse(0) { 0.0 }) / 255.0,
            )

            if (sequence.animation.size == 4) {
                val third = calcRotations(model, sequence, 2, frame, adjustments)
                val fourth = calcRotations(model, sequence, 3, frame, adjustments)
                slerpBones(
                    third.rotations,
                    third.positions,
                    fourth.rotations,
                    fourth.positions,
                    (blending.getOrElse(0) { 0.0 }) / 255.0,
                )
                slerpBones(
                    pose.rotations,
                    pose.positions,
                    third.rotations,
                    third.positions,
                    (blending.getOrElse(1) { 0.0 }) / 255.0,
                )
            }
        }

        return pose
    }

    private fun calcRotations(
        model: Mdl,
        sequence: Mdl.Sequence,
        blend: Int,
        frameValue: Double,
        adjustments: List<Double>,
    ): BonePose {
        var frame = frameValue
        if (frame > sequence.frames.toDouble() - 1.0) {
            frame = 0.0
        } else if (frame < -0.01) {
            frame = -0.01
        }

        val wholeFrame = truncate(frame)
        val fraction = frame - wholeFrame
        val whole = wholeFrame.toInt()
        val tracks = sequence.animation[blend]
        val rotations = ArrayList<DoubleArray>(model.bones.size)
        val positions = ArrayList<DoubleArray>(model.bones.size)
        for ([index, bone] in model.bones.withIndex()) {
            val first = DoubleArray(3)
            val second = DoubleArray(3)
            for (axis in 0 until 3) {
                val channel = axis + 3
                val value = bone.value[channel].toDouble()
                val track = tracks.getOrNull(index)?.getOrNull(channel)
                if (track == null) {
                    first[axis] = value
                    second[axis] = value
                } else {
                    val [from, towards] = track.rotation(whole)
                    val scale = bone.scale[channel].toDouble()
                    first[axis] = value + from.toDouble() * scale
                    second[axis] = value + towards.toDouble() * scale
                }

                val controller = bone.controllers[channel]
                if (controller != null) {
                    first[axis] += adjustments[controller]
                    second[axis] += adjustments[controller]
                }
            }

            rotations.add(
                if (first.indices.any { first[it] != second[it] }) {
                    quaternionSlerp(angleQuaternion(first), angleQuaternion(second), fraction)
                } else {
                    angleQuaternion(first)
                }
            )

            val position = DoubleArray(3)
            for (axis in 0 until 3) {
                var slot = bone.value[axis].toDouble()
                val track = tracks.getOrNull(index)?.getOrNull(axis)
                if (track != null) {
                    val [from, towards] = track.translation(whole)
                    slot +=
                        (from.toDouble() * (1.0 - fraction) + fraction * towards.toDouble()) *
                            bone.scale[axis].toDouble()
                }
                val controller = bone.controllers[axis]
                if (controller != null) {
                    slot += adjustments[controller]
                }
                position[axis] = slot
            }
            positions.add(position)
        }

        val motionBone = sequence.activeMotionBone()
        if (motionBone != null && motionBone in model.bones.indices) {
            val flags = intArrayOf(0x01, 0x02, 0x04)
            for ([axis, flag] in flags.withIndex()) {
                if (sequence.motionType and flag != 0) {
                    positions[motionBone][axis] = 0.0
                }
            }
        }

        return BonePose(rotations, positions)
    }

    private fun slerpBones(
        rotations: MutableList<DoubleArray>,
        positions: MutableList<DoubleArray>,
        otherRotations: List<DoubleArray>,
        otherPositions: List<DoubleArray>,
        weightValue: Double,
    ) {
        val weight = weightValue.coerceIn(0.0, 1.0)
        val complement = 1.0 - weight
        for (index in rotations.indices) {
            rotations[index] = quaternionSlerp(rotations[index], otherRotations[index], weight)
            for (axis in 0 until 3) {
                positions[index][axis] =
                    positions[index][axis] * complement + otherPositions[index][axis] * weight
            }
        }
    }

    private fun angleQuaternion(angles: DoubleArray): DoubleArray {
        val sy = sin(angles[2] * 0.5)
        val cy = cos(angles[2] * 0.5)
        val sp = sin(angles[1] * 0.5)
        val cp = cos(angles[1] * 0.5)
        val sr = sin(angles[0] * 0.5)
        val cr = cos(angles[0] * 0.5)
        return doubleArrayOf(
            sr * cp * cy - cr * sp * sy,
            cr * sp * cy + sr * cp * sy,
            cr * cp * sy - sr * sp * cy,
            cr * cp * cy + sr * sp * sy,
        )
    }

    private fun quaternionSlerp(
        p: DoubleArray,
        q: DoubleArray,
        t: Double,
    ): DoubleArray {
        var other = q
        var a = 0.0
        var b = 0.0
        for (i in 0 until 4) {
            a += (p[i] - other[i]) * (p[i] - other[i])
            b += (p[i] + other[i]) * (p[i] + other[i])
        }
        if (a > b) other = DoubleArray(4) { -other[it] }
        val cosom = p[0] * other[0] + p[1] * other[1] + p[2] * other[2] + p[3] * other[3]
        val result = DoubleArray(4)
        if (1.0 + cosom > 0.000001) {
            val sclp: Double
            val sclq: Double
            if (1.0 - cosom > 0.000001) {
                val omega = acos(cosom)
                val sinom = sin(omega)
                sclp = sin((1.0 - t) * omega) / sinom
                sclq = sin(t * omega) / sinom
            } else {
                sclp = 1.0 - t
                sclq = t
            }
            for (i in 0 until 4) result[i] = sclp * p[i] + sclq * other[i]
        } else {
            val fallback = doubleArrayOf(-other[1], other[0], -other[3], other[2])
            val sclp = sin((1.0 - t) * (0.5 * PI))
            val sclq = sin(t * (0.5 * PI))
            for (i in 0 until 4) {
                result[i] = if (i < 3) sclp * p[i] + sclq * fallback[i] else 0.0
            }
        }
        return result
    }

    private fun boneMatrix(
        q: DoubleArray,
        position: DoubleArray,
    ): BoneTransform =
        BoneTransform(
            listOf(
                listOf(
                    1.0 - 2.0 * q[1] * q[1] - 2.0 * q[2] * q[2],
                    2.0 * q[0] * q[1] - 2.0 * q[3] * q[2],
                    2.0 * q[0] * q[2] + 2.0 * q[3] * q[1],
                    position[0],
                ),
                listOf(
                    2.0 * q[0] * q[1] + 2.0 * q[3] * q[2],
                    1.0 - 2.0 * q[0] * q[0] - 2.0 * q[2] * q[2],
                    2.0 * q[1] * q[2] - 2.0 * q[3] * q[0],
                    position[1],
                ),
                listOf(
                    2.0 * q[0] * q[2] - 2.0 * q[3] * q[1],
                    2.0 * q[1] * q[2] + 2.0 * q[3] * q[0],
                    1.0 - 2.0 * q[0] * q[0] - 2.0 * q[1] * q[1],
                    position[2],
                ),
            )
        )

    private fun placementMatrix(
        origin: Vector3,
        angles: Vector3,
    ): BoneTransform {
        val rows =
            angleMatrix(
                doubleArrayOf(-angles.x.toDouble(), angles.y.toDouble(), angles.z.toDouble())
            )

        return BoneTransform(
            listOf(
                listOf(rows[0][0], rows[0][1], rows[0][2], origin.x.toDouble()),
                listOf(rows[1][0], rows[1][1], rows[1][2], origin.y.toDouble()),
                listOf(rows[2][0], rows[2][1], rows[2][2], origin.z.toDouble()),
            )
        )
    }

    private fun angleMatrix(angles: DoubleArray): List<List<Double>> {
        val yawAngle = angles[1] * (PI * 2.0 / 360.0)
        val sy = sin(yawAngle)
        val cy = cos(yawAngle)

        val pitchAngle = angles[0] * (PI * 2.0 / 360.0)
        val sp = sin(pitchAngle)
        val cp = cos(pitchAngle)

        val rollAngle = angles[2] * (PI * 2.0 / 360.0)
        val sr = sin(rollAngle)
        val cr = cos(rollAngle)

        return listOf(
            listOf(cp * cy, sr * sp * cy + cr * -sy, cr * sp * cy + -sr * -sy, 0.0),
            listOf(cp * sy, sr * sp * sy + cr * cy, cr * sp * sy + -sr * cy, 0.0),
            listOf(-sp, sr * cp, cr * cp, 0.0),
        )
    }
}

/** A bone's transform in world space. */
internal class BoneTransform private constructor(private val values: DoubleArray) {
    constructor(rows: List<List<Double>>) : this(flatten(rows))

    operator fun get(row: Int, column: Int): Double = values[row * COLUMNS + column]

    val rows: List<List<Double>>
        get() = List(ROWS) { row -> List(COLUMNS) { column -> get(row, column) } }

    fun concat(second: BoneTransform): BoneTransform {
        val out = DoubleArray(ROWS * COLUMNS)
        for (row in 0 until ROWS) {
            for (column in 0 until COLUMNS) {
                val carried =
                    this[row, 0] * second[0, column] +
                        this[row, 1] * second[1, column] +
                        this[row, 2] * second[2, column]
                out[row * COLUMNS + column] = if (column == 3) carried + this[row, 3] else carried
            }
        }

        return BoneTransform(out)
    }

    fun transformPoint(point: Vector3): Vector3 =
        Vector3(
            (get(0, 0) * point.x + get(0, 1) * point.y + get(0, 2) * point.z).toFloat() +
                get(0, 3).toFloat(),
            (get(1, 0) * point.x + get(1, 1) * point.y + get(1, 2) * point.z).toFloat() +
                get(1, 3).toFloat(),
            (get(2, 0) * point.x + get(2, 1) * point.y + get(2, 2) * point.z).toFloat() +
                get(2, 3).toFloat(),
        )

    fun transformDirection(direction: Vector3): Vector3 =
        Vector3(
            (get(0, 0) * direction.x + get(0, 1) * direction.y + get(0, 2) * direction.z).toFloat(),
            (get(1, 0) * direction.x + get(1, 1) * direction.y + get(1, 2) * direction.z).toFloat(),
            (get(2, 0) * direction.x + get(2, 1) * direction.y + get(2, 2) * direction.z).toFloat(),
        )
}

internal data class GaitPose(
    val sequence: Int,
    val yaw: Float,
    val torso: Float,
    val distance: Double,
    val elapsed: Double,
)

data class PreviousPose(
    val sequence: Int,
    val cycle: Double,
    val elapsed: Double,
    val framerate: Double,
    val blending: List<Double>,
    val since: Double,
)

private data class GaitState(val sequence: Int, val frame: Double)

private class BonePose(
    val rotations: MutableList<DoubleArray>,
    val positions: MutableList<DoubleArray>,
)

private fun flatten(rows: List<List<Double>>): DoubleArray {
    require(rows.size == ROWS) { "a bone transform has three rows" }

    val values = DoubleArray(ROWS * COLUMNS)
    for ([row, entries] in rows.withIndex()) {
        require(entries.size == COLUMNS) { "a bone transform row has four columns" }

        for ([column, entry] in entries.withIndex()) {
            values[row * COLUMNS + column] = entry
        }
    }

    return values
}
