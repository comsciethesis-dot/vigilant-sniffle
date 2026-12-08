package com.vedit.engine.render.text

import android.opengl.GLES30
import android.opengl.GLUtils

/** A text bitmap uploaded as a texture. */
internal class TextTexture(val texture: Int, val width: Int, val height: Int, val bytes: Long)

/**
 * Text as textures on the GL thread (TXT-12): one per [TextSpec] and raster scale, least recently used
 * dropped beyond [maxBytes]. The bitmap is freed as soon as it is uploaded.
 */
internal class TextTextures(private val renderer: TextRenderer, private val maxBytes: Long = 48L * 1024 * 1024) {
    private data class Key(val spec: TextSpec, val scale: Float)
    private val cache = LinkedHashMap<Key, TextTexture>(16, 0.75f, true)
    private var total = 0L

    fun get(spec: TextSpec, scale: Float): TextTexture {
        val key = Key(spec, scale)
        cache[key]?.let { return it }
        val bmp = renderer.render(spec, scale)
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        val t = TextTexture(tex[0], bmp.width, bmp.height, bmp.width.toLong() * bmp.height * 4)
        bmp.recycle()
        cache[key] = t
        total += t.bytes
        val it = cache.entries.iterator()
        while (total > maxBytes && cache.size > 1 && it.hasNext()) {
            val e = it.next()
            if (e.key == key) continue
            GLES30.glDeleteTextures(1, intArrayOf(e.value.texture), 0)
            total -= e.value.bytes
            it.remove()
        }
        return t
    }

    fun clear() {
        cache.values.forEach { GLES30.glDeleteTextures(1, intArrayOf(it.texture), 0) }
        cache.clear()
        total = 0
    }
}
