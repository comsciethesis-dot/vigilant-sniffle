package com.vedit.engine.render.plan

import com.vedit.core.model.MediaItem
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.transition.Transitions

/**
 * Keeping the preview smooth through a transition (FX-08) when the device can't decode both clips at once, as with
 * two 4K 60 fps videos (the GT 50 Pro's decoders together manage one such stream). Preview only, during playback:
 * one side of the transition holds a still frame so a single decoder runs at a time. Before the cut the incoming
 * clip holds its first frame; from the cut on, the outgoing clip holds its last frame. Neither decoder ever seeks,
 * because each side holds exactly where it starts or stops playing. Export never does this: it draws every frame
 * of both sides however long that takes. The preview says when it is simplified (no silent substitution).
 */
object TransitionHold {
    /** [layers] with held sources, and the clip ids now held (their decoders don't advance). */
    data class Held(val layers: List<VisualLayer>, val heldClipIds: Set<String>)

    /** Holds one side of every transition in [layers] at [timeUs]; layers outside transitions are unchanged. */
    fun apply(layers: List<VisualLayer>, timeUs: Long): Held {
        val held = HashSet<String>()
        val out = layers.map { layer ->
            val side = layer.transition ?: return@map layer
            if (layer.kind != ClipKind.VIDEO) return@map layer
            val p = side.active.placed
            val beforeCut = timeUs < p.cutUs
            when {
                side.incoming && beforeCut -> { held += layer.clipId; layer.copy(sourceUs = p.to.sourceTimeAt(p.cutUs)) }
                !side.incoming && !beforeCut -> { held += layer.clipId; layer.copy(sourceUs = p.from.sourceTimeAt(p.cutUs - 1)) }
                // The side that plays keeps its normal mapping, so it carries straight on after the transition.
                side.incoming -> layer.copy(sourceUs = p.to.sourceTimeAt(timeUs))
                else -> layer.copy(sourceUs = p.from.sourceTimeAt(timeUs))
            }
        }
        return Held(out, held)
    }

    /**
     * Where to open the decoder of an [upcoming] layer during preview playback: when the transition into it would
     * need more decoding than [budget] with both clips playing, at the frame it will hold (its first), so playback
     * never decodes forward in a burst; otherwise unchanged.
     */
    fun prepareAt(t: Timeline, upcoming: VisualLayer, media: Map<String, MediaItem>, budget: DecodeBudget, proxies: Map<String, ProxyRef> = emptyMap()): VisualLayer {
        if (upcoming.kind != ClipKind.VIDEO) return upcoming
        val track = t.tracks.firstOrNull { it.id == upcoming.trackId } ?: return upcoming
        val p = Transitions.placed(track).firstOrNull { it.to.id == upcoming.clipId } ?: return upcoming
        val outgoing = media[p.from.mediaId] ?: return upcoming
        if (p.from.kind != ClipKind.VIDEO || !DecodeLoads.of(listOf(upcoming, upcoming.copy(clipId = p.from.id, media = outgoing)), proxies).exceeds(budget)) return upcoming
        return upcoming.copy(sourceUs = p.to.sourceTimeAt(p.cutUs))
    }

    /** The decoding [layers] need when the clips in [held] don't advance (their decoders stay open). */
    fun load(layers: List<VisualLayer>, held: Set<String>, proxies: Map<String, ProxyRef> = emptyMap()): DecodeLoad =
        DecodeLoad(DecodeLoads.of(layers.filter { it.clipId !in held }, proxies).pixelsPerSecond, DecodeLoads.of(layers).decoders)
}
