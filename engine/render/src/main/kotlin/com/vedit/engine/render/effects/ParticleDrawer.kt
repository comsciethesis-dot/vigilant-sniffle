package com.vedit.engine.render.effects

import android.opengl.GLES30
import com.vedit.core.model.effect.Particles
import com.vedit.engine.render.gl.LayerProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the shared particle system (FX-06) from [Particles.fill]'s output: one quad per particle, its shape
 * drawn in the fragment shader. Blending adds each particle's colour weighted by the alpha already in the
 * buffer and leaves alpha alone, so on the whole canvas particles simply cover the picture, and on one layer
 * they show only where that layer is. GL thread only; the program compiles on first use.
 */
internal class ParticleDrawer {
    private var program = 0
    private var aPos = 0
    private var aLocal = 0
    private var aColour = 0
    private var aShape = 0
    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(Particles.MAX * 6 * FLOATS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val scratch = FloatArray(Particles.MAX * 6 * FLOATS)

    /** Draws [count] particles of [data] on the bound framebuffer, for a canvas of [aspect] (width / height). */
    fun draw(data: FloatArray, count: Int, aspect: Float) {
        if (count <= 0) return
        if (program == 0) {
            program = LayerProgram.link(VERTEX, FRAGMENT)
            aPos = GLES30.glGetAttribLocation(program, "aPos")
            aLocal = GLES30.glGetAttribLocation(program, "aLocal")
            aColour = GLES30.glGetAttribLocation(program, "aColour")
            aShape = GLES30.glGetAttribLocation(program, "aShape")
        }
        var w = 0
        for (i in 0 until count) {
            val o = i * Particles.STRIDE
            val x = data[o]; val y = data[o + 1]
            val hw = data[o + 2] / 2; val hh = data[o + 3] / 2
            val c = cos(data[o + 4]); val s = sin(data[o + 4])
            for ((lx, ly) in CORNERS) {
                // Rotate in canvas heights (clockwise, y down), then to clip space.
                val dx = lx * hw * c - ly * hh * s
                val dy = lx * hw * s + ly * hh * c
                val cx = x + dx / aspect
                val cy = y + dy
                scratch[w++] = cx * 2 - 1; scratch[w++] = 1 - cy * 2
                scratch[w++] = lx; scratch[w++] = ly
                scratch[w++] = data[o + 5]; scratch[w++] = data[o + 6]; scratch[w++] = data[o + 7]; scratch[w++] = data[o + 8]
                scratch[w++] = data[o + 9]
            }
        }
        vertices.clear()
        vertices.put(scratch, 0, w)
        GLES30.glUseProgram(program)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFuncSeparate(GLES30.GL_DST_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ZERO, GLES30.GL_ONE)
        attrib(aPos, 2, 0)
        attrib(aLocal, 2, 2)
        attrib(aColour, 4, 4)
        attrib(aShape, 1, 8)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count * 6)
        listOf(aPos, aLocal, aColour, aShape).forEach { GLES30.glDisableVertexAttribArray(it) }
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun attrib(index: Int, size: Int, offset: Int) {
        vertices.position(offset)
        GLES30.glEnableVertexAttribArray(index)
        GLES30.glVertexAttribPointer(index, size, GLES30.GL_FLOAT, false, FLOATS * 4, vertices)
    }

    fun release() {
        if (program != 0) GLES30.glDeleteProgram(program)
        program = 0
    }

    companion object {
        private const val FLOATS = 9
        /** Two triangles per quad, in the particle's own -1..1 coordinates. */
        private val CORNERS = listOf(-1f to -1f, 1f to -1f, -1f to 1f, -1f to 1f, 1f to -1f, 1f to 1f)

        const val VERTEX = """#version 300 es
in vec2 aPos;
in vec2 aLocal;
in vec4 aColour;
in float aShape;
out vec2 vLocal;
out vec4 vColour;
flat out int vShape;
void main() {
    vLocal = aLocal;
    vColour = aColour;
    vShape = int(aShape + 0.5);
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

        /** Shapes in [Particles.Shape] order: soft dot, rectangle, streak, star, dot. Premultiplied output. */
        const val FRAGMENT = """#version 300 es
precision highp float;
in vec2 vLocal;
in vec4 vColour;
flat in int vShape;
out vec4 outColor;
void main() {
    vec2 q = vLocal;
    float r = length(q);
    float a;
    if (vShape == 0) a = smoothstep(1.0, 0.25, r);
    else if (vShape == 1) a = 1.0 - smoothstep(0.85, 1.0, max(abs(q.x), abs(q.y)));
    else if (vShape == 2) a = (1.0 - smoothstep(0.3, 1.0, abs(q.x))) * (1.0 - abs(q.y)) * (q.y > 0.0 ? 1.0 : 0.6);
    else if (vShape == 3) a = clamp(max(exp(-abs(q.x) * 14.0) * (1.0 - abs(q.y)), exp(-abs(q.y) * 14.0) * (1.0 - abs(q.x))) + exp(-r * r * 30.0), 0.0, 1.0);
    else a = smoothstep(1.0, 0.55, r);
    a *= vColour.a;
    outColor = vec4(vColour.rgb * a, a);
}
"""
    }
}
