package com.vedit.engine.render

import android.content.ContentResolver
import android.opengl.GLES30
import android.os.Handler
import com.vedit.core.model.MediaItem
import com.vedit.core.model.Resolution
import com.vedit.core.model.VLog
import com.vedit.engine.render.color.LutFiles
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.render.decode.Transfer
import com.vedit.core.model.visual.BackgroundKind
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.FitMode
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.VisualGeometry
import com.vedit.engine.render.effects.EffectRenderer
import com.vedit.engine.render.gl.CanvasBuffers
import com.vedit.engine.render.gl.EffectMemoryException
import com.vedit.engine.render.gl.FramebufferPool
import com.vedit.engine.render.gl.RenderTexture
import com.vedit.engine.render.plan.ActiveEffect
import com.vedit.engine.render.plan.EffectMemory
import com.vedit.engine.render.plan.EffectPlanner
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.Shaders
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.DecodeLoads
import com.vedit.engine.render.plan.FramePlanner
import com.vedit.engine.render.plan.LayerProblem
import com.vedit.engine.render.plan.PixelRect
import com.vedit.engine.render.plan.PoseUniforms
import com.vedit.engine.render.plan.TexCoords
import com.vedit.engine.render.plan.DrawItem
import com.vedit.engine.render.plan.DrawOrder
import com.vedit.engine.render.plan.TextLayer
import com.vedit.engine.render.plan.TextPlanner
import com.vedit.engine.render.plan.VisualLayer
import com.vedit.engine.render.plan.TransitionSide
import com.vedit.engine.render.transitions.TransitionRenderer
import com.vedit.engine.render.text.AnimatedTextDrawer
import com.vedit.engine.render.text.AnimatedTextGeometry
import com.vedit.engine.render.text.FontUnavailable
import com.vedit.engine.render.text.TextRenderer
import com.vedit.engine.render.text.TextSpec
import com.vedit.engine.render.text.TextTextures
import java.io.IOException

// Layers drawn through a buffer of their own (FX-02 effects, FX-08 transitions, colour tools), split out of Compositor.

/**
 * "Main track only" and "One layer" (FX-02): the item is drawn alone into a transparent buffer, the effects
 * of [chain] change it in turn (lowest Effects track first), and the result is composited onto the canvas
 * with the item's own opacity and blend mode. Nothing else is changed.
 */
internal fun Compositor.drawWithEffects(item: DrawItem, chain: List<ActiveEffect>, p: RenderProject, scale: Float, aspect: Float, problems: MutableList<LayerProblem>): Boolean {
    val c = buffers.current
    var buf = try {
        pool.acquire(c.width, c.height)
    } catch (e: EffectMemoryException) {
        problems += LayerProblem(chain.first().clipId, chain.first().def.name, e.message ?: "Not enough memory for effects.")
        return drawItem(item, p, scale, problems, neutral = false)
    }
    buf.bind()
    GLES30.glClearColor(0f, 0f, 0f, 0f)
    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    GLES30.glClearColor(0f, 0f, 0f, 1f)
    home = buf
    val ok = try { drawItem(item, p, scale, problems, neutral = true) } finally { home = null }
    // FX-15: body effects read the layer's person matte, drawn the same way into a buffer of its own.
    val mask = if (ok && chain.any { it.def.needsBody }) matteOf(item, p, scale, problems) else null
    // FX-16: pose effects read the layer's tracked body points, placed where the layer shows them.
    val pose = if (ok && chain.any { it.def.needsPose }) poseOf(item, p, problems) else null
    if (ok) {
        for (fx in chain) {
            var out: RenderTexture? = null
            try {
                out = pool.acquire(c.width, c.height)
                effects.apply(fx, buf, out, aspect, opaqueEdge = false, mask = mask, pose = pose)
            } catch (e: RuntimeException) {
                problems += effectProblem(fx, e)
                out?.let(pool::release)
                continue
            }
            pool.release(buf)
            buf = out
        }
        buffers.current.bind()
        val visual = when (item) {
            is DrawItem.Picture -> item.layer.visual
            is DrawItem.Words -> item.layer.visual
        }
        composite(buf.texture, Compositor.FULL_QUAD, Compositor.FBO_TEX, visual)
    }
    mask?.let(pool::release)
    pool.release(buf)
    buffers.current.bind()
    return ok
}

