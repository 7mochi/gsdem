package io.github.nanamochi.gsdem.graphics.model

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException
import io.github.nanamochi.gsdem.gamedata.GameContent
import io.github.nanamochi.gsdem.gamedata.formats.Mdl
import io.github.nanamochi.gsdem.gamedata.formats.loadMdl
import io.github.nanamochi.gsdem.graphics.effect.RenderFlash
import io.github.nanamochi.gsdem.graphics.gl.Mesh
import io.github.nanamochi.gsdem.graphics.gl.TextureCache
import io.github.nanamochi.gsdem.graphics.light.LightTree
import io.github.nanamochi.gsdem.simulation.PresentedScene
import io.github.nanamochi.gsdem.simulation.state.DynamicLight
import kotlin.math.floor
import kotlin.random.Random

/** Draws studio models with CPU skinning. */
internal class ModelRenderer(
    private val content: GameContent?,
    private val lightTree: LightTree?,
) : Disposable {
    private val shaderProgram =
        ShaderProgram(
            Gdx.files.internal("shaders/model.vert").readString(),
            Gdx.files.internal("shaders/model.frag").readString(),
        )
    private val uniformViewProjection: Int
    private val uniformTexture: Int
    private val uniformGamma: Int
    private val uniformLightParams: Int
    private val uniformAlpha: Int
    private val textures = TextureCache()
    private val modelCache = HashMap<String, Model?>()
    private val modelTextures = HashMap<String, List<Texture>>()
    private val variants = HashMap<String, GpuModel?>()
    private val animationStates = HashMap<Int, AnimationState>()
    private val flashes = ArrayList<RenderFlash>()
    private val guns = HashMap<Int, Vector3>()
    private var lastRenderTime: Double? = null
    private var disposed = false

    init {
        if (!shaderProgram.isCompiled) {
            shaderProgram.dispose()
            throw GdxRuntimeException("Failed to compile model shader: ${shaderProgram.log}")
        }

        uniformViewProjection = shaderProgram.fetchUniformLocation("u_viewProjection", false)
        uniformTexture = shaderProgram.fetchUniformLocation("u_texture", false)
        uniformGamma = shaderProgram.fetchUniformLocation("u_gamma", false)
        uniformLightParams = shaderProgram.fetchUniformLocation("u_lightParams", false)
        uniformAlpha = shaderProgram.fetchUniformLocation("u_alpha", false)
    }

    fun render(
        viewProjection: Matrix4,
        scene: PresentedScene,
        lightStyles: FloatArray,
        gamma: FloatArray,
        eyeOrigin: Vector3,
        eyeAngles: Vector3,
        afterWorld: (List<RenderFlash>, Map<Int, Vector3>) -> Unit = { _, _ -> },
    ) {
        val requested = models(scene)
        val eyeRight = angleRight(eyeAngles)
        val world = requested.filterNot { it.viewmodel }
        val viewmodel = requested.filter { it.viewmodel }
        val time = scene.time
        val since = lastRenderTime ?: Double.NEGATIVE_INFINITY
        val dt = lastRenderTime?.let { (time - it).coerceIn(0.0, 1.0) } ?: 0.0
        if (lastRenderTime != null && time < lastRenderTime!!) {
            animationStates.clear()
            flashes.clear()
        }
        flashes.removeAll {
            it.born > time || !(it.born > since || time - it.born < 0.01)
        }
        lastRenderTime = time
        guns.clear()

        draw(
            viewProjection,
            world,
            lightStyles,
            gamma,
            scene.lights,
            eyeOrigin,
            eyeRight,
            fireEvents = true,
            collectOnly = false,
            time = time,
            dt = dt,
        )
        draw(
            viewProjection,
            viewmodel,
            lightStyles,
            gamma,
            scene.lights,
            eyeOrigin,
            eyeRight,
            fireEvents = true,
            collectOnly = true,
            time = time,
            dt = dt,
        )
        afterWorld(flashes, guns)

        if (viewmodel.isNotEmpty()) {
            Gdx.gl.glDepthMask(true)
            Gdx.gl.glClearDepthf(1f)
            Gdx.gl.glClear(GL20.GL_DEPTH_BUFFER_BIT)
            draw(
                viewProjection,
                viewmodel,
                lightStyles,
                gamma,
                scene.lights,
                eyeOrigin,
                eyeRight,
                fireEvents = false,
                collectOnly = false,
                time = time,
                dt = dt,
            )
        }
    }

    private fun draw(
        viewProjection: Matrix4,
        requested: List<RenderModel>,
        lightStyles: FloatArray,
        gamma: FloatArray,
        lights: List<DynamicLight>,
        eyeOrigin: Vector3,
        eyeRight: Vector3,
        fireEvents: Boolean,
        collectOnly: Boolean,
        time: Double,
        dt: Double,
    ) {
        if (requested.isEmpty()) return

        var boundShader = false

        for (request in requested) {
            val path = request.path.replace('\\', '/').lowercase()
            val model = load(path) ?: continue
            val gpuTextures = modelTextures[path] ?: continue
            val variant = variant(model, path, request.body, request.skin, gpuTextures) ?: continue
            val sequence =
                model.mdl.sequences.getOrNull(request.sequence.coerceAtLeast(0))
                    ?: model.mdl.sequences.firstOrNull()
                    ?: continue

            val frame =
                ModelPose.estimateFrame(
                    sequence,
                    request.frame.toDouble(),
                    request.elapsed.toDouble() *
                        request.framerate.toDouble() *
                        sequence.fps.toDouble(),
                )
            val bones =
                ModelPose.evaluatePose(
                    model.mdl,
                    request.sequence,
                    frame,
                    request.blending.map { it.toDouble() },
                    request.controllers.map { it.toDouble() },
                    request.origin,
                    request.angles,
                    player = request.player,
                    gait =
                        if (request.gaitSequence != 0) {
                            GaitPose(
                                request.gaitSequence,
                                request.gaitYaw,
                                request.gaitTorso,
                                request.gaitDistance.toDouble(),
                                request.gaitElapsed.toDouble(),
                            )
                        } else {
                            null
                        },
                    previous = request.previous,
                ) ?: continue
            if (fireEvents && request.events) {
                fireAnimationEvents(
                    request,
                    model.mdl,
                    frame,
                    bones,
                    time,
                    dt,
                )
            }
            if (request.events) {
                val attachment = model.mdl.attachments.firstOrNull()
                if (attachment != null) {
                    (val boneIndex = bone, val origin) = attachment
                    val bone = bones.getOrNull(boneIndex)
                    if (bone != null) guns[request.holder] = bone.transformPoint(origin)
                }
            }
            if (collectOnly) continue

            if (!boundShader) {
                Gdx.gl.glDisable(GL20.GL_CULL_FACE)
                Gdx.gl.glDepthFunc(GL20.GL_LESS)
                shaderProgram.bind()
                shaderProgram.setUniformMatrix(uniformViewProjection, viewProjection)
                shaderProgram.setUniformi(uniformTexture, 0)
                shaderProgram.setUniform4fv(uniformGamma, gamma, 0, 4)
                shaderProgram.setUniform4fv(uniformLightParams, gamma, 4, 4)
                boundShader = true
            }
            shaderProgram.setUniformf(uniformAlpha, request.alpha)

            val rawLight = lightTree?.at(request.origin, lightStyles)
            val light =
                modelLight(
                    color =
                        when {
                            rawLight != null -> rawLight
                            lightTree == null -> Vector3(255f, 255f, 255f)
                            else -> Vector3.Zero
                        },
                    point = request.origin,
                    lights = lights,
                    modelFlags = model.mdl.flags,
                )
            variant.mesh.updateVertices(variant.skin(bones, light, eyeOrigin, eyeRight))
            variant.mesh.bind()

            for ((texture, first, count, additive) in variant.batches) {
                if (additive) {
                    Gdx.gl.glEnable(GL20.GL_BLEND)
                    Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
                } else if (request.alpha < 1f) {
                    Gdx.gl.glEnable(GL20.GL_BLEND)
                    Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
                }
                variant.textures.getOrNull(texture)?.bind(0)
                variant.mesh.render(first, count)
                if (additive || request.alpha < 1f) Gdx.gl.glDisable(GL20.GL_BLEND)
            }

            variant.mesh.unbind()
        }

        if (boundShader) Gdx.gl20.glUseProgram(0)
    }

    private fun fireAnimationEvents(
        request: RenderModel,
        model: Mdl,
        frame: Double,
        bones: List<BoneTransform>,
        time: Double,
        dt: Double,
    ) {
        val sequence =
            model.sequences.getOrNull(request.sequence.coerceAtLeast(0))
                ?: model.sequences.firstOrNull()
                ?: return
        val looping = sequence.flags and 0x01 != 0
        val before = animationStates[request.holder]
        if (request.viewmodel) {
            val startedAt = request.startedAt ?: return
            val same = before != null && before.startedAt == startedAt
            val firedTo = if (before != null && same) before.firedTo else null
            val step = dt * sequence.fps
            val start =
                if (!same && !looping) {
                    -0.01
                } else {
                    val base = frame - step
                    if (firedTo != null && (firedTo <= frame || !looping)) {
                        maxOf(base, firedTo)
                    } else {
                        base
                    }
                }
            if (dt > 0.0 || !same) {
                emitEvents(request.holder, model, sequence, start, frame, bones, time)
            }
            animationStates[request.holder] =
                AnimationState(
                    sequence = request.sequence,
                    startedAt = startedAt,
                    animTime = 0f,
                    cycle = 0f,
                    firedTo = frame,
                )
        } else {
            val begun =
                before != null &&
                    (before.sequence != request.sequence ||
                        (request.frame < before.cycle && before.animTime != request.animTime))
            val firedTo = if (before != null && !begun) before.firedTo else null
            val step = dt * request.framerate * sequence.fps
            val start =
                if (begun && !looping) {
                    -0.01
                } else {
                    val base = frame - step
                    if (firedTo != null && (firedTo <= frame || !looping)) {
                        maxOf(base, firedTo)
                    } else {
                        base
                    }
                }
            if (dt > 0.0 || begun) {
                emitEvents(request.holder, model, sequence, start, frame, bones, time)
            }
            animationStates[request.holder] =
                AnimationState(
                    sequence = request.sequence,
                    startedAt = 0.0,
                    animTime = request.animTime,
                    cycle = request.frame,
                    firedTo = frame,
                )
        }
    }

    private fun emitEvents(
        holder: Int,
        model: Mdl,
        sequence: Mdl.Sequence,
        start: Double,
        end: Double,
        bones: List<BoneTransform>,
        time: Double,
    ) {
        for ([index, event] in sequence.events.withIndex()) {
            val frame = event.frame.toDouble()
            if (event.event < 5000 || frame <= start || frame > end) continue
            val attachmentIndex =
                when (event.event) {
                    5001 -> 0
                    5011 -> 1
                    5021 -> 2
                    5031 -> 3
                    else -> continue
                }
            (val boneIndex = bone, val origin) =
                model.attachments.getOrNull(attachmentIndex) ?: continue
            val bone = bones.getOrNull(boneIndex) ?: continue
            val kind = event.options.trim().toIntOrNull() ?: 0
            val sprite = ((kind % 10) % 3).let { if (it < 0) -it else it }
            val scale =
                when (val value = (kind / 10).toFloat() * 0.1f) {
                    0f -> 0.5f
                    else -> value
                }
            val seed = (time.toRawBits() * 31 xor (holder.toLong() + 1) xor index.toLong()).toInt()
            flashes.add(
                RenderFlash(
                    sprite = "sprites/muzzleflash${sprite + 1}.spr",
                    origin = bone.transformPoint(origin),
                    scale = scale,
                    frame = Random(seed).nextInt(),
                    born = time,
                ),
            )
        }
    }

    private fun models(scene: PresentedScene): List<RenderModel> {
        val result = ArrayList<RenderModel>()

        for ((entity, origin, angles, gait, change) in scene.entities) {
            if (entity.number == 0 || entity.number == scene.viewEntity) continue
            if ((entity.floatField("effects").toLong() and 128L) != 0L) continue

            val player = scene.players.firstOrNull { it.slot + 1 == entity.number }
            val gaitSequence = entity.intField("gaitsequence")

            val modelIndex = entity.intField("modelindex")
            val modelPath =
                if (player?.model != null) {
                    val name = player.model
                    val named = "models/player/$name/$name.mdl"
                    when {
                        load(named) != null -> named
                        load("models/player.mdl") != null -> "models/player.mdl"
                        else -> continue
                    }
                } else {
                    scene.modelNames[modelIndex]?.replace('\\', '/')?.takeIf {
                        it.endsWith(".mdl")
                    } ?: continue
                }

            val previous =
                if (change != null && change.at != 0f) {
                    PreviousPose(
                        sequence = change.sequence.coerceAtLeast(0),
                        cycle = change.frame.toDouble(),
                        elapsed = change.heldAt - change.animtime.toDouble(),
                        framerate = change.framerate.toDouble(),
                        blending = change.blending.map { it.toDouble() },
                        since = scene.clientTime.toDouble() - change.at.toDouble(),
                    )
                } else {
                    null
                }

            result.add(
                RenderModel(
                    path = modelPath,
                    sequence = entity.intField("sequence"),
                    frame = entity.floatField("frame"),
                    elapsed = (scene.clientTime - entity.floatField("animtime")).coerceAtLeast(0f),
                    framerate = entity.floatField("framerate"),
                    body = entity.intField("body"),
                    skin = entity.intField("skin"),
                    origin = origin,
                    angles = angles,
                    controllers = List(4) { entity.floatField("controller[$it]") },
                    blending = List(2) { entity.floatField("blending[$it]") },
                    player = player != null,
                    gaitSequence = if (gait != null) gaitSequence else 0,
                    gaitYaw = gait?.yaw ?: 0f,
                    gaitTorso = gait?.torso ?: 0f,
                    gaitDistance = gait?.distance?.toFloat() ?: 0f,
                    gaitElapsed = gait?.elapsed?.toFloat() ?: 0f,
                    previous = previous,
                    holder = entity.number,
                    animTime = entity.floatField("animtime"),
                ),
            )
        }

        for (effect in scene.modelEffects) {
            if (effect.amount <= 0f) continue
            result.add(
                RenderModel(
                    path = effect.model,
                    sequence = 0,
                    frame = 0f,
                    elapsed = 0f,
                    framerate = 0f,
                    body = effect.body,
                    skin = 0,
                    origin = effect.origin,
                    angles = effect.angles,
                    controllers = List(4) { 127f },
                    blending = List(2) { 0f },
                    holder = 0,
                    events = false,
                    alpha = effect.amount,
                ),
            )
        }

        val viewModelPath =
            scene.viewModelPath
                ?: if (scene.povEntity == null) {
                    scene.modelNames[scene.status.viewModel]?.replace('\\', '/')?.takeIf {
                        it.endsWith(".mdl") && scene.status.health > 0
                    }
                } else {
                    null
                }

        if (viewModelPath != null) {
            val animation = scene.viewModelAnimation
            val aim = scene.camera.aim
            val origin = scene.camera.origin
            result.add(
                RenderModel(
                    path = viewModelPath,
                    sequence = animation?.sequence ?: 0,
                    frame = 0f,
                    elapsed =
                        if (animation != null) {
                            (scene.time - animation.startedAt).toFloat().coerceAtLeast(0f)
                        } else {
                            scene.clientTime
                        },
                    framerate = 1f,
                    body = animation?.body ?: 0,
                    skin = 0,
                    origin = Vector3(origin.x, origin.y, origin.z - 1f),
                    angles = Vector3(-aim.x, aim.y, aim.z),
                    controllers = List(4) { 127f },
                    blending = List(2) { 0f },
                    viewmodel = true,
                    holder = -1,
                    startedAt = animation?.startedAt,
                ),
            )
        }

        return result
    }

    private fun modelLight(
        color: Vector3,
        point: Vector3,
        lights: List<DynamicLight>,
        modelFlags: Int,
    ): ModelLight {
        val finalLight =
            Vector3(
                floor(color.x).coerceIn(0f, 255f),
                floor(color.y).coerceIn(0f, 255f),
                floor(color.z).coerceIn(0f, 255f),
            )
        var total = maxOf(finalLight.x, finalLight.y, finalLight.z)
        if (total == 0f) total = 1f

        val lightDir = Vector3(0f, 0f, -total)
        for (light in lights) {
            val distance = Vector3(point).sub(light.origin)
            val radius = distance.len()
            val add = light.radius - radius
            if (add <= 0f) continue

            total += add
            if (radius > 1f) {
                distance.scl(add / radius)
            } else {
                distance.scl(add)
            }
            lightDir.add(distance)
            finalLight.x += light.color.x * (add / 256f)
            finalLight.y += light.color.y * (add / 256f)
            finalLight.z += light.color.z * (add / 256f)
        }

        val scale = if ((modelFlags and STUDIO_AMBIENT_LIGHT) != 0) 0.6f else DIRECT_LIGHT
        lightDir.scl(scale)

        var shade = lightDir.len().toInt().toFloat()
        var ambient = (total - shade).toInt().toFloat()
        if (ambient > 128f) ambient = 128f
        if (ambient + shade > 255f) shade = 255f - ambient

        val brightest = maxOf(finalLight.x, finalLight.y, finalLight.z)
        val lightColor = if (brightest > 0f) finalLight.scl(1f / brightest) else Vector3(1f, 1f, 1f)
        val direction = if (lightDir.len2() > 0f) lightDir.nor() else Vector3(0f, 0f, -1f)

        return ModelLight(ambient, shade, lightColor, direction)
    }

    private fun load(path: String): Model? {
        val normalized = path.replace('\\', '/').lowercase()
        if (modelCache.containsKey(normalized)) return modelCache[normalized]

        val loaded = content?.let { content ->
            runCatching { Model(loadMdl(content, path), path) }.getOrNull()
        }
        modelCache[normalized] = loaded
        if (loaded != null) {
            modelTextures[normalized] =
                loaded.textures.map { image ->
                    textures.get(
                        key = image.key,
                        image = image,
                        mipmaps = false,
                        wrap = Texture.TextureWrap.Repeat,
                    )
                }
        }

        return loaded
    }

    private fun variant(
        model: Model,
        path: String,
        body: Int,
        skin: Int,
        gpuTextures: List<Texture>,
    ): GpuModel? {
        val key = "$path/$body/$skin"
        if (variants.containsKey(key)) return variants[key]

        val built = buildVariant(model, body, skin, gpuTextures)
        variants[key] = built

        return built
    }

    private fun buildVariant(
        model: Model,
        body: Int,
        skin: Int,
        gpuTextures: List<Texture>,
    ): GpuModel? {
        val mesh = model.mesh(body, skin) ?: return null
        val glMesh =
            Mesh(
                vertices = mesh.vertices,
                indices = mesh.indices,
                program = shaderProgram,
                strideBytes = 8 * 4,
                attributes =
                    listOf(
                        Mesh.Attribute("a_position", 3, 0),
                        Mesh.Attribute("a_uv", 2, 12),
                        Mesh.Attribute("a_light", 3, 20),
                    ),
            )

        return GpuModel(mesh.template, mesh.batches, glMesh, gpuTextures)
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        variants.values.forEach { it?.mesh?.dispose() }
        variants.clear()
        modelTextures.clear()
        modelCache.clear()
        textures.dispose()
        shaderProgram.dispose()
    }
}

