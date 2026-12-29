package io.github.nanamochi.gsdem.graphics.gl

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.BufferUtils
import com.badlogic.gdx.utils.Disposable

internal class Mesh(
    vertices: FloatArray,
    indices: IntArray,
    program: ShaderProgram,
    strideBytes: Int,
    attributes: List<Attribute>,
) : Disposable {
    private val vao: Int
    private val vbo: Int
    private val ibo: Int
    private val vertexFloats: Int
    private var disposed = false

    data class Attribute(
        val name: String,
        val components: Int,
        val offset: Int,
    )

    init {
        val gl = Gdx.gl30 ?: error("OpenGL 3.0 context is required")

        val arrays = IntArray(1)
        gl.glGenVertexArrays(1, arrays, 0)
        vao = arrays[0]
        vertexFloats = vertices.size

        val buffers = BufferUtils.newIntBuffer(2)
        gl.glGenBuffers(2, buffers)
        vbo = buffers.get(0)
        ibo = buffers.get(1)

        gl.glBindVertexArray(vao)
        gl.glBindBuffer(GL20.GL_ARRAY_BUFFER, vbo)

        val vertexBuffer = BufferUtils.newByteBuffer(vertices.size * 4)
        vertexBuffer.asFloatBuffer().put(vertices)

        gl.glBufferData(
            GL20.GL_ARRAY_BUFFER,
            vertices.size * 4,
            vertexBuffer,
            GL20.GL_STATIC_DRAW,
        )

        for ([name, components, offset] in attributes) {
            val location = program.getAttributeLocation(name)
            if (location < 0) continue
            gl.glEnableVertexAttribArray(location)
            gl.glVertexAttribPointer(
                location,
                components,
                GL20.GL_FLOAT,
                false,
                strideBytes,
                offset,
            )
        }

        gl.glBindBuffer(GL20.GL_ELEMENT_ARRAY_BUFFER, ibo)

        val indexBuffer = BufferUtils.newByteBuffer(indices.size * 4)
        indexBuffer.asIntBuffer().put(indices)

        gl.glBufferData(
            GL20.GL_ELEMENT_ARRAY_BUFFER,
            indices.size * 4,
            indexBuffer,
            GL20.GL_STATIC_DRAW,
        )
        gl.glBindVertexArray(0)
        gl.glBindBuffer(GL20.GL_ARRAY_BUFFER, 0)
        gl.glBindBuffer(GL20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun bind() {
        Gdx.gl30.glBindVertexArray(vao)
    }

    fun updateVertices(vertices: FloatArray) {
        require(vertices.size == vertexFloats) {
            "mesh expects $vertexFloats floats, got ${vertices.size}"
        }

        val gl = Gdx.gl30
        gl.glBindVertexArray(vao)
        gl.glBindBuffer(GL20.GL_ARRAY_BUFFER, vbo)

        val vertexBuffer = BufferUtils.newByteBuffer(vertices.size * 4)
        vertexBuffer.asFloatBuffer().put(vertices)
        vertexBuffer.position(0)

        gl.glBufferData(GL20.GL_ARRAY_BUFFER, vertices.size * 4, vertexBuffer, GL20.GL_DYNAMIC_DRAW)
        gl.glBindBuffer(GL20.GL_ARRAY_BUFFER, 0)
        gl.glBindVertexArray(0)
    }

    fun unbind() {
        Gdx.gl30.glBindVertexArray(0)
    }

    fun render(
        firstIndex: Int,
        count: Int,
    ) {
        Gdx.gl20.glDrawElements(
            GL20.GL_TRIANGLES,
            count,
            GL20.GL_UNSIGNED_INT,
            firstIndex * 4,
        )
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        val gl = Gdx.gl30
        val buffers = BufferUtils.newIntBuffer(2)
        buffers.put(vbo).put(ibo).flip()
        gl.glDeleteBuffers(2, buffers)
        gl.glDeleteVertexArrays(1, intArrayOf(vao), 0)
    }
}
