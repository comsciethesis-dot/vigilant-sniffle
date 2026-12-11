package com.vedit.engine.render.transitions

import android.opengl.GLES30
import com.vedit.core.model.transition.ActiveTransition
import com.vedit.core.model.transition.TransitionRegistry
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.RenderTexture
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Draws a transition (FX-08..FX-10) with [TransitionGlsl]: the outgoing and incoming clips' pictures, each drawn
 * alone into a buffer of the canvas size, become one picture at the transition's progress. Called from
 * [com.vedit.engine.render.Compositor.renderFrame] for preview and export alike. The program compiles on first use.
 * GL thread only.
 */
internal class TransitionRenderer {
    private var program = 0
    private var aPos = 0
    private val loc = HashMap<String, Int>()

    private fun ensure() {
        if (program != 0) return
        program = LayerProgram.link(TransitionGlsl.VERTEX, TransitionGlsl.FRAGMENT)
        aPos = GLES30.glGetAttribLocation(program, "aPos")
        for (n in listOf("uA", "uB", "uRes", "uAspect", "uP", "uKind", "uDir", "uSoft", "uStrength", "uSeed")) loc[n] = GLES30.glGetUniformLocation(program, n)
    }

    private fun u(name: String) = loc.getValue(name)

    /** Draws [t] from [from] to [to] into [output] (all the same size); [aspect] is the canvas width / height. */
    fun draw(t: ActiveTransition, from: RenderTexture, to: RenderTexture, output: RenderTexture, aspect: Float) {
        ensure()
        val tr = t.transition
        val def = tr.def ?: return
        val v = tr.settings()
        val (dx, dy) = TransitionGlsl.direction((v[TransitionRegistry.DIRECTION] ?: 0.0).toInt())
        output.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, from.texture)
        GLES30.glUniform1i(u("uA"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, to.texture)
        GLES30.glUniform1i(u("uB"), 1)
        GLES30.glUniform2f(u("uRes"), output.width.toFloat(), output.height.toFloat())
        GLES30.glUniform1f(u("uAspect"), aspect)
        GLES30.glUniform1f(u("uP"), t.progress.toFloat())
        GLES30.glUniform1i(u("uKind"), def.shader)
        GLES30.glUniform2f(u("uDir"), dx, dy)
        GLES30.glUniform1f(u("uSoft"), ((v[TransitionRegistry.SOFTNESS] ?: 0.0) / 100.0).toFloat())
        GLES30.glUniform1f(u("uStrength"), ((v[TransitionRegistry.STRENGTH] ?: 50.0) / 100.0).toFloat())
        GLES30.glUniform1i(u("uSeed"), tr.seed)
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(aPos)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun release() {
        if (program != 0) GLES30.glDeleteProgram(program)
        program = 0
        loc.clear()
    }

    private companion object {
        val QUAD: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)); position(0) }
    }
}
