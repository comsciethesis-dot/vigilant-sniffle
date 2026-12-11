package com.vedit.engine.render.color

import android.opengl.GLES30
import android.util.Half
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.ColorGrade
import com.vedit.core.model.color.ColorMath
import com.vedit.core.model.color.CubeLut
import com.vedit.core.model.color.ToneCurve
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.RenderTexture
import com.vedit.engine.render.plan.ActiveEffect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.max

/**
 * Draws the colour tools (COL-01..COL-06, VID-11) inside `Compositor.renderFrame`, for preview, export and tiles alike:
 * Adjust ([ColorGlsl.GRADE], with a 256×4 curve texture and the clip's LUT as a 3D texture) and Chroma key
 * ([ColorGlsl.CHROMA]). LUT textures are cached by id. GL thread only.
 */
internal class ColorRenderer {
    private var grade = 0
    private var chroma = 0
    private var curveTex = 0
    private var curveKey: String? = null
    private val luts = LinkedHashMap<String, LutTexture>()

    private class LutTexture(val texture: Int, val lut: CubeLut)

    /** Draws colour tool [fx] from [input] into [output]. [lutOf] reads a LUT by id; a missing or bad LUT throws with the reason. */
    fun apply(fx: ActiveEffect, input: RenderTexture, output: RenderTexture, lutOf: (String) -> CubeLut) {
        GLES30.glDisable(GLES30.GL_BLEND)
        if (ColorDefs.isChroma(fx.def.id)) drawChroma(fx, input, output) else drawGrade(fx, input, output, lutOf)
    }

    private fun drawChroma(fx: ActiveEffect, input: RenderTexture, output: RenderTexture) {
        if (chroma == 0) chroma = LayerProgram.link(ColorGlsl.VERTEX, ColorGlsl.CHROMA)
        val v = fx.values
        output.bind()
        GLES30.glUseProgram(chroma)
        bindSource(chroma, input)
        GLES30.glUniform3f(loc(chroma, "uKey"), (v["${ColorDefs.KEY_COLOUR}.r"] ?: 0.0).toFloat(), (v["${ColorDefs.KEY_COLOUR}.g"] ?: 1.0).toFloat(), (v["${ColorDefs.KEY_COLOUR}.b"] ?: 0.0).toFloat())
        GLES30.glUniform3f(loc(chroma, "uK"), ((v[ColorDefs.KEY_INTENSITY] ?: 40.0) / 100).toFloat(), ((v[ColorDefs.KEY_EDGE] ?: 20.0) / 100).toFloat(), ((v[ColorDefs.KEY_SPILL] ?: 50.0) / 100).toFloat())
        quad(chroma)
    }

    private fun drawGrade(fx: ActiveEffect, input: RenderTexture, output: RenderTexture, lutOf: (String) -> CubeLut) {
        if (grade == 0) grade = LayerProgram.link(ColorGlsl.VERTEX, ColorGlsl.GRADE)
        val g = ColorGrade.of(fx.values)
        val lut = fx.lutId?.takeIf { g.lutAmount > 0 }?.let { lutTexture(it, lutOf) }
        output.bind()
        GLES30.glUseProgram(grade)
        bindSource(grade, input)
        val b = doubleArrayOf(g.exposure, g.brightness, g.contrast, g.saturation, g.temperature, g.tint, g.highlights, g.shadows, g.whites, g.blacks).toFloats()
        GLES30.glUniform1fv(loc(grade, "uB"), 10, b, 0)
        GLES30.glUniform1fv(loc(grade, "uHue"), 8, g.hue.toFloats(), 0)
        GLES30.glUniform1fv(loc(grade, "uSat"), 8, g.sat.toFloats(), 0)
        GLES30.glUniform1fv(loc(grade, "uLight"), 8, g.light.toFloats(), 0)
        // The wheels per channel, worked out exactly as ColorMath does.
        val lt = ColorMath.wheelTint(g.wheelX[0], g.wheelY[0])
        val gm = ColorMath.wheelTint(g.wheelX[1], g.wheelY[1])
        val gn = ColorMath.wheelTint(g.wheelX[2], g.wheelY[2])
        val lift = FloatArray(3) { (0.25 * g.wheelLuma[0] + 0.25 * lt[it]).toFloat() }
        val gain = FloatArray(3) { (1 + 0.5 * g.wheelLuma[2] + 0.5 * gn[it]).toFloat() }
        val gamma = FloatArray(3) { max(0.2, 1 + 0.5 * g.wheelLuma[1] + 0.5 * gm[it]).toFloat() }
        GLES30.glUniform3fv(loc(grade, "uLift"), 1, lift, 0)
        GLES30.glUniform3fv(loc(grade, "uGain"), 1, gain, 0)
        GLES30.glUniform3fv(loc(grade, "uGamma"), 1, gamma, 0)
        val curves = g.usesCurves
        GLES30.glUniform4f(loc(grade, "uUse"), g.usesLinear.f, g.usesHsl.f, g.usesWheels.f, curves.f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTexture(g, curves))
        GLES30.glUniform1i(loc(grade, "uCurves"), 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut?.texture ?: 0)
        GLES30.glUniform1i(loc(grade, "uLut"), 2)
        if (lut != null) {
            val l = lut.lut
            GLES30.glUniform3f(loc(grade, "uLutOn"), 1f, g.lutAmount.toFloat(), l.size.toFloat())
            GLES30.glUniform3f(loc(grade, "uLutMin"), l.domainMin[0].toFloat(), l.domainMin[1].toFloat(), l.domainMin[2].toFloat())
            GLES30.glUniform3f(loc(grade, "uLutMax"), l.domainMax[0].toFloat(), l.domainMax[1].toFloat(), l.domainMax[2].toFloat())
        } else {
            GLES30.glUniform3f(loc(grade, "uLutOn"), 0f, 0f, 2f)
            GLES30.glUniform3f(loc(grade, "uLutMin"), 0f, 0f, 0f)
            GLES30.glUniform3f(loc(grade, "uLutMax"), 1f, 1f, 1f)
        }
        quad(grade)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    /** The curve tables in a 256×4 RGBA texture, uploaded again only when the curves change. */
    private fun curveTexture(g: ColorGrade, used: Boolean): Int {
        if (curveTex == 0) {
            val t = IntArray(1)
            GLES30.glGenTextures(1, t, 0)
            curveTex = t[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, ToneCurve.SIZE, 4, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        }
        if (!used) return curveTex
        val bytes = ToneCurve.textureBytes(g)
        val key = bytes.contentHashCode().toString() + ":" + bytes.size
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTex)
        if (key != curveKey) {
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, ToneCurve.SIZE, 4, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(bytes.size).put(bytes).position(0))
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
            curveKey = key
        }
        return curveTex
    }

