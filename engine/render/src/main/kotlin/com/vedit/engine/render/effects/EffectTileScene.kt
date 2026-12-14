package com.vedit.engine.render.effects

import android.opengl.GLES30
import com.vedit.core.model.effect.DriveInput
import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.transition.ActiveTransition
import com.vedit.core.model.transition.PlacedTransition
import com.vedit.core.model.transition.Transition
import com.vedit.core.model.transition.TransitionDef
import com.vedit.core.model.effect.EffectTarget
import com.vedit.engine.render.gl.FramebufferPool
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.RenderTexture
import com.vedit.engine.render.plan.ActiveEffect
import com.vedit.engine.render.transitions.TransitionRenderer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Effect tile previews (FX-03, UI-07): a built-in sample scene drawn here by a shader (an evening sky, a sun,
 * hills, a few coloured shapes and a soft figure; no images, nothing downloaded), with the effect applied by
 * the same [EffectRenderer] as Compositor.renderFrame. The scene moves gently, so even still effects show on a
 * moving picture. Used on the tile renderer's own GL thread ([com.vedit.engine.render.text.AnimTilePreviews]).
 */
internal class EffectTileScene(width: Int, height: Int) {
    private val pool = FramebufferPool(Long.MAX_VALUE)
    private val effects = EffectRenderer(pool)
    private val scene = RenderTexture(width, height)
    val target = RenderTexture(width, height)
    private val program = LayerProgram.link(EffectGlsl.VERTEX, SCENE)
    private val aPos = GLES30.glGetAttribLocation(program, "aPos")
    private val uTime = GLES30.glGetUniformLocation(program, "uTime")
    private val uAspect = GLES30.glGetUniformLocation(program, "uAspect")
    private val aspect = width.toFloat() / height

    /** FX-15: the sample figure's matte, so body effect tiles show them on the figure. */
    private val figure = RenderTexture(width, height)
    private val figureProgram = LayerProgram.link(EffectGlsl.VERTEX, FIGURE)
    private val samplePose = FloatArray(3 * com.vedit.engine.render.plan.PoseUniforms.FLOATS)
    private val transitions = TransitionRenderer()
    private val second = RenderTexture(width, height)

    /**
     * Draws transition [def] (default settings, linear) at time fraction [x] into [target]: from the sample scene to
     * the same scene through Neon Edges, so the two pictures differ clearly.
     */
    fun drawTransition(def: TransitionDef, x: Double, timeUs: Long) {
        drawScene(timeUs)
        val neon = EffectRegistry.byId(SECOND_LOOK)!!
        val drive = neon.drive(DriveInput(neon, neon.defaults, timeUs, 2_400_000, 1, aspect.toDouble()))
        effects.apply(ActiveEffect("tile", "tile", 0, neon, drive, EffectTarget.ALL_BELOW, null, 1, timeUs / 1_000_000.0), scene, second, aspect, opaqueEdge = true)
        val a = Clip("a", "a", ClipKind.IMAGE, 0, 2_000_000)
        val b = Clip("b", "b", ClipKind.IMAGE, 2_000_000, 4_000_000)
        val tr = Transition("a", "b", def.id, 1_000_000, Easing.LINEAR, def.defaults)
        transitions.draw(ActiveTransition(PlacedTransition(tr, a, b), x, x), scene, second, target, aspect)
        target.bind()
    }

    private fun drawScene(timeUs: Long) {
        scene.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(program)
        GLES30.glUniform1f(uTime, timeUs / 1_000_000f)
        GLES30.glUniform1f(uAspect, aspect)
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(aPos)
    }

    /** Draws [def] with its default settings at [timeUs] of a [durationUs] effect clip into [target]. */
    fun draw(def: EffectDef, timeUs: Long, durationUs: Long, seed: Int) {
        scene.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(program)
        GLES30.glUniform1f(uTime, timeUs / 1_000_000f)
        GLES30.glUniform1f(uAspect, aspect)
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(aPos)
        val drive = def.drive(DriveInput(def, def.defaults, timeUs, durationUs, seed, aspect.toDouble()))
        val fx = ActiveEffect("tile", "tile", 0, def, drive, EffectTarget.ALL_BELOW, null, seed, timeUs / 1_000_000.0)
        val mask = if (def.needsBody) figure.also { drawFigure(it, timeUs) } else null
        // FX-16: pose tiles follow a sample person waving and stepping.
        val pose = if (def.needsPose) samplePose.also { com.vedit.engine.render.plan.PoseUniforms.sample(timeUs / 1e6, aspect, it) } else null
        effects.apply(fx, scene, target, aspect, opaqueEdge = true, mask = mask, pose = pose)
        target.bind()
    }

    private fun drawFigure(into: RenderTexture, timeUs: Long) {
        into.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(figureProgram)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(figureProgram, "uTime"), timeUs / 1_000_000f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(figureProgram, "uAspect"), aspect)
        val pos = GLES30.glGetAttribLocation(figureProgram, "aPos")
        GLES30.glEnableVertexAttribArray(pos)
        GLES30.glVertexAttribPointer(pos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(pos)
    }

