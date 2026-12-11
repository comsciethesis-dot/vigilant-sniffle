package com.vedit.engine.render

import android.content.ContentResolver
import android.net.Uri
import android.os.Handler
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.visual.VisualGeometry
import com.vedit.engine.render.decode.PhotoTextures
import com.vedit.engine.render.decode.Transfer
import com.vedit.engine.render.decode.VideoClipDecoder
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.Shaders
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.Fit
import com.vedit.engine.render.plan.TexCoords
import com.vedit.engine.render.plan.VisualLayer
import java.io.IOException

/** A decoded picture ready to draw: its texture, program and the matrix to its upright picture. */
internal class LayerSource(
    val program: LayerProgram,
    val texture: Int,
    /** Upright picture coordinates (0..1, y down) to texture coordinates. */
    val uprightToTexture: FloatArray,
    val pictureWidth: Int,
    val pictureHeight: Int,
    val transfer: Transfer,
    val fullRange: Boolean,
)

/**
 * The pictures the [Compositor] draws (PRV-01, DEV-05): one hardware decoder per visible video clip, photo
 * textures, and the programs that sample them (SDR, or HDR tone mapping). Decoders for clips no longer shown
 * are closed; decode failures are remembered with their reason. GL thread only.
 */
internal class LayerSources(
    private val egl: EglCore,
    private val resolver: ContentResolver,
    private val callbacks: Handler,
    private val budget: DecodeBudget,
    /** The photo program, shared with the compositor. */
    private val photo: LayerProgram,
) {
    private val sdr = LayerProgram.external(Shaders.VIDEO_SDR)
    /** HDR programs compile on first use; a missing GL_EXT_YUV_target falls back to the RGB path. */
    private var hdrYuv: LayerProgram? = null
    private var hdrRgb: LayerProgram? = null
    private var hdrYuvFailed = !egl.extensions.contains("GL_EXT_YUV_target")
    private val decoders = HashMap<String, VideoClipDecoder>()
    private val photos = PhotoTextures(resolver)
    /** Media that failed to decode during this session, with the decoder's reason. */
    val failed = HashMap<String, String>()
    private var prepared: Set<String> = emptySet()

    /** Decodes [layer]'s picture for this moment, or null if the decoder has no frame yet. */
    fun sourceFor(layer: VisualLayer, p: RenderProject, scale: Float): LayerSource? {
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

    /** [layer]'s media can't be decoded: remember why and close its decoder. */
    fun fail(layer: VisualLayer, reason: String) {
        failed[layer.media.id] = reason
        decoders.remove(layer.clipId)?.close()
    }

    /** Closes the decoders of clips not in [shown] and not prepared for what comes next. */
    fun retire(shown: Set<String>) {
        val keep = shown + prepared
        decoders.keys.filter { it !in keep }.forEach { decoders.remove(it)?.close() }
    }

    /**
     * During playback: opens decoders for videos in [soon] (clips about to start) and decodes their first
     * frame, so cuts don't stall. Within the decoder budget only.
     */
    fun prepare(soon: List<VisualLayer>) {
        val fresh = soon.filter { it.kind == ClipKind.VIDEO && it.clipId !in decoders }
        prepared = fresh.map { it.clipId }.toSet() + prepared.filter { it in decoders }
        for (layer in fresh) {
            if (decoders.size >= budget.maxDecoders) break
            try {
                val d = VideoClipDecoder(resolver, Uri.parse(layer.media.uri), callbacks)
                decoders[layer.clipId] = d
                d.frameAt(layer.sourceUs)
            } catch (e: IOException) {
                fail(layer, e.message ?: "It could not be decoded.")
            }
        }
    }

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
        const val TAG = "LayerSources"
    }
}
