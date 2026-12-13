package com.vedit.engine.render.effects

import android.opengl.GLES30
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.CubeLut
import com.vedit.core.model.effect.Particles
import com.vedit.engine.render.color.ColorRenderer
import com.vedit.engine.render.gl.FramebufferPool
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.RenderTexture
import com.vedit.engine.render.plan.ActiveEffect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** One compiled effect pass. */
private class FxProgram(fragment: String) {
    val program = LayerProgram.link(EffectGlsl.VERTEX, fragment)
    private fun loc(name: String) = GLES30.glGetUniformLocation(program, name)
    val aPos = GLES30.glGetAttribLocation(program, "aPos")
    val uSrc = loc("uSrc")
    val uOrig = loc("uOrig")
    val uMask = loc("uMask")
    val uRes = loc("uRes")
    val uAspect = loc("uAspect")
    val uP = loc("uP")
    val uStep = loc("uStep")
    val uSeed = loc("uSeed")
    val uEdge = loc("uEdge")
    val uDir = loc("uDir")
    val uPose = loc("uPose")
    val uPoseB = loc("uPoseB")
    val uPoseC = loc("uPoseC")
}

/**
 * Runs effects (FX-01): an effect's shader passes ([EffectPasses]) from an input buffer to an output buffer of
 * the same size, then its particles ([ParticleDrawer]) on top. Temporary buffers come from the shared
 * [FramebufferPool] and go back to it at once, so a chain holds at most two besides its input and output.
 * Programs compile on first use and are kept. The compositor calls this from [com.vedit.engine.render.Compositor.renderFrame]
 * for preview and export alike. GL thread only.
 */
internal class EffectRenderer(private val pool: FramebufferPool) {
    /** Colour tools (COL, VID-11) have their own shaders; [lutOf] reads an Adjust clip's LUT by id. */
    private val color = ColorRenderer()
    var lutOf: (String) -> CubeLut = { throw IllegalStateException("No LUT library is available.") }

    private val programs = HashMap<String, FxProgram>()
    private val particles = ParticleDrawer()
    private val particleData = Particles.buffer()

    private fun program(fragment: String) = programs.getOrPut(fragment) { FxProgram(fragment) }

    /**
     * Draws [fx] applied to [input] into [output]. [aspect] is the canvas width / height; [opaqueEdge] is true for
     * the whole canvas (a moved picture leaves black behind) and false for one layer (transparent, so the layers
     * below show). [mask] is the person matte of the layer a body effect (FX-15) is on, drawn like the layer; a body
     * effect without one is refused with the reason, and the caller reports it. [pose] is that layer's tracked body
     * points for a pose effect (FX-16; [com.vedit.engine.render.plan.PoseUniforms]), refused the same way when missing.
     */
    fun apply(fx: ActiveEffect, input: RenderTexture, output: RenderTexture, aspect: Float, opaqueEdge: Boolean, mask: RenderTexture? = null, pose: FloatArray? = null) {
        if (ColorDefs.isColorTool(fx.def.id)) return color.apply(fx, input, output, lutOf)
        if (fx.def.needsBody && mask == null) throw IllegalStateException(NO_MATTE)
        if (fx.def.needsPose && pose == null) throw IllegalStateException(NO_POSE)
        val passes = EffectPasses.of(fx.def.id)
        GLES30.glDisable(GLES30.GL_BLEND)
        if (passes.isEmpty()) copy(input, output)
        var src = input
        for ((i, pass) in passes.withIndex()) {
            val dst = if (i == passes.lastIndex) output else pool.acquire(input.width, input.height)
            draw(pass, fx, src, input, dst, aspect, opaqueEdge, mask, pose)
            if (src !== input) pool.release(src)
            src = dst
        }
        val kind = fx.def.particles ?: return
        val p = fx.drive.p
        val n = Particles.fill(kind, p[12].toDouble(), p[13].toDouble(), p[14].toDouble(), p[15].toDouble(), fx.seconds, fx.seed, aspect.toDouble(), particleData)
        output.bind()
        particles.draw(particleData, n, aspect)
    }

    private fun draw(pass: FxPass, fx: ActiveEffect, src: RenderTexture, orig: RenderTexture, dst: RenderTexture, aspect: Float, opaqueEdge: Boolean, mask: RenderTexture?, pose: FloatArray?) {
        val prog = when (pass) {
            is FxPass.Frag -> program(EffectGlsl.fragment(pass.body))
            is FxPass.Blur -> program(EffectGlsl.BLUR)
        }
        dst.bind()
        GLES30.glUseProgram(prog.program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, src.texture)
        GLES30.glUniform1i(prog.uSrc, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, orig.texture)
        GLES30.glUniform1i(prog.uOrig, 1)
        if (mask != null && prog.uMask >= 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mask.texture)
            GLES30.glUniform1i(prog.uMask, 2)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform2f(prog.uRes, dst.width.toFloat(), dst.height.toFloat())
        GLES30.glUniform1f(prog.uAspect, aspect)
        GLES30.glUniform1fv(prog.uP, 16, fx.drive.p, 0)
        GLES30.glUniform1i(prog.uStep, fx.drive.step)
        GLES30.glUniform1i(prog.uSeed, fx.seed)
        GLES30.glUniform4f(prog.uEdge, 0f, 0f, 0f, if (opaqueEdge) 1f else 0f)
        if (pose != null && prog.uPose >= 0) {
            val n = com.vedit.core.model.ai.PoseLandmarks.COUNT
            GLES30.glUniform3fv(prog.uPose, n, pose, 0)
            if (prog.uPoseB >= 0) GLES30.glUniform3fv(prog.uPoseB, n, pose, n * 3)
            if (prog.uPoseC >= 0) GLES30.glUniform3fv(prog.uPoseC, n, pose, n * 6)
        }
        if (pass is FxPass.Blur) {
            val step = pass.radius(fx.drive.p) / 12f
            if (pass.horizontal) GLES30.glUniform2f(prog.uDir, step / aspect, 0f) else GLES30.glUniform2f(prog.uDir, 0f, step)
        } else {
            GLES30.glUniform2f(prog.uDir, 0f, 0f)
        }
        GLES30.glEnableVertexAttribArray(prog.aPos)
        GLES30.glVertexAttribPointer(prog.aPos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(prog.aPos)
        if (mask != null && prog.uMask >= 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun copy(from: RenderTexture, to: RenderTexture) {
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, from.framebuffer)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, to.framebuffer)
        GLES30.glBlitFramebuffer(0, 0, from.width, from.height, 0, 0, to.width, to.height, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun clearCaches() = color.clearCaches()

    fun release() {
        color.release()
        programs.values.forEach { GLES30.glDeleteProgram(it.program) }
        programs.clear()
        particles.release()
    }

    companion object {
        /** Why a body effect drew nothing: its layer has no person matte. */
        const val NO_MATTE = "Body effects need the person found first: apply them from the video clip's Style › Body effects."

        /** Why a pose effect drew nothing: its layer has no tracked pose. */
        const val NO_POSE = "Pose effects need the person's arms and legs tracked first: apply them from the video clip's Style › Body effects."

        private val QUAD: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)); position(0) }
    }
}
