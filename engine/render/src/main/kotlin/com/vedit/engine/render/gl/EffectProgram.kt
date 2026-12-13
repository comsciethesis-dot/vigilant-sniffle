package com.vedit.engine.render.gl

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Per-piece effects for [EffectProgram.draw]; the defaults draw the atlas rectangle unchanged. */
internal data class PieceEffects(
    val opacity: Float = 1f,
    /** Blur radius in atlas texels. */
    val blur: Float = 0f,
    /** Visible part in the quad's unit coordinates: x0, y0, x1, y1. */
    val mask: FloatArray = OPEN_MASK,
    val softX: Float = 0f,
    val softY: Float = 0f,
    val blindsCount: Int = 0,
    val blindsAmount: Float = 1f,
    val blindsVertical: Boolean = false,
    val blindsScale: Float = 1f,
    val blindsOffset: Float = 0f,
    val mul: Float = 1f,
    val whiten: Float = 0f,
    /** ARGB to recolour the picture with, or null. */
    val recolor: Int? = null,
    /** TXT-13: wavy rows (amplitude and wavelength in atlas texels, phase in turns). */
    val wave: Float = 0f,
    val wavePhase: Float = 0f,
    val waveLength: Float = 1f,
    /** TXT-13: glitch slices (largest shift and slice height in atlas texels; the step picks the slices). */
    val glitch: Float = 0f,
    val glitchStep: Float = 0f,
    val glitchBand: Float = 1f,
    /** TXT-13: RGB split and pixel block size, in atlas texels. */
    val split: Float = 0f,
    val pixel: Float = 0f,
    /** TXT-13: tint amount 0..1 towards the pure colour of [hue] (degrees). */
    val tint: Float = 0f,
    val hue: Float = 0f,
) {
    companion object {
        val OPEN_MASK = floatArrayOf(-1e6f, -1e6f, 1e6f, 1e6f)
    }
}

/**
 * Draws one quad with per-piece effects ([EffectShaders]): a rectangle of an atlas texture, or a solid
 * rounded rectangle. [posMatrix] is a column-major 4×4 matrix from the quad's unit square (x right, y down)
 * to clip space; its w row may hold perspective. Must be used on the GL thread that created it.
 */
internal class EffectProgram {
    private val program: Int = LayerProgram.link(EffectShaders.VERTEX, EffectShaders.FRAGMENT)
    private val aPos = GLES30.glGetAttribLocation(program, "aPos")
    private val uPosMatrix = loc("uPosMatrix")
    private val uTex = loc("uTex")
    private val uCell = loc("uCell")
    private val uTexel = loc("uTexel")
    private val uBlur = loc("uBlur")
    private val uMask = loc("uMask")
    private val uSoft = loc("uSoft")
    private val uBlinds = loc("uBlinds")
    private val uBlindsMap = loc("uBlindsMap")
    private val uOpacity = loc("uOpacity")
    private val uMul = loc("uMul")
    private val uWhiten = loc("uWhiten")
    private val uRecolor = loc("uRecolor")
    private val uSolid = loc("uSolid")
    private val uRadius = loc("uRadius")
    private val uWave = loc("uWave")
    private val uGlitch = loc("uGlitch")
    private val uSplitPixel = loc("uSplitPixel")
    private val uTint = loc("uTint")

    private fun loc(name: String) = GLES30.glGetUniformLocation(program, name)

    /**
     * Draws the atlas rectangle [cell] (u0, v0, u1, v1) of [texture] ([atlasWidth]×[atlasHeight] texels)
     * with [fx].
     */
    fun drawAtlas(texture: Int, atlasWidth: Int, atlasHeight: Int, cell: FloatArray, posMatrix: FloatArray, fx: PieceEffects) {
        begin(posMatrix, fx)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glUniform4f(uCell, cell[0], cell[1], cell[2], cell[3])
        GLES30.glUniform2f(uTexel, 1f / atlasWidth, 1f / atlasHeight)
        GLES30.glUniform4f(uSolid, 0f, 0f, 0f, 0f)
        quad()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    /** A solid rounded rectangle of [argb] over the whole quad, corners [radiusX]×[radiusY] (unit coordinates). */
    fun drawSolid(argb: Int, radiusX: Float, radiusY: Float, posMatrix: FloatArray, fx: PieceEffects) {
        begin(posMatrix, fx.copy(blur = 0f, recolor = null, wave = 0f, glitch = 0f, split = 0f, pixel = 0f, tint = 0f))
        GLES30.glUniform4f(uSolid, ((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f, ((argb ushr 24) and 0xFF) / 255f)
        GLES30.glUniform2f(uRadius, radiusX, radiusY)
        quad()
    }

    private fun begin(posMatrix: FloatArray, fx: PieceEffects) {
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uPosMatrix, 1, false, posMatrix, 0)
        GLES30.glUniform1f(uBlur, fx.blur)
        GLES30.glUniform4f(uMask, fx.mask[0], fx.mask[1], fx.mask[2], fx.mask[3])
        GLES30.glUniform2f(uSoft, fx.softX, fx.softY)
        GLES30.glUniform4f(uBlinds, fx.blindsCount.toFloat(), fx.blindsAmount, if (fx.blindsVertical) 1f else 0f, if (fx.blindsCount > 0) 1f else 0f)
        GLES30.glUniform2f(uBlindsMap, fx.blindsScale, fx.blindsOffset)
        GLES30.glUniform1f(uOpacity, fx.opacity)
        GLES30.glUniform1f(uMul, fx.mul)
        GLES30.glUniform1f(uWhiten, fx.whiten)
        GLES30.glUniform4f(uWave, fx.wave, fx.wavePhase, maxOf(fx.waveLength, 1f), if (fx.wave != 0f) 1f else 0f)
        GLES30.glUniform4f(uGlitch, fx.glitch, fx.glitchStep, maxOf(fx.glitchBand, 1f), if (fx.glitch > 0f) 1f else 0f)
        GLES30.glUniform2f(uSplitPixel, fx.split, fx.pixel)
        GLES30.glUniform2f(uTint, fx.tint, fx.hue)
        val c = fx.recolor
        if (c == null) GLES30.glUniform4f(uRecolor, 0f, 0f, 0f, 0f)
        else GLES30.glUniform4f(uRecolor, ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, 1f)
    }

    private fun quad() {
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(aPos)
    }

    fun release() = GLES30.glDeleteProgram(program)

    private companion object {
        val QUAD: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)); position(0) }
    }
}
