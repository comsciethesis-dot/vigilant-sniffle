package com.vedit.engine.render

import android.content.ContentResolver
import android.opengl.GLES30
import android.os.Handler
import com.vedit.core.model.MediaItem
import com.vedit.core.model.Resolution
import com.vedit.core.model.VLog
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.engine.render.color.LutFiles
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
import com.vedit.engine.render.plan.TransitionHold
import com.vedit.engine.render.plan.FramePlanner
import com.vedit.engine.render.plan.LayerProblem
import com.vedit.engine.render.plan.MaskUniforms
import com.vedit.engine.render.plan.PixelRect
import com.vedit.engine.render.plan.TexCoords
import com.vedit.engine.render.plan.DrawItem
import com.vedit.engine.render.plan.DrawOrder
import com.vedit.engine.render.plan.TextLayer
import com.vedit.engine.render.plan.TextPlanner
import com.vedit.engine.render.plan.VisualLayer
import com.vedit.engine.render.plan.TransitionSide
import com.vedit.engine.render.transitions.TransitionRenderer
import com.vedit.engine.render.text.AnimatedTextDrawer
import com.vedit.core.model.text.anim.MeasuredWordTiming
import com.vedit.engine.render.text.AnimatedTextGeometry
import com.vedit.engine.render.text.FontUnavailable
import com.vedit.engine.render.text.TextRenderer
import com.vedit.engine.render.text.TextSpec
import com.vedit.engine.render.text.TextTextures
import java.io.IOException

/** Where a frame is drawn: the preview's window, or the encoder's input surface for export. */
interface RenderTarget {
    /** Size of the surface's buffer in pixels. */
    val width: Int
    val height: Int
    /**
     * Where the canvas goes on the surface (origin top-left). The rest is cleared to black. The preview
     * fits and centres the canvas in its area ([com.vedit.engine.render.plan.CanvasPlacement]); export
     * fills the whole encoder surface.
     */
    val viewport: PixelRect get() = PixelRect(0, 0, width, height)
    fun makeCurrent()
}

/** What [Compositor.renderFrame] drew. */
data class FrameReport(
    val timeUs: Long,
    val drawnLayers: Int,
    /** Clips that should show but can't, with the reason. */
    val problems: List<LayerProblem>,
    /** True if this moment needs more decoding than the device's measured budget. */
    val overBudget: Boolean,
    /** True if a source is HDR and was tone-mapped to SDR. */
    val toneMapped: Boolean,
    /** True if one side of a transition held a still frame to keep the preview up ([Compositor.holdTransitions]). */
    val simplified: Boolean = false,
    /** The share of the viewport's size the frame was composed at ([Compositor.renderScale]). */
    val renderScale: Float = 1f,
    /** How many pictures came from proxy files (PRV-08, PRV-10). */
    val proxied: Int = 0,
    /** Time spent waiting for decoders while drawing the frame. */
    val decodeNanos: Long = 0L,
)

/** The project media and canvas the compositor draws with; set before [Compositor.renderFrame]. */
data class RenderProject(
    val media: Map<String, MediaItem>,
    val canvas: Resolution,
    /** Media that can't be decoded on this device or can't be read, with the reason (DEV-04, MED-09). */
    val unavailable: Map<String, String>,
    /** The app's LUT library (COL-06): `<id>.cube` files; null where none is set up (an Adjust clip with a LUT then reports it). */
    val lutDir: java.io.File? = null,
    /** Preview only (PRV-08): proxy files by media id, decoded instead of the originals. Export never sets these. */
    val proxies: Map<String, ProxyRef> = emptyMap(),
    /** The project's canvas colour (PRJ-22), opaque ARGB: what shows wherever no layer draws. Black before schema 21. */
    val background: Int = 0xFF000000.toInt(),
)

/**
 * The OpenGL ES 3 compositor (PRV-01). [renderFrame] is the one function that draws timeline frames,
 * for the preview now and for export in Part C (CLAUDE.md "one path for preview and export"). It owns
 * the decoders and textures it needs and must be used on the thread that owns [egl].
 */
