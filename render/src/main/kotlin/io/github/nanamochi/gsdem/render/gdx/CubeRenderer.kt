package io.github.nanamochi.gsdem.render.gdx

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.PerspectiveCamera
import com.badlogic.gdx.graphics.VertexAttributes.Usage
import com.badlogic.gdx.graphics.g3d.Environment
import com.badlogic.gdx.graphics.g3d.Material
import com.badlogic.gdx.graphics.g3d.Model
import com.badlogic.gdx.graphics.g3d.ModelBatch
import com.badlogic.gdx.graphics.g3d.ModelInstance
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.utils.Disposable

class CubeRenderer : Disposable {
    private val modelBatch = ModelBatch()
    private val model: Model =
        ModelBuilder()
            .createBox(
                1f,
                1f,
                1f,
                Material(ColorAttribute.createDiffuse(Color(0.9f, 0.45f, 0.1f, 1f))),
                (Usage.Position or Usage.Normal).toLong(),
            )
    private val instance = ModelInstance(model)
    private val environment =
        Environment().apply {
            set(ColorAttribute(ColorAttribute.AmbientLight, 0.4f, 0.4f, 0.4f, 1f))
            add(DirectionalLight().set(0.8f, 0.8f, 0.8f, -0.5f, -1f, -0.8f))
        }
    private val camera =
        PerspectiveCamera(67f, Gdx.graphics.width.toFloat(), Gdx.graphics.height.toFloat()).apply {
            position.set(3f, 3f, 3f)
            lookAt(0f, 0f, 0f)
            near = 0.1f
            far = 1000f
            update()
        }
    private var angle = 0f

    fun render(delta: Float) {
        angle = (angle + delta * 45f) % 360f
        instance.transform.idt().rotate(Vector3.Y, angle)
        modelBatch.begin(camera)
        modelBatch.render(instance, environment)
        modelBatch.end()
    }

    fun resize(width: Int, height: Int) {
        camera.viewportWidth = width.toFloat()
        camera.viewportHeight = height.toFloat()
        camera.update()
    }

    override fun dispose() {
        modelBatch.dispose()
        model.dispose()
    }
}
