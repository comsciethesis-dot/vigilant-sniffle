package com.vedit.engine.render.gl

import android.opengl.GLES30
import com.vedit.engine.render.plan.EffectMemory

/**
 * Reused drawing buffers for effects (FX-01). Buffers are kept between frames and handed out again, so the
 * preview allocates nothing while it plays. The pool is capped by limits measured on the device: GPU buffers
 * live in the phone's RAM, so the total is [EffectMemory.budgetBytes] of physical RAM, and no side may exceed
 * the GPU's largest texture and renderbuffer. Asking for more fails with a readable [EffectMemoryException]
 * instead of running out of memory. Use on the GL thread only.
 */
internal class FramebufferPool(private val budgetBytes: Long) {
    private val free = ArrayList<RenderTexture>()
    private val all = ArrayList<RenderTexture>()

    private val maxSide: Int by lazy {
        val t = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, t, 0)
        val r = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_RENDERBUFFER_SIZE, r, 0)
        minOf(t[0], r[0]).takeIf { it > 0 } ?: t[0]
    }

    val allocatedBytes: Long get() = all.sumOf { EffectMemory.bytes(it.width, it.height) }

    /** A buffer of [width]×[height]; its content is undefined. Give it back with [release]. */
    fun acquire(width: Int, height: Int): RenderTexture {
        val i = free.indexOfFirst { it.width == width && it.height == height }
        if (i >= 0) return free.removeAt(i)
        if (width > maxSide || height > maxSide) {
            throw EffectMemoryException("Effects can't be drawn at ${width}×$height: this GPU's largest drawing buffer is ${maxSide}×$maxSide.")
        }
        // Free buffers of another size go first (the preview was resized, or export started).
        while (allocatedBytes + EffectMemory.bytes(width, height) > budgetBytes && free.isNotEmpty()) {
            val old = free.removeAt(0)
            all.remove(old)
            old.release()
        }
        if (allocatedBytes + EffectMemory.bytes(width, height) > budgetBytes) {
            throw EffectMemoryException(
                "Not enough memory for this many effects at ${width}×$height " +
                    "(limit ${budgetBytes / (1024 * 1024)} MB of graphics memory for effects on this device).",
            )
        }
        return RenderTexture(width, height).also { all += it }
    }

    fun release(buffer: RenderTexture) {
        if (buffer in all && buffer !in free) free += buffer
    }

    /** Frees every buffer (memory pressure, the app going to the background). */
    fun clear() {
        all.forEach { it.release() }
        all.clear()
        free.clear()
    }
}

/** Effects need more graphics memory than this device allows; the message says why. */
class EffectMemoryException(message: String) : RuntimeException(message)