class Compositor(
    private val egl: EglCore,
    private val resolver: ContentResolver,
    private val callbacks: Handler,
    private val budget: DecodeBudget,
    /** Lays text out the same way for preview, export and the editor (TXT-12). */
    private val text: TextRenderer,
    /** Graphics memory effects may use, from the device's physical RAM ([EffectMemory.measure]). */
    effectMemoryBytes: Long = EffectMemory.FALLBACK_BYTES,
) {
    private val photo = LayerProgram.texture2d(Shaders.PHOTO)
    private val sources = LayerSources(egl, resolver, callbacks, budget, photo)
    var project: RenderProject = RenderProject(emptyMap(), Resolution(1920, 1080), emptyMap())
    /** Preview playback only: let one side of a transition hold a still when both can't be decoded ([TransitionHold]). */
    var holdTransitions: Boolean = false
    /** Preview only (PRV-07): the share of the viewport's size the frame is composed at; export leaves it at 1. */
    var renderScale: Float = 1f

    private val texts = TextTextures(text)
    private val animated = AnimatedTextDrawer(text)
    private val blur = LayerProgram.texture2d(Shaders.BLUR)
    internal val buffers = CanvasBuffers()
    internal val pool = FramebufferPool(effectMemoryBytes)
    internal val effects = EffectRenderer(pool).also { it.lutOf = { id -> LutFiles.read(project.lutDir, id) } }
    internal val poses = PoseTracks(resolver)
    internal val transitions = TransitionRenderer()
    /** Where layers are drawn: the canvas, or a buffer of their own while a layer gets effects (FX-02). */
    internal var home: RenderTexture? = null

    private fun bindHome() = (home ?: buffers.current).bind()

    /**
     * Draws the timeline at [timeUs] into [target]'s viewport, whose size is the canvas size times [scale].
     * Layers come from [FramePlanner] (bottom to top over the project's canvas colour), each placed by its look: crop, fit or
     * fill, scale, rotation, position, flip, opacity, background and blend mode (VID-02..VID-08). The frame
     * is composed in an offscreen canvas of the viewport's size and then copied to the target, so blend
     * modes can read what is below. Decoders for clips no longer under the playhead are released.
     */
    fun renderFrame(timeline: Timeline, timeUs: Long, target: RenderTarget, scale: Float): FrameReport {
        val p = project
        val aspect = p.canvas.width.toDouble() / p.canvas.height
        // Effect clips under the playhead (FX-01): computed first, since an effect that moves a layer's
        // picture lets the layers below it show.
        val active = EffectPlanner.active(timeline, timeUs, aspect)
        val revealing = EffectPlanner.revealing(timeline, active)
        val plan = FramePlanner.plan(timeline, p.media, p.canvas, timeUs, p.unavailable + sources.failed, revealing)
        val problems = plan.problems.toMutableList()
        val chosen = FrameLayers.choose(plan.layers, timeUs, budget, p.proxies, holdTransitions, problems)
        val layers = chosen.layers
        val overBudget = chosen.overBudget
        val simplified = chosen.simplified
        target.makeCurrent()
        // Clear the whole surface (glClear ignores the viewport); the canvas is copied into its rectangle.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, target.width, target.height)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val vp = target.viewport
        if (vp.width <= 0 || vp.height <= 0) return FrameReport(timeUs, 0, problems, overBudget, false, simplified)
        // Adaptive preview resolution (PRV-07): the canvas may be composed smaller and stretched onto the viewport.
        val q = renderScale.coerceIn(MIN_RENDER_SCALE, 1f)
        val bw = maxOf(1, Math.round(vp.width * q))
        val bh = maxOf(1, Math.round(vp.height * q))
        val scale = scale * bw / vp.width
        buffers.prepare(bw, bh)
        sources.decodeNanos = 0L
        sources.proxied = 0
        buffers.current.bind()
        // The canvas starts as the project's colour (PRJ-22); the clear colour goes back to black for every other clear.
        val bg = p.background
        GLES30.glClearColor(((bg shr 16) and 0xFF) / 255f, ((bg shr 8) and 0xFF) / 255f, (bg and 0xFF) / 255f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        var drawn = 0
        toneMapped = false
        // Pictures and text are stacked by track order (M3 Part B2): a text track can be under an overlay.
        val texts = TextPlanner.plan(timeline, timeUs)
        val items = DrawOrder.of(timeline, layers, texts, p.canvas.width, p.canvas.height, revealing)
        // Effects (FX-02): on everything below their track once it is drawn, or on one track's picture alone.
        val fxPlan = EffectPlanner.plan(timeline, active, items)
        var i = 0
        while (i < items.size) {
            val item = items[i]
            applyToCanvas(fxPlan.canvasAt(i), aspect.toFloat(), problems)
            val chain = fxPlan.layers[item.trackId].orEmpty()
            // A transition (FX-08): its two clips (or the one that can be drawn) become one picture.
            val side = (item as? DrawItem.Picture)?.layer?.transition
            if (side != null) {
                val partner = (items.getOrNull(i + 1) as? DrawItem.Picture)?.takeIf { it.layer.transition?.key == side.key && it.layer.transition?.incoming == true && !side.incoming }
                val from = if (side.incoming) null else item
                val to = if (side.incoming) item else partner
                drawn += drawTransition(side, from, to, chain, p, scale, aspect.toFloat(), problems)
                i += if (partner != null) 2 else 1
                continue
            }
            val ok = if (chain.isEmpty()) drawItem(item, p, scale, problems, neutral = false)
            else drawWithEffects(item, chain, p, scale, aspect.toFloat(), problems)
            if (ok) drawn++
            i++
        }
        applyToCanvas(fxPlan.canvasAt(items.size), aspect.toFloat(), problems)
        // Copy the canvas into its rectangle on the target (GL's origin is the bottom-left corner).
        val c = buffers.current
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, c.framebuffer)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
        val y0 = target.height - vp.bottom
        GLES30.glBlitFramebuffer(0, 0, c.width, c.height, vp.left, y0, vp.left + vp.width, y0 + vp.height, GLES30.GL_COLOR_BUFFER_BIT,
            if (bw == vp.width && bh == vp.height) GLES30.GL_NEAREST else GLES30.GL_LINEAR)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        sources.retire(layers.map { it.clipId }.toSet())
        return FrameReport(timeUs, drawn, problems, overBudget, toneMapped, simplified, q, sources.proxied, sources.decodeNanos)
    }

    /** True once a source of the frame being drawn is HDR and was tone-mapped. */
    private var toneMapped = false

    /**
     * Draws one picture or text item where layers go ([home]); [neutral] draws it at full opacity and normal
     * blending, for a layer that gets effects before its own opacity and blend mode apply. False if it drew
     * nothing (no frame yet, or a problem, which is added to [problems]).
     */
    internal fun drawItem(item: DrawItem, p: RenderProject, scale: Float, problems: MutableList<LayerProblem>, neutral: Boolean): Boolean {
        when (item) {
            is DrawItem.Picture -> {
                val layer = if (neutral) item.layer.copy(visual = item.layer.visual.neutral()) else item.layer
                try {
                    val source = sources.sourceFor(layer, p, scale) ?: return false
                    if (source.transfer != Transfer.SDR || (source.proxy && layer.media.metadata.isHdr)) toneMapped = true
                    drawLayer(layer, source, p.canvas)
                    return true
                } catch (e: IOException) {
                    val reason = e.message ?: "It could not be decoded."
                    VLog.w(TAG, "Layer ${layer.clipId} (${layer.media.displayName}) failed: $reason")
                    sources.fail(layer, reason)
                    problems += LayerProblem(layer.clipId, layer.media.displayName, reason)
                    return false
                }
            }
            is DrawItem.Words -> return try {
                val layer = if (neutral) item.layer.copy(visual = item.layer.visual.neutral()) else item.layer
                drawText(layer, p.canvas, scale)
                true
            } catch (e: FontUnavailable) {
                problems += LayerProblem(item.clipId, "Text", e.message ?: "Its font can't be used.")
                false
            }
        }
    }

    private fun ClipVisual.neutral() = copy(opacity = 1.0, blend = BlendMode.NORMAL)

    /** "All layers below" (FX-02): each effect changes the whole canvas drawn so far, in order. */
    private fun applyToCanvas(list: List<ActiveEffect>, aspect: Float, problems: MutableList<LayerProblem>) {
        for (fx in list) {
            try {
                effects.apply(fx, buffers.current, buffers.spare, aspect, opaqueEdge = true)
                buffers.swap()
            } catch (e: RuntimeException) {
                problems += effectProblem(fx, e)
            }
        }
        buffers.current.bind()
    }

    internal fun effectProblem(fx: ActiveEffect, e: RuntimeException): LayerProblem {
        VLog.w(TAG, "Effect ${fx.def.id} on ${fx.clipId} failed: ${e.message}")
        return LayerProblem(fx.clipId, fx.def.name, e.message ?: "The effect could not be drawn.")
    }

    /** FX-15: while true, a picture layer draws only its person matte (no background), for body effects. */
    internal var matteOnly = false

    /** Background (colour or blur), then the picture with its transform, opacity and blend mode. */
    private fun drawLayer(layer: VisualLayer, src0: LayerSource, canvas: Resolution) {
        val v = layer.visual
        val src = if (matteOnly) LayerSource(src0.matteProgram ?: src0.program, src0.texture, src0.uprightToTexture, src0.pictureWidth, src0.pictureHeight,
            src0.transfer, src0.fullRange, src0.proxy, src0.uprightToMatte) else src0
        if (!matteOnly) when (v.background) {
            BackgroundKind.COLOR -> {
                val argb = v.backgroundColor
                GLES30.glClearColor(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f, 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            }
            BackgroundKind.BLUR -> drawBlurredBackground(src, v, canvas)
            BackgroundKind.NONE -> Unit
        }
        val g = VisualGeometry.layer(src.pictureWidth, src.pictureHeight, canvas.width, canvas.height, v)
        val picture = g.pictureMatrix()
        val texMatrix = TexCoords.multiply(src.uprightToTexture, picture)
        // A body matte (FX-15) is read only when the matte itself is drawn.
        val matte = src.uprightToMatte?.takeIf { !layer.bodyMatte || matteOnly }?.let { TexCoords.multiply(it, picture) }
        // VID-12: the clip's shape mask, in its own box, applied by the layer shader itself (no extra pass).
        val mask = MaskUniforms.of(v.mask, g)
        val opacity = v.opacity.toFloat()
        if (v.blend == BlendMode.NORMAL) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            src.program.draw(src.texture, g.ndcMatrix(canvas.width, canvas.height), texMatrix, src.transfer.shaderValue, src.fullRange, opacity, mask = mask, matteMatrix = matte)
            GLES30.glDisable(GLES30.GL_BLEND)
        } else {
            val backdrop = buffers.beginReadBack()
            src.program.draw(src.texture, g.ndcMatrix(canvas.width, canvas.height), texMatrix, src.transfer.shaderValue, src.fullRange, opacity, v.blend.ordinal, backdrop.texture, mask = mask, matteMatrix = matte)
        }
    }

    /**
     * Text (TXT-01..TXT-04, TXT-12): laid out in reference units (see [TextRenderer]), sized on the canvas by
     * its short side, placed like a picture by its look, and rasterised at the scale it is shown at (preview
     * scale or export resolution, times its zoom), so it stays sharp. Drawn with the photo program, so
     * opacity and blend modes work as for pictures.
     */
    private fun drawText(layer: TextLayer, canvas: Resolution, scale: Float) {
        val spec = TextSpec(layer.text, layer.style, TextRenderer.wrapWidth(canvas.width, canvas.height))
        val block = text.block(spec)
        val k = TextRenderer.canvasScale(canvas.width, canvas.height)
        val v = layer.visual
        val g = VisualGeometry.box(block.width * k, block.height * k, canvas.width, canvas.height, v)
        val shown = (k * scale * v.scale * maxOf(v.scaleX, v.scaleY)).toFloat()
        // Text animations (TXT-07): drawn piece by piece on top of the keyframed look, unless this moment
        // looks exactly like the plain text.
        val anim = animated.evaluate(spec, layer.animation, layer.localUs, layer.durationUs, layer.seed, canvas.width, canvas.height, timing = MeasuredWordTiming.of(layer.wordTimes))
        if (anim != null) {
            val target = buffers.layer
            target.bind()
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            animated.draw(anim, AnimatedTextGeometry.base(g, block.width.toDouble(), block.height.toDouble(), v, canvas.width, canvas.height), shown, egl.maxTextureSize)
            bindHome()
            composite(target.texture, FULL_QUAD, FBO_TEX, v)
            return
        }
        val tex = texts.get(spec, TextRenderer.rasterScale(shown, block.width, block.height))
        val texMatrix = TexCoords.multiply(TexCoords.photo(), g.pictureMatrix())
        composite(tex.texture, g.ndcMatrix(canvas.width, canvas.height), texMatrix, v)
    }

    /** Draws a premultiplied text texture with the clip's opacity and blend mode. */
    internal fun composite(texture: Int, posMatrix: FloatArray, texMatrix: FloatArray, v: ClipVisual) {
        val opacity = v.opacity.toFloat()
        if (v.blend == BlendMode.NORMAL) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            photo.draw(texture, posMatrix, texMatrix, Transfer.SDR.shaderValue, false, opacity)
            GLES30.glDisable(GLES30.GL_BLEND)
        } else {
            val backdrop = buffers.beginReadBack()
            photo.draw(texture, posMatrix, texMatrix, Transfer.SDR.shaderValue, false, opacity, v.blend.ordinal, backdrop.texture)
        }
    }

    /**
     * Blur background (VID-06): the clip's cropped picture filling the canvas, drawn small, blurred with
     * [CanvasBuffers.BLUR_ITERATIONS] separable Gaussian passes, then stretched over the whole canvas.
     */
    private fun drawBlurredBackground(src: LayerSource, v: ClipVisual, canvas: Resolution) {
        val (small, other) = buffers.blurBuffers
        val fill = VisualGeometry.layer(src.pictureWidth, src.pictureHeight, canvas.width, canvas.height, ClipVisual(crop = v.crop, fit = FitMode.FILL))
        small.bind()
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        src.program.draw(src.texture, fill.ndcMatrix(canvas.width, canvas.height), TexCoords.multiply(src.uprightToTexture, fill.pictureMatrix()), src.transfer.shaderValue, src.fullRange,
            matteMatrix = src.uprightToMatte?.let { TexCoords.multiply(it, fill.pictureMatrix()) })
        repeat(CanvasBuffers.BLUR_ITERATIONS) {
            other.bind()
            blur.draw(small.texture, FULL_QUAD, FBO_TEX, stepX = 1f / small.width, stepY = 0f)
            small.bind()
            blur.draw(other.texture, FULL_QUAD, FBO_TEX, stepX = 0f, stepY = 1f / small.height)
        }
        bindHome()
        blur.draw(small.texture, FULL_QUAD, FBO_TEX)
    }

    fun clearFailures() = sources.failed.clear()

    /**
     * During playback: opens decoders for videos that start within the next moment and decodes their
     * first frame, so cuts don't stall. Within the decoder budget only.
     */
    fun prepare(timeline: Timeline, fromUs: Long, untilUs: Long) {
        val p = project
        val next = FramePlanner.upcoming(timeline, p.media, p.canvas, fromUs, untilUs, p.unavailable + sources.failed)
        sources.prepare(if (holdTransitions) next.map { TransitionHold.prepareAt(timeline, it, p.media, budget, p.proxies) } else next, p.proxies)
    }

    /** Frees decoders and photo textures (DEV-05); they are recreated when needed. */
    fun releaseCaches() {
        sources.releaseCaches()
        texts.clear()
        animated.clearCaches()
        effects.clearCaches()
        pool.clear()
    }

    fun release() {
        releaseCaches()
        buffers.release()
        effects.release()
        transitions.release()
        animated.release()
        blur.release()
        sources.release()
        photo.release()
    }

    internal companion object {
        private const val TAG = "Compositor"
        const val MIN_RENDER_SCALE = 0.25f
        /** Quad (u, v) to the whole viewport. */
        val FULL_QUAD: FloatArray = LayerGeometry.affine(2.0, 0.0, 0.0, -2.0, -1.0, 1.0)
        /** Quad (u, v) to an offscreen buffer's texture coordinates (its row 0 is the bottom). */
        val FBO_TEX: FloatArray = LayerGeometry.affine(1.0, 0.0, 0.0, -1.0, 0.0, 1.0)
    }
}
