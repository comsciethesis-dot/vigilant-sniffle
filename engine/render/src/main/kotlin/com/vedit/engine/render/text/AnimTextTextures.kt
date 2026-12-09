package com.vedit.engine.render.text

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import com.vedit.core.model.text.anim.PieceUnit
import com.vedit.core.model.text.anim.TextPieces

/** A text's piece atlases on the GPU: [back] is 0 when the style draws nothing behind the letters. */
internal class PieceTextures(
    val front: Int,
    val back: Int,
    val width: Int,
    val height: Int,
    val slots: List<AtlasSlot?>,
    /** Texels per reference unit. */
    val scale: Float,
    val bytes: Long,
) {
    /** Slot [i] as atlas coordinates u0, v0, u1, v1 (row 0 of the bitmap is v = 0). */
    fun cell(i: Int): FloatArray? {
        val s = slots.getOrNull(i) ?: return null
        return floatArrayOf(s.x.toFloat() / width, s.y.toFloat() / height, (s.x + s.w).toFloat() / width, (s.y + s.h).toFloat() / height)
    }
}

/**
 * Piece atlases as textures on the GL thread (M3 Part D), one per text, piece unit and raster scale, least
 * recently used dropped beyond [maxBytes]. Bitmaps are freed as soon as they are uploaded.
 */
internal class AnimTextTextures(private val renderer: TextRenderer, private val maxBytes: Long = 48L * 1024 * 1024) {
    private data class Key(val spec: TextSpec, val unit: PieceUnit, val scale: Float)
    private val cache = LinkedHashMap<Key, PieceTextures>(16, 0.75f, true)
    private var total = 0L

    fun get(spec: TextSpec, pieces: TextPieces, scale: Float, maxSide: Int): PieceTextures {
        val key = Key(spec, pieces.unit, scale)
        cache[key]?.let { return it }
        val atlas = renderer.atlas(spec, pieces, scale, maxSide)
        val front = upload(atlas.front)
        val back = atlas.back?.let { upload(it) } ?: 0
        val bytes = atlas.width.toLong() * atlas.height * 4 * (if (back != 0) 2 else 1)
        val t = PieceTextures(front, back, atlas.width, atlas.height, atlas.slots, atlas.scale, bytes)
        atlas.recycle()
        cache[key] = t
        total += bytes
        val it = cache.entries.iterator()
        while (total > maxBytes && cache.size > 1 && it.hasNext()) {
            val e = it.next()
            if (e.key == key) continue
            delete(e.value)
            total -= e.value.bytes
            it.remove()
        }
        return t
    }

    private fun upload(bmp: Bitmap): Int {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return tex[0]
    }

    private fun delete(t: PieceTextures) {
        GLES30.glDeleteTextures(1, intArrayOf(t.front), 0)
        if (t.back != 0) GLES30.glDeleteTextures(1, intArrayOf(t.back), 0)
    }

    fun clear() {
        cache.values.forEach { delete(it) }
        cache.clear()
        total = 0
    }
}
