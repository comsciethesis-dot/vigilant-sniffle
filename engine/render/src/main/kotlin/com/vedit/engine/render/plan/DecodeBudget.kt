package com.vedit.engine.render.plan

import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.model.timeline.ClipKind

/**
 * Hardware decode throughput, measured on the device at runtime (CLAUDE.md "Detect, don't assume").
 * DEVICE_REPORT.txt shows each MediaTek decoder advertising one 3840×2160@60 performance point, which
 * is the total budget: "max instances: 15" is how many decoders may exist, not how many can keep up.
 */
data class DecodeBudget(
    /** Pixels per second the hardware decoders can produce in total. */
    val pixelsPerSecond: Long,
    /** Most decoders the preview keeps open at once. */
    val maxDecoders: Int,
) {
    companion object {
        /** Used only when the device reports no performance point: 1080p at 60 fps. */
        val FALLBACK = DecodeBudget(1920L * 1080 * 60, 2)
    }
}

/** How much decoding a moment of the timeline needs during playback, against the [DecodeBudget]. */
data class DecodeLoad(val pixelsPerSecond: Long, val decoders: Int) {
    fun exceeds(budget: DecodeBudget): Boolean = pixelsPerSecond > budget.pixelsPerSecond || decoders > budget.maxDecoders
}

object DecodeLoads {
    /** Frame rate assumed for a video whose file doesn't report one. */
    const val ASSUMED_FPS = 30.0

    /**
     * The load of playing [layers] together: each video is decoded at its own frame rate and size
     * (every frame must be decoded in order, even when the project rate is lower). Photos cost nothing
     * once uploaded. A video played from its proxy ([proxies], PRV-08) costs the proxy's size.
     */
    fun of(layers: List<VisualLayer>, proxies: Map<String, ProxyRef> = emptyMap()): DecodeLoad {
        val videos = layers.filter { it.kind == ClipKind.VIDEO }
        val pixels = videos.sumOf { layer ->
            val m = layer.media.metadata
            val proxy = proxies[layer.media.id]
            val w = (proxy?.width ?: m.width ?: 0).toLong()
            val h = (proxy?.height ?: m.height ?: 0).toLong()
            val fps = m.frameRate?.takeIf { it > 0 } ?: ASSUMED_FPS
            // A packed-alpha video (AI-06) decodes its picture and its alpha in each frame: twice the pixels.
            val packed = if (proxy == null && m.packedAlpha != null) 2 else 1
            (w * h * fps * packed).toLong()
        }
        return DecodeLoad(pixels, videos.size)
    }
}