private const val DIRECT_LIGHT = 0.9f
private const val STUDIO_AMBIENT_LIGHT = 1 shl 8
private const val SHADE_LAMBERT = 1.4953241f

private data class ModelLight(
    val ambient: Float,
    val shade: Float,
    val color: Vector3,
    val direction: Vector3,
) {
    /** A vertex's light, shaded by [normal]. */
    fun vertex(normal: Vector3): Vector3 {
        val lightcos = normal.dot(direction).coerceAtMost(1f)
        val softened = (lightcos + (SHADE_LAMBERT - 1f)) / SHADE_LAMBERT
        var illum = ambient + shade
        if (softened > 0f) illum -= shade * softened
        val level = illum.coerceIn(0f, 255f) / 255f
        return Vector3(color.x * level, color.y * level, color.z * level)
    }

    /** A flat-shaded vertex's light. */
    fun flat(): Vector3 {
        val level = (ambient + shade * 0.8f).coerceIn(0f, 255f) / 255f
        return Vector3(color.x * level, color.y * level, color.z * level)
    }
}

private class GpuModel(
    private val template: List<TemplateVertex>,
    val batches: List<Batch>,
    val mesh: Mesh,
    val textures: List<Texture>,
) {
    fun skin(
        bones: List<BoneTransform>,
        light: ModelLight,
        eyeOrigin: Vector3,
        eyeRight: Vector3,
    ): FloatArray {
        val out = FloatArray(template.size * 8)
        val chromeAxes = HashMap<Int, Pair<Vector3, Vector3>>()
        for ([index, vertex] in template.withIndex()) {
            val bone = bones.getOrNull(vertex.bone)
            val point = bone?.transformPoint(vertex.point) ?: vertex.point
            val normal =
                bones.getOrNull(vertex.normalBone)?.transformDirection(vertex.normal)
                    ?: vertex.normal.cpy()
            if (normal.len2() > 0f) normal.nor() else normal.set(0f, 0f, 1f)
            val lit = if (vertex.flat) light.flat() else light.vertex(normal)
            var u = vertex.u
            var v = vertex.v
            if (vertex.chrome) {
                val matrix = bones.getOrNull(vertex.normalBone)
                if (matrix != null) {
                    val boneOrigin =
                        Vector3(
                            matrix[0, 3].toFloat(),
                            matrix[1, 3].toFloat(),
                            matrix[2, 3].toFloat(),
                        )
                    val [right, up] =
                        chromeAxes.getOrPut(vertex.normalBone) {
                            chromeAxes(boneOrigin, eyeOrigin, eyeRight)
                        }
                    u = (right.dot(normal) + 1f) * vertex.scaleU
                    v = (up.dot(normal) + 1f) * vertex.scaleV
                }
            }
            val at = index * 8
            out[at] = point.x
            out[at + 1] = point.y
            out[at + 2] = point.z
            out[at + 3] = u
            out[at + 4] = v
            out[at + 5] = lit.x
            out[at + 6] = lit.y
            out[at + 7] = lit.z
        }
        return out
    }
}

