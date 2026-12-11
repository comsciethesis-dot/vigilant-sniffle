package com.vedit.engine.render

import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.model.timeline.ClipKind
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.DecodeLoads
import com.vedit.engine.render.plan.LayerProblem
import com.vedit.engine.render.plan.TransitionHold
import com.vedit.engine.render.plan.VisualLayer

/**
 * Which planned layers the compositor decodes for one frame, against the device's decode budget (PRV-01, FX-08,
 * PRV-08). Videos played from proxies count at the proxy's size. During preview playback ([hold]) a transition
 * that needs more than the budget holds one side still ([TransitionHold]). When more videos overlap than the
 * device can decode at once, the topmost are kept and the rest are reported (export refuses such a frame).
 */
internal object FrameLayers {
    class Chosen(val layers: List<VisualLayer>, val overBudget: Boolean, val simplified: Boolean)

    fun choose(
        planned: List<VisualLayer>,
        timeUs: Long,
        budget: DecodeBudget,
        proxies: Map<String, ProxyRef>,
        hold: Boolean,
        problems: MutableList<LayerProblem>,
    ): Chosen {
        var layers = planned
        var load = DecodeLoads.of(layers, proxies)
        var simplified = false
        if (hold && load.exceeds(budget) && layers.any { it.transition != null }) {
            val held = TransitionHold.apply(layers, timeUs)
            layers = held.layers
            load = TransitionHold.load(layers, held.heldClipIds, proxies)
            simplified = held.heldClipIds.isNotEmpty()
        }
        val videos = layers.filter { it.kind == ClipKind.VIDEO }
        if (videos.size > budget.maxDecoders) {
            val dropped = videos.dropLast(budget.maxDecoders)
            dropped.forEach { problems += LayerProblem(it.clipId, it.media.displayName, "more videos overlap here than this device can decode at once (${budget.maxDecoders}).") }
            val ids = dropped.map { it.clipId }.toSet()
            layers = layers.filter { it.clipId !in ids }
        }
        return Chosen(layers, load.exceeds(budget), simplified)
    }
}
