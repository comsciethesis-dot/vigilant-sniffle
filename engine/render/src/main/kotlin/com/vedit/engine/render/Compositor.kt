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
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.Shaders
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.DecodeLoads
import com.vedit.engine.render.plan.Fit
import com.vedit.engine.render.plan.FramePlanner
import com.vedit.engine.render.plan.LayerProblem
import com.vedit.engine.render.plan.PixelRect
import com.vedit.engine.render.plan.Placement
import com.vedit.engine.render.plan.TexCoords
import com.vedit.engine.render.plan.VisualLayer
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

    /**
     * Draws the timeline at [timeUs] into [target]'s viewport, whose size is the canvas size times [scale].
     * Layers come from [FramePlanner] (bottom to top over black); decoders for clips no longer under
     * the playhead are released.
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
        // Clear the whole surface (glClear ignores the viewport), then draw the canvas into its rectangle.
        GLES30.glViewport(0, 0, target.width, target.height)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val vp = target.viewport
        if (vp.width <= 0 || vp.height <= 0) return FrameReport(timeUs, 0, problems, overBudget, false)
        // GL's viewport origin is the bottom-left corner.
        GLES30.glViewport(vp.left, target.height - vp.bottom, vp.width, vp.height)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        var drawn = 0
        var toneMapped = false
        for (layer in layers) {
            try {
                if (layer.kind == ClipKind.VIDEO) {
                    val d = decoders.getOrPut(layer.clipId) { VideoClipDecoder(resolver, Uri.parse(layer.media.uri), callbacks) }
                    if (!d.frameAt(layer.sourceUs)) continue
                    val m = layer.media.metadata
                    val place = layer.placement ?: Fit.place(m.width ?: p.canvas.width, m.height ?: p.canvas.height, m.rotationDegrees, p.canvas.width, p.canvas.height)
                    val program = programFor(d.transfer)
                    if (d.transfer != Transfer.SDR) toneMapped = true
                    draw(program, d.texture, place, p.canvas, d.texMatrix(place.rotationDegrees), d.transfer.shaderValue, d.fullRange)
                } else {
                    val maxW = maxOf(1, (p.canvas.width * scale).toInt()).coerceAtMost(p.canvas.width)
                    val maxH = maxOf(1, (p.canvas.height * scale).toInt()).coerceAtMost(p.canvas.height)
                    val tex = photos.get(layer.media.id, Uri.parse(layer.media.uri), maxW, maxH, egl.maxTextureSize)
                    val place = Fit.place(tex.width, tex.height, 0, p.canvas.width, p.canvas.height)
                    draw(photo, tex.texture, place, p.canvas, TexCoords.photo(), 0, false)
                }
                drawn++
            } catch (e: IOException) {
                val reason = e.message ?: "It could not be decoded."
                VLog.w(TAG, "Layer ${layer.clipId} (${layer.media.displayName}) failed: $reason")
                failed[layer.media.id] = reason
                decoders.remove(layer.clipId)?.close()
                problems += LayerProblem(layer.clipId, layer.media.displayName, reason)
            }
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        val keep = layers.map { it.clipId }.toSet() + prepared
        decoders.keys.filter { it !in keep }.forEach { decoders.remove(it)?.close() }
        return FrameReport(timeUs, drawn, problems, overBudget, toneMapped)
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
    }

    fun release() {
        releaseCaches()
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

    private fun draw(program: LayerProgram, texture: Int, place: Placement, canvas: Resolution, texMatrix: FloatArray, transfer: Int, fullRange: Boolean) {
        val l = (place.left / canvas.width * 2 - 1).toFloat()
        val r = (place.right / canvas.width * 2 - 1).toFloat()
        val t = (1 - place.top / canvas.height * 2).toFloat()
        val b = (1 - place.bottom / canvas.height * 2).toFloat()
        program.draw(texture, l, t, r, b, texMatrix, transfer, fullRange)
    }

    private companion object {
        const val TAG = "Compositor"
    }
}