private data class RenderModel(
    val path: String,
    val sequence: Int,
    val frame: Float,
    val elapsed: Float,
    val framerate: Float,
    val body: Int,
    val skin: Int,
    val origin: Vector3,
    val angles: Vector3,
    val controllers: List<Float>,
    val blending: List<Float>,
    val player: Boolean = false,
    val gaitSequence: Int = 0,
    val gaitYaw: Float = 0f,
    val gaitTorso: Float = 0f,
    val gaitDistance: Float = 0f,
    val gaitElapsed: Float = 0f,
    val viewmodel: Boolean = false,
    val previous: PreviousPose? = null,
    val holder: Int = 0,
    val startedAt: Double? = null,
    val animTime: Float = 0f,
    val events: Boolean = true,
    val alpha: Float = 1f,
)

private data class AnimationState(
    val sequence: Int,
    val startedAt: Double,
    val animTime: Float,
    val cycle: Float,
    val firedTo: Double,
)

private fun angleRight(angles: Vector3): Vector3 {
    val pitch = angles.x * Math.PI.toFloat() / 180f
    val yaw = angles.y * Math.PI.toFloat() / 180f
    val roll = angles.z * Math.PI.toFloat() / 180f
    val sp = kotlin.math.sin(pitch)
    val cp = kotlin.math.cos(pitch)
    val sy = kotlin.math.sin(yaw)
    val cy = kotlin.math.cos(yaw)
    val sr = kotlin.math.sin(roll)
    val cr = kotlin.math.cos(roll)
    return Vector3(-sr * sp * cy + cr * sy, -sr * sp * sy - cr * cy, -sr * cp)
}

private fun chromeAxes(
    bone: Vector3,
    eye: Vector3,
    eyeRight: Vector3,
): Pair<Vector3, Vector3> {
    val towards = Vector3(bone).sub(eye)
    if (towards.len2() > 0f) towards.nor()
    val up = Vector3(towards).crs(eyeRight)
    if (up.len2() > 0f) up.nor()
    val right = Vector3(towards).crs(up)
    if (right.len2() > 0f) right.nor()
    return right to up
}
