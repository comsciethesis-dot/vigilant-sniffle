package com.vedit.engine.render.decode

import android.content.ContentResolver
import android.graphics.ImageDecoder
import android.net.Uri
import android.opengl.GLES30
import android.opengl.GLUtils
import java.io.IOException

/** A photo uploaded as a texture: its size in pixels, upright. */
class PhotoTexture(val texture: Int, val width: Int, val height: Int, val bytes: Long)

/**
 * Photos as textures (VID-01, PRV-01). Each photo is decoded once, upright (EXIF rotation applied),
 * downsampled so it is no larger than [maxWidth]×[maxHeight] (the project resolution, never more:
 * the app heap is only 256 MB), uploaded, and the bitmap freed at once. Least recently used textures
 * are dropped beyond [maxBytes]. GL thread only.
 */
class PhotoTextures(private val resolver: ContentResolver, private val maxBytes: Long = 96L * 1024 * 1024) {
    private val cache = LinkedHashMap<String, PhotoTexture>(16, 0.75f, true)
    private var total = 0L

    fun get(mediaId: String, uri: Uri, maxWidth: Int, maxHeight: Int, maxTextureSize: Int): PhotoTexture {
        cache[mediaId]?.let { return it }
        val limitW = minOf(maxWidth, maxTextureSize)
        val limitH = minOf(maxHeight, maxTextureSize)
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1.0, limitW.toDouble() / w, limitH.toDouble() / h)
                if (scale < 1.0) decoder.setTargetSize(maxOf(1, (w * scale).toInt()), maxOf(1, (h * scale).toInt()))
            }
        } catch (e: Exception) {
            throw IOException("The photo could not be decoded: ${e.message ?: e.javaClass.simpleName}", e)
        }
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        val photo = PhotoTexture(tex[0], bitmap.width, bitmap.height, bitmap.width.toLong() * bitmap.height * 4)
        bitmap.recycle()
        cache[mediaId] = photo
        total += photo.bytes
        evict(maxBytes)
        return photo
    }

    /**
     * A colour clip's picture (PRJ-23): one pixel of [argb], uploaded through a bitmap exactly as a photo's pixels are,
     * so a colour clip and a photo of that colour draw the same. Cached under [key] like a photo.
     */
    fun solid(key: String, argb: Int): PhotoTexture {
        cache[key]?.let { return it }
        val bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(argb)
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        bitmap.recycle()
        val t = PhotoTexture(tex[0], 1, 1, 4)
        cache[key] = t
        total += t.bytes
        return t
    }

    /** Keeps only the textures in [keep]; used when memory runs low. */
    fun retainOnly(keep: Set<String>) {
        val drop = cache.keys.filter { it !in keep }
        drop.forEach { remove(it) }
    }

    fun clear() = cache.keys.toList().forEach { remove(it) }

    private fun evict(limit: Long) {
        val it = cache.entries.iterator()
        while (total > limit && cache.size > 1 && it.hasNext()) {
            val e = it.next()
            GLES30.glDeleteTextures(1, intArrayOf(e.value.texture), 0)
            total -= e.value.bytes
            it.remove()
        }
    }

    private fun remove(key: String) {
        val p = cache.remove(key) ?: return
        GLES30.glDeleteTextures(1, intArrayOf(p.texture), 0)
        total -= p.bytes
    }
}
