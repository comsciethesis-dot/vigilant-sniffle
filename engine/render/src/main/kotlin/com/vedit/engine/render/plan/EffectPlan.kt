package com.vedit.engine.render.plan

import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectDrive
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

/** An effect clip under the playhead, worked out for drawing (FX-01, FX-02). */
class ActiveEffect(
    val clipId: String,
    val trackId: String,
    /** The effect track's place in the timeline (0 = top). */
    val trackIndex: Int,
    val def: EffectDef,
    val drive: EffectDrive,
    val target: EffectTarget,
    /** The track the effect changes on its own (Main track only, One layer), or null for all layers below. */
    val layerTrackId: String?,
    val seed: Int,
    /** Effect time in seconds (continues across a split), for the particles. */
    val seconds: Double,
    /** The settings at this moment (colour tools read them directly, COL-01..COL-07, VID-11). */
    val values: Map<String, Double> = emptyMap(),
    /** An Adjust clip's LUT (COL-06), by its library id. */
    val lutId: String? = null,
)

/**
 * Where a frame's effects apply (FX-02 "Apply to"). [canvas] lists effects on everything below their track:
 * each with how many of the frame's draw items are drawn before it, in drawing order. [layers] lists, per
 * track, the effects applied to that track's picture alone before it is composited, in the order they apply.
 */
data class EffectFramePlan(
    val canvas: List<Pair<Int, ActiveEffect>>,
    val layers: Map<String, List<ActiveEffect>>,
) {
    fun canvasAt(position: Int): List<ActiveEffect> = canvas.filter { it.first == position }.map { it.second }
}

/**
 * Decides which effect clips draw at a moment and what each changes (FX-01, FX-02). Pure, so preview and
 * export make the same choices and the rules are unit-tested:
 *
 * - Effect clips on hidden tracks, disabled (unknown) effects and clips not under the playhead draw nothing.
 * - "All layers below": everything under the Effects track is composited first, then changed; layers above
 *   are drawn afterwards and never changed.
 * - "Main track only" and "One layer": only that track's picture is changed, before it is composited, and
 *   only if the track is below the Effects track; otherwise the effect changes nothing.
 * - Several effects stack in track order: the lowest Effects track applies first.
 */
object EffectPlanner {
    /** Effect clips drawing at [timeUs], lowest track first, for a canvas of [aspect] (width / height). */
    fun active(t: Timeline, timeUs: Long, aspect: Double): List<ActiveEffect> {
        val main = DropEdits.mainTrack(t)?.id
        val out = ArrayList<ActiveEffect>()
        for ((index, track) in t.tracks.withIndex()) {
            if (track.kind != TrackKind.EFFECT || track.hidden) continue
            val clip = track.clips.firstOrNull { it.covers(timeUs) } ?: continue
            val fx = clip.videoEffect ?: continue
            val (def, drive) = EffectRegistry.driveAt(clip, timeUs, aspect) ?: continue
            val layer = when (fx.target) {
                EffectTarget.ALL_BELOW -> null
                EffectTarget.MAIN_TRACK -> main
                EffectTarget.ONE_LAYER -> fx.targetTrackId
            }
            val seconds = (fx.timeOffsetUs + (timeUs - clip.startUs)) / 1_000_000.0
            val values = if (ColorDefs.isColorTool(def.id)) def.normalized(clip.valuesAt(timeUs).params) else emptyMap()
            out += ActiveEffect(clip.id, track.id, index, def, drive, fx.target, layer, fx.seed, seconds, values, fx.lutId)
        }
        return out.sortedByDescending { it.trackIndex }
    }

    /**
     * Tracks whose picture an effect moves (motion, distortion, split), so they may no longer hide the layers
     * below them: those layers are drawn too ([FramePlanner.plan], [DrawOrder.of]).
     */
    fun revealing(t: Timeline, active: List<ActiveEffect>): Set<String> {
        val index = t.tracks.withIndex().associate { (i, track) -> track.id to i }
        return active.filter { it.def.movesPicture && it.layerTrackId != null }
            .filter { (index[it.layerTrackId] ?: -1) > it.trackIndex }
            .mapNotNull { it.layerTrackId }
            .toSet()
    }

    /** Where each of [active] applies among the frame's [items] (bottom to top, as [DrawOrder.of] gives them). */
    fun plan(t: Timeline, active: List<ActiveEffect>, items: List<DrawItem>): EffectFramePlan {
        val index = t.tracks.withIndex().associate { (i, track) -> track.id to i }
        fun at(item: DrawItem) = index[item.trackId] ?: Int.MAX_VALUE
        val canvas = ArrayList<Pair<Int, ActiveEffect>>()
        val layers = LinkedHashMap<String, MutableList<ActiveEffect>>()
        for (fx in active) {
            val layer = fx.layerTrackId
            if (fx.target == EffectTarget.ALL_BELOW || layer == null) {
                if (fx.target == EffectTarget.ALL_BELOW) canvas += items.count { at(it) > fx.trackIndex } to fx
                continue
            }
            val layerIndex = index[layer] ?: continue
            if (layerIndex <= fx.trackIndex) continue
            layers.getOrPut(layer) { mutableListOf() } += fx
        }
        return EffectFramePlan(canvas.sortedBy { it.first }, layers)
    }
}
