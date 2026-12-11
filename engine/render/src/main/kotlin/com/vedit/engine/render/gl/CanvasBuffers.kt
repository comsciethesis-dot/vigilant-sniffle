package com.vedit.engine.render.gl

import android.opengl.GLES30

/** An RGBA8 texture with its framebuffer, drawn into and then read as a texture. */
internal class RenderTexture(val width: Int, val height: Int) {
    val texture: Int
    val framebuffer: Int

    init {
        val t = IntArray(1)
        GLES30.glGenTextures(1, t, 0)
        texture = t[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        val f = IntArray(1)
        GLES30.glGenFramebuffers(1, f, 0)
        framebuffer = f[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            release()
            throw IllegalStateException("The GPU refused a ${width}×$height drawing buffer (status 0x${status.toString(16)}).")
        }
    }

    /** Makes this the drawing target, with a viewport covering it. */
    fun bind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, width, height)
    }

    fun release() {
        GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
    }
}

/**
 * The offscreen canvas the compositor draws a frame into (two buffers, so a blend mode can read what
 * is below while drawing), and the small buffers of the background blur (VID-06). Sized to the frame
 * being drawn: the preview's canvas rectangle, or the export size. Recreated when that size changes.
 */
internal class CanvasBuffers {
    private var a: RenderTexture? = null
    private var b: RenderTexture? = null
    private var blurA: RenderTexture? = null
    private var blurB: RenderTexture? = null
    private var layerBuffer: RenderTexture? = null

    /** The buffer the canvas currently is. */
    lateinit var current: RenderTexture
        private set
    /** The other canvas buffer: an effect on the whole canvas draws into it, then [swap] makes it the canvas. */
    lateinit var spare: RenderTexture
        private set

    fun swap() {
        val c = current
        current = spare
        spare = c
    }

    fun prepare(width: Int, height: Int) {
        val now = a
        if (now == null || now.width != width || now.height != height) {
            release()
            a = RenderTexture(width, height)
            b = RenderTexture(width, height)
            val bw = maxOf(1, width / BLUR_DIVISOR)
            val bh = maxOf(1, height / BLUR_DIVISOR)
            blurA = RenderTexture(bw, bh)
            blurB = RenderTexture(bw, bh)
        }
        current = a!!
        spare = b!!
    }

    /**
     * For a blend mode: copies the canvas into the spare buffer and makes that the drawing target, while
     * the old one is returned to be read as the backdrop. After drawing, the spare is the canvas.
     */
    fun beginReadBack(): RenderTexture {
        val from = current
        val to = spare
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, from.framebuffer)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, to.framebuffer)
        GLES30.glBlitFramebuffer(0, 0, from.width, from.height, 0, 0, to.width, to.height, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
        current = to
        spare = from
        current.bind()
        return from
    }

    val blurBuffers: Pair<RenderTexture, RenderTexture> get() = blurA!! to blurB!!

    /**
     * A canvas-sized buffer to draw one layer in before it is composited (animated text, M3 Part D), so
     * its own pieces overlap correctly and the layer's opacity and blend mode apply to it as a whole.
     */
    val layer: RenderTexture
        get() {
            val c = current
            val l = layerBuffer
            if (l != null && l.width == c.width && l.height == c.height) return l
            l?.release()
            return RenderTexture(c.width, c.height).also { layerBuffer = it }
        }

    fun release() {
        listOfNotNull(a, b, blurA, blurB, layerBuffer).forEach { it.release() }
        a = null; b = null; blurA = null; blurB = null; layerBuffer = null
    }

    companion object {
        /** The blur works on a frame this many times smaller in each direction. */
        const val BLUR_DIVISOR = 8
        /** Horizontal + vertical passes at the small size. */
        const val BLUR_ITERATIONS = 3
    }
}
