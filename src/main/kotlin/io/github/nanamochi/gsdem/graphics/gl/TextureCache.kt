package io.github.nanamochi.gsdem.graphics.gl

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.utils.Disposable

internal class TextureCache : Disposable {
    private val textures = LinkedHashMap<String, Texture>()
    private var disposed = false

    fun get(
        key: String,
        image: TextureImage,
        mipmaps: Boolean,
        wrap: Texture.TextureWrap,
    ): Texture {
        textures[key]?.let {
            return it
        }

        val pixmap = Pixmap(image.width, image.height, Pixmap.Format.RGBA8888)
        val buffer = pixmap.pixels
        buffer.clear()
        buffer.put(image.pixels)
        buffer.flip()

        val texture = Texture(pixmap, mipmaps)
        pixmap.dispose()
        texture.setFilter(
            if (mipmaps) Texture.TextureFilter.MipMapLinearLinear else Texture.TextureFilter.Linear,
            Texture.TextureFilter.Linear,
        )
        texture.setWrap(wrap, wrap)
        textures[key] = texture

        return texture
    }

    override fun dispose() {
        if (disposed) return
        disposed = true

        textures.values.forEach { it.dispose() }
        textures.clear()
    }
}

internal data class TextureImage(
    val key: String,
    val width: Int,
    val height: Int,
    val pixels: ByteArray,
)