/**
 * A transition (FX-08..FX-10): the outgoing and incoming clips are each drawn alone into a transparent buffer with
 * their own look (normal blending: a transition replaces the clips' blend modes while it plays), the transition
 * shader makes one picture of them, the track's own effects ("Main track only", "One layer") change it, and it is
 * composited onto the canvas. Returns how many clips were drawn. Without the memory for the buffers, the clips are
 * drawn as a plain cut and the reason is reported.
 */
internal fun Compositor.drawTransition(side: TransitionSide, from: DrawItem.Picture?, to: DrawItem.Picture?, chain: List<ActiveEffect>, p: RenderProject, scale: Float, aspect: Float, problems: MutableList<LayerProblem>): Int {
    val c = buffers.current
    val bufs = ArrayList<RenderTexture>(3)
    try {
        repeat(3) { bufs += pool.acquire(c.width, c.height) }
    } catch (e: EffectMemoryException) {
        bufs.forEach(pool::release)
        problems += LayerProblem(side.key, "Transition", e.message ?: "Not enough memory for the transition.")
        val shown = if (side.active.progress < 0.5) from ?: to else to ?: from
        return if (shown != null && drawItem(shown, p, scale, problems, neutral = false)) 1 else 0
    }
    val (a, b, mixed) = bufs
    var n = 0
    for ((item, buf) in listOf(from to a, to to b)) {
        buf.bind()
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        if (item == null) continue
        home = buf
        val normal = item.copy(layer = item.layer.copy(visual = item.layer.visual.copy(blend = BlendMode.NORMAL)))
        try { if (drawItem(normal, p, scale, problems, neutral = false)) n++ } finally { home = null }
    }
    transitions.draw(side.active, a, b, mixed, aspect)
    pool.release(a)
    pool.release(b)
    var out = mixed
    for (fx in chain) {
        var next: RenderTexture? = null
        try {
            next = pool.acquire(c.width, c.height)
            effects.apply(fx, out, next, aspect, opaqueEdge = false)
        } catch (e: RuntimeException) {
            problems += effectProblem(fx, e)
            next?.let(pool::release)
            continue
        }
        pool.release(out)
        out = next
    }
    buffers.current.bind()
    composite(out.texture, Compositor.FULL_QUAD, Compositor.FBO_TEX, ClipVisual.DEFAULT)
    pool.release(out)
    buffers.current.bind()
    return n
}

/**
 * FX-15: [item]'s person matte, drawn like the item (same place, size and turn) into a transparent buffer, or null when
 * the item has none (body effects then report why) or there is no memory for it.
 */
private fun Compositor.matteOf(item: DrawItem, p: RenderProject, scale: Float, problems: MutableList<LayerProblem>): RenderTexture? {
    val picture = item as? DrawItem.Picture ?: return null
    if (!picture.layer.hasMatte) return null
    val c = buffers.current
    val buf = try {
        pool.acquire(c.width, c.height)
    } catch (e: EffectMemoryException) {
        problems += LayerProblem(picture.layer.clipId, "Body effects", e.message ?: "Not enough memory for body effects.")
        return null
    }
    buf.bind()
    GLES30.glClearColor(0f, 0f, 0f, 0f)
    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    GLES30.glClearColor(0f, 0f, 0f, 1f)
    home = buf
    matteOnly = true
    val ok = try { drawItem(picture, p, scale, problems, neutral = true) } finally { home = null; matteOnly = false }
    if (!ok) {
        pool.release(buf)
        return null
    }
    return buf
}

/**
 * FX-16: [item]'s tracked body points at this moment for pose effects ([PoseUniforms]), or null when the layer has no
 * tracked pose or its file can't be read (the reason is reported, and pose effects report theirs).
 */
private fun Compositor.poseOf(item: DrawItem, p: RenderProject, problems: MutableList<LayerProblem>): FloatArray? {
    val layer = (item as? DrawItem.Picture)?.layer ?: return null
    val ref = layer.pose ?: return null
    val geometry = layer.geometry ?: return null
    val track = poses.of(ref.uri).getOrElse { e ->
        problems += LayerProblem(layer.clipId, "Pose effects", e.message ?: "The tracked body points can't be read.")
        return null
    }
    val out = FloatArray(3 * PoseUniforms.FLOATS)
    PoseUniforms.fill(track, ref, layer.sourceUs, geometry, p.canvas.width, p.canvas.height, out)
    return out
}