    fun release() {
        figure.release()
        GLES30.glDeleteProgram(figureProgram)
        transitions.release()
        second.release()
        effects.release()
        pool.clear()
        scene.release()
        target.release()
        GLES30.glDeleteProgram(program)
    }

    companion object {
        /** The incoming picture of transition tiles: the scene through this effect. */
        private const val SECOND_LOOK = "neon_edges"
        private val QUAD: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)); position(0) }

        /** The matte of the scene's figure (FX-15 tiles): the same head and shoulders as [SCENE], premultiplied white. */
        const val FIGURE = """#version 300 es
precision highp float;
uniform float uTime;
uniform float uAspect;
in vec2 vUv;
out vec4 outColor;
void main() {
    vec2 c = vec2(vUv.x, 1.0 - vUv.y);
    vec2 p = vec2(c.x * uAspect, c.y);
    vec2 f = p - vec2(uAspect * 0.42 + 0.02 * sin(uTime * 1.7), 0.0);
    float head = length(f - vec2(0.0, 0.5)) - 0.085;
    float body = length((f - vec2(0.0, 0.83)) / vec2(1.0, 1.25)) - 0.2;
    float a = max(smoothstep(0.012, -0.004, head), smoothstep(0.012, -0.004, body) * step(0.585, f.y));
    outColor = vec4(a);
}
"""

        /** The sample scene, in canvas coordinates (y down) and canvas heights. */
        const val SCENE = """#version 300 es
precision highp float;
uniform float uTime;
uniform float uAspect;
in vec2 vUv;
out vec4 outColor;
float box(vec2 p, vec2 c, vec2 h, float r) { vec2 q = abs(p - c) - h + r; return length(max(q, 0.0)) - r; }
void main() {
    vec2 c = vec2(vUv.x, 1.0 - vUv.y);
    vec2 p = vec2(c.x * uAspect, c.y);
    float t = uTime;
    // Evening sky: deep blue above, warm towards the horizon.
    vec3 col = mix(vec3(0.16, 0.22, 0.52), vec3(1.0, 0.62, 0.38), smoothstep(0.05, 0.62, c.y));
    // The sun, with a soft halo.
    vec2 sun = vec2(uAspect * 0.72, 0.4);
    float ds = length(p - sun);
    col = mix(col, vec3(1.0, 0.93, 0.62), smoothstep(0.11, 0.1, ds));
    col += vec3(1.0, 0.7, 0.35) * 0.35 * exp(-ds * ds / 0.03);
    // Two rows of hills.
    float far = 0.6 + 0.05 * sin(p.x * 5.0 + 1.0) + 0.03 * sin(p.x * 11.0);
    col = mix(col, vec3(0.42, 0.33, 0.55), smoothstep(far - 0.004, far + 0.004, c.y));
    float near = 0.74 + 0.06 * sin(p.x * 3.2 + 2.4);
    col = mix(col, vec3(0.16, 0.42, 0.3), step(near, c.y));
    col = mix(col, vec3(0.1, 0.3, 0.22), step(near + 0.12, c.y) * 0.6);
    // Coloured shapes drifting in the sky.
    float dx = 0.03 * sin(t * 1.3);
    col = mix(col, vec3(0.95, 0.28, 0.36), smoothstep(0.004, 0.0, box(p, vec2(0.18 + dx, 0.2), vec2(0.07), 0.015)));
    col = mix(col, vec3(0.25, 0.75, 0.95), smoothstep(0.004, 0.0, length(p - vec2(0.42 - dx, 0.14 + 0.02 * sin(t * 2.1))) - 0.06));
    vec2 tri = p - vec2(uAspect * 0.9, 0.18 + dx);
    float tr = max(abs(tri.x) * 1.7 + tri.y, -tri.y - 0.06);
    col = mix(col, vec3(1.0, 0.85, 0.25), smoothstep(0.006, 0.0, tr - 0.06));
    // A soft figure: head and shoulders, swaying a little.
    vec2 f = p - vec2(uAspect * 0.42 + 0.02 * sin(t * 1.7), 0.0);
    float head = length(f - vec2(0.0, 0.5)) - 0.085;
    float body = length((f - vec2(0.0, 0.83)) / vec2(1.0, 1.25)) - 0.2;
    col = mix(col, vec3(0.98, 0.78, 0.66), smoothstep(0.012, -0.004, head));
    col = mix(col, vec3(0.55, 0.32, 0.72), smoothstep(0.012, -0.004, body) * step(0.585, f.y));
    // Fine detail, so sharpening, grain and edges have something to show.
    col += 0.03 * sin(p.x * 140.0) * sin(p.y * 140.0) * step(near, c.y);
    outColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
    }
}
