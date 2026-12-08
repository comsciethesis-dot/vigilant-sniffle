package com.vedit.engine.render

import android.content.ContentResolver
import android.net.Uri
import android.opengl.GLES30
import android.os.Handler
import com.vedit.core.model.MediaItem
import com.vedit.core.model.Resolution
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.render.decode.PhotoTextures
import com.vedit.engine.render.decode.Transfer
import com.vedit.engine.render.decode.VideoClipDecoder
import com.vedit.core.model.visual.BackgroundKind
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.FitMode
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.VisualGeometry
import com.vedit.engine.render.gl.CanvasBuffers
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.Shaders
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.DecodeLoads
import com.vedit.engine.render.plan.Fit
import com.vedit.engine.render.plan.FramePlanner
import com.vedit.engine.render.plan.LayerProblem
import com.vedit.engine.render.plan.PixelRect
import com.vedit.engine.render.plan.TexCoords
import com.vedit.engine.render.plan.DrawItem
import com.vedit.engine.render.plan.DrawOrder
import com.vedit.engine.render.plan.TextLayer
import com.vedit.engine.render.plan.TextPlanner
import com.vedit.engine.render.plan.VisualLayer
import com.vedit.engine.render.text.AnimatedTextDrawer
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
)

/** The project media and canvas the compositor draws with; set before [Compositor.renderFrame]. */
data class RenderProject(
    val media: Map<String, MediaItem>,
    val canvas: Resolution,
    /** Media that can't be decoded on this device or can't be read, with the reason (DEV-04, MED-09). */
    val unavailable: Map<String, String>,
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
) {
    private val sdr = LayerProgram.external(Shaders.VIDEO_SDR)
    private val photo = LayerProgram.texture2d(Shaders.PHOTO)
    /** HDR programs compile on first use; a missing GL_EXT_YUV_target falls back to the RGB path. */
    private var hdrYuv: LayerProgram? = null
    private var hdrRgb: LayerProgram? = null
    private var hdrYuvFailed = !egl.extensions.contains("GL_EXT_YUV_target")
    private val decoders = HashMap<String, VideoClipDecoder>()
    private val photos = PhotoTextures(resolver)
    /** Media that failed to decode during this session, with the decoder's reason. */
    private val failed = HashMap<String, String>()
    var project: RenderProject = RenderProject(emptyMap(), Resolution(1920, 1080), emptyMap())

    private val texts = TextTextures(text)
    private val animated = AnimatedTextDrawer(text)
    private val blur = LayerProgram.texture2d(Shaders.BLUR)
    private val buffers = CanvasBuffers()

    /**
     * Draws the timeline at [timeUs] into [target]'s viewport, whose size is the canvas size times [scale].
     * Layers come from [FramePlanner] (bottom to top over black), each placed by its look: crop, fit or
     * fill, scale, rotation, position, flip, opacity, background and blend mode (VID-02..VID-08). The frame
     * is composed in an offscreen canvas of the viewport's size and then copied to the target, so blend
     * modes can read what is below. Decoders for clips no longer under the playhead are released.
     */
    fun renderFrame(timeline: Timeline, timeUs: Long, target: RenderTarget, scale: Float): FrameReport {
        val p = project
        val plan = FramePlanner.plan(timeline, p.media, p.canvas, timeUs, p.unavailable + failed)
        val problems = plan.problems.toMutableList()
        var layers = plan.layers
        val videos = layers.filter { it.kind == ClipKind.VIDEO }
        val overBudget = DecodeLoads.of(layers).exceeds(budget)
        if (videos.size > budget.maxDecoders) {
            // Keep the topmost decoders; lower videos wait for proxies (Milestone 6). Never silently:
            // the dropped clips are reported, and export refuses such a frame.
            val dropped = videos.dropLast(budget.maxDecoders)
            dropped.forEach { problems += LayerProblem(it.clipId, it.media.displayName, "more videos overlap here than this device can decode at once (${budget.maxDecoders}).") }
            val ids = dropped.map { it.clipId }.toSet()
            layers = layers.filter { it.clipId !in ids }
        }
        target.makeCurrent()
        // Clear the whole surface (glClear ignores the viewport); the canvas is copied into its rectangle.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, target.width, target.height)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val vp = target.viewport
        if (vp.width <= 0 || vp.height <= 0) return FrameReport(timeUs, 0, problems, overBudget, false)
        buffers.prepare(vp.width, vp.height)
        buffers.current.bind()
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        var drawn = 0
        var toneMapped = false
        // Pictures and text are stacked by track order (M3 Part B2): a text track can be under an overlay.
        val texts = TextPlanner.plan(timeline, timeUs)
        for (item in DrawOrder.of(timeline, layers, texts, p.canvas.width, p.canvas.height)) {
            when (item) {
                is DrawItem.Picture -> {
                    val layer = item.layer
                    try {
                        val source = sourceFor(layer, p, scale) ?: continue
                        if (source.transfer != Transfer.SDR) toneMapped = true
                        drawLayer(layer, source, p.canvas)
                        drawn++
                    } catch (e: IOException) {
                        val reason = e.message ?: "It could not be decoded."
                        VLog.w(TAG, "Layer ${layer.clipId} (${layer.media.displayName}) failed: $reason")
                        failed[layer.media.id] = reason
                        decoders.remove(layer.clipId)?.close()
                        problems += LayerProblem(layer.clipId, layer.media.displayName, reason)
                    }
                }
                is DrawItem.Words -> try {
                    drawText(item.layer, p.canvas, scale)
                    drawn++
                } catch (e: FontUnavailable) {
                    problems += LayerProblem(item.clipId, "Text", e.message ?: "Its font can't be used.")
                }
            }
        }
        // Copy the canvas into its rectangle on the target (GL's origin is the bottom-left corner).
        val c = buffers.current
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, c.framebuffer)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
        val y0 = target.height - vp.bottom
        GLES30.glBlitFramebuffer(0, 0, c.width, c.height, vp.left, y0, vp.left + vp.width, y0 + vp.height, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val keep = layers.map { it.clipId }.toSet() + prepared
        decoders.keys.filter { it !in keep }.forEach { decoders.remove(it)?.close() }
        return FrameReport(timeUs, drawn, problems, overBudget, toneMapped)
    }

    /** A decoded picture ready to draw: its texture, program and the matrix to its upright picture. */
    private class LayerSource(
        val program: LayerProgram,
        val texture: Int,
        /** Upright picture coordinates (0..1, y down) to texture coordinates. */
        val uprightToTexture: FloatArray,
        val pictureWidth: Int,
        val pictureHeight: Int,
        val transfer: Transfer,
        val fullRange: Boolean,
    )

    /** Decodes [layer]'s picture for this moment, or null if the decoder has no frame yet. */
    private fun sourceFor(layer: VisualLayer, p: RenderProject, scale: Float): LayerSource? {
        if (layer.kind == ClipKind.VIDEO) {
            val d = decoders.getOrPut(layer.clipId) { VideoClipDecoder(resolver, Uri.parse(layer.media.uri), callbacks) }
            if (!d.frameAt(layer.sourceUs)) return null
            val m = layer.media.metadata
            val rotation = Fit.normalizeRotation(m.rotationDegrees)
            val (w, h) = VisualGeometry.upright(m.width ?: p.canvas.width, m.height ?: p.canvas.height, rotation)
            return LayerSource(programFor(d.transfer), d.texture, d.texMatrix(rotation), w, h, d.transfer, d.fullRange)
        }
        // Photos are decoded upright, at most at the size they can be shown on this canvas.
        val zoom = maxOf(1.0, layer.visual.scale * maxOf(layer.visual.scaleX, layer.visual.scaleY))
        val maxW = maxOf(1, (p.canvas.width * scale * zoom).toInt()).coerceAtMost(p.canvas.width * 2)
        val maxH = maxOf(1, (p.canvas.height * scale * zoom).toInt()).coerceAtMost(p.canvas.height * 2)
        val tex = photos.get(layer.media.id, Uri.parse(layer.media.uri), maxW, maxH, egl.maxTextureSize)
        return LayerSource(photo, tex.texture, TexCoords.photo(), tex.width, tex.height, Transfer.SDR, false)
    }

    /** Background (colour or blur), then the picture with its transform, opacity and blend mode. */
    private fun drawLayer(layer: VisualLayer, src: LayerSource, canvas: Resolution) {
        val v = layer.visual
        when (v.background) {
            BackgroundKind.COLOR -> {
                val argb = v.backgroundColor
                GLES30.glClearColor(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f, 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            }
            BackgroundKind.BLUR -> drawBlurredBackground(src, v, canvas)
            BackgroundKind.NONE -> Unit
        }
        val g = VisualGeometry.layer(src.pictureWidth, src.pictureHeight, canvas.width, canvas.height, v)
        val texMatrix = TexCoords.multiply(src.uprightToTexture, g.pictureMatrix())
        val opacity = v.opacity.toFloat()
        if (v.blend == BlendMode.NORMAL) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            src.program.draw(src.texture, g.ndcMatrix(canvas.width, canvas.height), texMatrix, src.transfer.shaderValue, src.fullRange, opacity)
            GLES30.glDisable(GLES30.GL_BLEND)
        } else {
            val backdrop = buffers.beginReadBack()
            src.program.draw(src.texture, g.ndcMatrix(canvas.width, canvas.height), texMatrix, src.transfer.shaderValue, src.fullRange, opacity, v.blend.ordinal, backdrop.texture)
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
        val anim = animated.evaluate(spec, layer.animation, layer.localUs, layer.durationUs, layer.seed, canvas.width, canvas.height)
        if (anim != null) {
            val target = buffers.layer
            target.bind()
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            animated.draw(anim, AnimatedTextGeometry.base(g, block.width.toDouble(), block.height.toDouble(), v, canvas.width, canvas.height), shown, egl.maxTextureSize)
            buffers.current.bind()
            composite(target.texture, FULL_QUAD, FBO_TEX, v)
            return
        }
        val tex = texts.get(spec, TextRenderer.rasterScale(shown, block.width, block.height))
        val texMatrix = TexCoords.multiply(TexCoords.photo(), g.pictureMatrix())
        composite(tex.texture, g.ndcMatrix(canvas.width, canvas.height), texMatrix, v)
    }

    /** Draws a premultiplied text texture with the clip's opacity and blend mode. */
    private fun composite(texture: Int, posMatrix: FloatArray, texMatrix: FloatArray, v: ClipVisual) {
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
        src.program.draw(src.texture, fill.ndcMatrix(canvas.width, canvas.height), TexCoords.multiply(src.uprightToTexture, fill.pictureMatrix()), src.transfer.shaderValue, src.fullRange)
        repeat(CanvasBuffers.BLUR_ITERATIONS) {
            other.bind()
            blur.draw(small.texture, FULL_QUAD, FBO_TEX, stepX = 1f / small.width, stepY = 0f)
            small.bind()
            blur.draw(other.texture, FULL_QUAD, FBO_TEX, stepX = 0f, stepY = 1f / small.height)
        }
        buffers.current.bind()
        blur.draw(small.texture, FULL_QUAD, FBO_TEX)
    }

    private var prepared: Set<String> = emptySet()

    /**
     * During playback: opens decoders for videos that start within the next moment and decodes their
     * first frame, so cuts don't stall. Within the decoder budget only.
     */
    fun prepare(timeline: Timeline, fromUs: Long, untilUs: Long) {
        val p = project
        val soon = FramePlanner.upcoming(timeline, p.media, p.canvas, fromUs, untilUs, p.unavailable + failed)
            .filter { it.kind == ClipKind.VIDEO && it.clipId !in decoders }
        prepared = soon.map { it.clipId }.toSet() + prepared.filter { it in decoders }
        for (layer in soon) {
            if (decoders.size >= budget.maxDecoders) break
            prepareOne(layer)
        }
    }

    private fun prepareOne(layer: VisualLayer) {
        try {
            val d = VideoClipDecoder(resolver, Uri.parse(layer.media.uri), callbacks)
            decoders[layer.clipId] = d
            d.frameAt(layer.sourceUs)
        } catch (e: IOException) {
            failed[layer.media.id] = e.message ?: "It could not be decoded."
            decoders.remove(layer.clipId)?.close()
        }
    }

    /** Forgets decode failures, for example after a relink. */
    fun clearFailures() = failed.clear()

    /** Frees decoders and photo textures (DEV-05); they are recreated when needed. */
    fun releaseCaches() {
        decoders.values.forEach { it.close() }
        decoders.clear()
        prepared = emptySet()
        photos.clear()
        texts.clear()
        animated.clearCaches()
    }

    fun release() {
        releaseCaches()
        buffers.release()
        animated.release()
        blur.release()
        sdr.release()
        photo.release()
        hdrYuv?.release()
        hdrRgb?.release()
    }

    private fun programFor(transfer: Transfer): LayerProgram {
        if (transfer == Transfer.SDR) return sdr
        if (!hdrYuvFailed) {
            hdrYuv?.let { return it }
            try {
                return LayerProgram.external(Shaders.VIDEO_HDR_YUV).also { hdrYuv = it }
            } catch (e: IllegalStateException) {
                VLog.w(TAG, "YUV HDR shader unavailable, using the RGB path: ${e.message}")
                hdrYuvFailed = true
            }
        }
        return hdrRgb ?: LayerProgram.external(Shaders.VIDEO_HDR_RGB).also { hdrRgb = it }
    }

    private companion object {
        const val TAG = "Compositor"
        /** Quad (u, v) to the whole viewport. */
        val FULL_QUAD: FloatArray = LayerGeometry.affine(2.0, 0.0, 0.0, -2.0, -1.0, 1.0)
        /** Quad (u, v) to an offscreen buffer's texture coordinates (its row 0 is the bottom). */
        val FBO_TEX: FloatArray = LayerGeometry.affine(1.0, 0.0, 0.0, -1.0, 0.0, 1.0)
    }
}