    /** The LUT [id] as a half-float 3D texture (trilinear), cached; a few at most stay on the GPU. */
    private fun lutTexture(id: String, lutOf: (String) -> CubeLut): LutTexture {
        luts[id]?.let { return it }
        val lut = lutOf(id)
        val n = lut.size
        // RGBA, not RGB: three-channel half-float uploads were read with the wrong texel stride on the CI emulator
        // (colours rotated by the LUT; DECISIONS.md 2026-12-11), and four channels are what GPUs store anyway.
        val halves: ShortBuffer = ByteBuffer.allocateDirect(lut.data.size / 3 * 4 * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        val one = Half.toHalf(1f)
        for (i in 0 until lut.data.size / 3) {
            for (c in 0..2) halves.put(Half.toHalf(lut.data[i * 3 + c]))
            halves.put(one)
        }
        halves.position(0)
        val t = IntArray(1)
        GLES30.glGenTextures(1, t, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, t[0])
        for (p in intArrayOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, p, GLES30.GL_LINEAR)
        for (p in intArrayOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_TEXTURE_WRAP_R)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, p, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F, n, n, n, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, halves)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        val err = GLES30.glGetError()
        if (err != GLES30.GL_NO_ERROR) {
            GLES30.glDeleteTextures(1, t, 0)
            throw IllegalStateException("The GPU refused the LUT \"${lut.title.ifEmpty { id }}\" (size $n, GL error 0x${err.toString(16)}).")
        }
        while (luts.size >= MAX_CACHED) luts.remove(luts.keys.first())?.let { GLES30.glDeleteTextures(1, intArrayOf(it.texture), 0) }
        return LutTexture(t[0], lut).also { luts[id] = it }
    }

    private fun bindSource(program: Int, input: RenderTexture) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, input.texture)
        GLES30.glUniform1i(loc(program, "uSrc"), 0)
    }

    private fun quad(program: Int) {
        val aPos = GLES30.glGetAttribLocation(program, "aPos")
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(aPos)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun loc(program: Int, name: String) = GLES30.glGetUniformLocation(program, name)

    /** Frees cached LUT textures (memory pressure, DEV-05); they are uploaded again when needed. */
    fun clearCaches() {
        for (l in luts.values) GLES30.glDeleteTextures(1, intArrayOf(l.texture), 0)
        luts.clear()
    }

    fun release() {
        clearCaches()
        if (curveTex != 0) GLES30.glDeleteTextures(1, intArrayOf(curveTex), 0)
        if (grade != 0) GLES30.glDeleteProgram(grade)
        if (chroma != 0) GLES30.glDeleteProgram(chroma)
        curveTex = 0; grade = 0; chroma = 0; curveKey = null
    }

    private companion object {
        const val MAX_CACHED = 4
        val QUAD: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)); position(0) }
        val Boolean.f: Float get() = if (this) 1f else 0f
        fun DoubleArray.toFloats(): FloatArray = FloatArray(size) { this[it].toFloat() }
    }
}
