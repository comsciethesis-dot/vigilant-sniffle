package com.vedit.engine.render

import android.content.ContentResolver
import android.net.Uri
import android.os.Handler
import com.vedit.core.model.PackedAlpha
import com.vedit.core.model.VLog
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.visual.VisualGeometry
import com.vedit.engine.render.decode.PhotoTextures
import com.vedit.engine.render.decode.Transfer
import com.vedit.engine.render.decode.VideoClipDecoder
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.gl.LayerProgram
import com.vedit.engine.render.gl.VideoPrograms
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
    /** Decoded from the media's proxy file (PRV-08) rather than the original. */
    val proxy: Boolean = false,
    /** A packed-alpha video (AI-06): upright picture coordinates to its alpha's texture coordinates; null otherwise. */
    val uprightToMatte: FloatArray? = null,
    /**
     * Body effects (FX-15): a clip whose packed alpha is only its person matte draws its whole picture with [program];
     * this program draws the matte (the person, premultiplied) for the effects. Null otherwise.
     */
    val matteProgram: LayerProgram? = null,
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
    private val videoPrograms = VideoPrograms(egl)
    private val decoders = HashMap<String, VideoClipDecoder>()
    /** The file each open decoder reads: the original's URI or its proxy's. */
    private val decoderUris = HashMap<String, String>()
    /** Proxy files that failed to decode; their originals are used instead (the proxy is remade later). */
    val failedProxies = HashSet<String>()
    /** Time spent in decoders since the compositor last reset it (adaptive resolution, PRV-07). */
    var decodeNanos = 0L
    /** Pictures drawn from proxies since the compositor last reset it (PRV-10). */
    var proxied = 0
    private val photos = PhotoTextures(resolver)
    /** Media that failed to decode during this session, with the decoder's reason. */
    val failed = HashMap<String, String>()
    private var prepared: Set<String> = emptySet()

    /** Decodes [layer]'s picture for this moment, or null if the decoder has no frame yet. */
    fun sourceFor(layer: VisualLayer, p: RenderProject, scale: Float): LayerSource? {
        if (layer.kind == ClipKind.VIDEO) {
            val proxy = p.proxies[layer.media.id]?.takeIf { it.uri !in failedProxies }
            val uri = proxy?.uri ?: layer.media.uri
            if (decoderUris[layer.clipId] != uri) decoders.remove(layer.clipId)?.close()
            val started = System.nanoTime()
            val d = try {
                decoders.getOrPut(layer.clipId) { open(uri).also { decoderUris[layer.clipId] = uri } }.takeIf { it.frameAt(layer.sourceUs) }
            } catch (e: IOException) {
                if (proxy == null) throw e
                // A damaged proxy is never a reason not to show the clip: the original is decoded instead.
                VLog.w(TAG, "Proxy of ${layer.media.displayName} failed, using the original: ${e.message}")
                failedProxies += proxy.uri
                decoders.remove(layer.clipId)?.close()
                return sourceFor(layer, p, scale)
            } finally {
                decodeNanos += System.nanoTime() - started
            }
            if (d == null) return null
            if (proxy != null) proxied++
            val m = layer.media.metadata
            val rotation = Fit.normalizeRotation(m.rotationDegrees)
            val (w, h) = VisualGeometry.upright(m.width ?: p.canvas.width, m.height ?: p.canvas.height, rotation)
            val packed = m.packedAlpha
            if (packed != null) {
                // AI-06: the picture and its alpha share one coded frame; the program reads both halves.
                val along = 2 * (if (packed == PackedAlpha.BELOW) m.height ?: h else m.width ?: w)
                val picture = d.texMatrix(rotation, TexCoords.packed(packed, false, along))
                val matte = d.texMatrix(rotation, TexCoords.packed(packed, true, along))
                // FX-15: the whole picture shows; the matte is drawn only for body effects.
                if (layer.bodyMatte) return LayerSource(videoPrograms.forTransfer(Transfer.SDR), d.texture, picture, w, h, Transfer.SDR, d.fullRange, proxy != null, matte, videoPrograms.packedAlpha())
                return LayerSource(videoPrograms.packedAlpha(), d.texture, picture, w, h, Transfer.SDR, d.fullRange, proxy != null, matte)
            }
            return LayerSource(videoPrograms.forTransfer(d.transfer), d.texture, d.texMatrix(rotation), w, h, d.transfer, d.fullRange, proxy != null)
        }
        if (layer.kind == ClipKind.COLOR) {
            // A colour clip (PRJ-23): one pixel of its colour, stretched over its canvas-sized picture.
            val m = layer.media.metadata
            val tex = photos.solid(layer.media.id, layer.color ?: com.vedit.core.model.CanvasColor.BLACK)
            return LayerSource(photo, tex.texture, TexCoords.photo(), m.width ?: p.canvas.width, m.height ?: p.canvas.height, Transfer.SDR, false)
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

    private fun open(uri: String) = VideoClipDecoder(resolver, Uri.parse(uri), callbacks)

    /** Closes the decoders of clips not in [shown] and not prepared for what comes next. */
    fun retire(shown: Set<String>) {
        val keep = shown + prepared
        decoders.keys.filter { it !in keep }.forEach { decoders.remove(it)?.close() }
    }

    /**
     * During playback: opens decoders for videos in [soon] (clips about to start) and decodes their first
     * frame, so cuts don't stall. Within the decoder budget only.
     */
    fun prepare(soon: List<VisualLayer>, proxies: Map<String, ProxyRef> = emptyMap()) {
        val fresh = soon.filter { it.kind == ClipKind.VIDEO && it.clipId !in decoders }
        prepared = fresh.map { it.clipId }.toSet() + prepared.filter { it in decoders }
        for (layer in fresh) {
            if (decoders.size >= budget.maxDecoders) break
            val uri = proxies[layer.media.id]?.uri?.takeIf { it !in failedProxies } ?: layer.media.uri
            try {
                val d = open(uri)
                decoders[layer.clipId] = d
                decoderUris[layer.clipId] = uri
                d.frameAt(layer.sourceUs)
            } catch (e: IOException) {
                if (uri == layer.media.uri) fail(layer, e.message ?: "It could not be decoded.")
                else { failedProxies += uri; decoders.remove(layer.clipId)?.close(); decoderUris.remove(layer.clipId) }
            }
        }
    }

    /** Frees decoders and photo textures (DEV-05); they are recreated when needed. */
    fun releaseCaches() {
        decoders.values.forEach { it.close() }
        decoders.clear()
        decoderUris.clear()
        prepared = emptySet()
        photos.clear()
    }

    fun release() {
        releaseCaches()
        videoPrograms.release()
    }

    private companion object {
        const val TAG = "LayerSources"
    }
}
