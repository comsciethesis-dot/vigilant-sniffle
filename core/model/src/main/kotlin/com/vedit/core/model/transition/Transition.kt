package com.vedit.core.model.transition

import com.vedit.core.model.keyframe.Easing
import kotlinx.serialization.Serializable

/**
 * A transition at the cut between two touching clips of one video track (FX-08, schema v11). It is stored on the
 * track and names both clips, so a split, move or delete that separates them simply drops it ([Transitions.prune]).
 *
 * The transition is centred on the cut and keeps the timeline's length (owner decision 2026-12-11, DECISIONS.md):
 * for [durationUs] both clips show at once, the outgoing one running past its end and the incoming one starting
 * before its start, using footage beyond their edges where the source has it and holding the edge frame where it
 * doesn't ([TransitionTiming.held]). [easing] shapes the progress (no custom curve). [values] are the settings of
 * [typeId]'s [TransitionDef] by key. With [audioCrossfade], the sound linked to the two clips crossfades over the
 * same span ([TransitionAudio]).
 */
@Serializable
data class Transition(
    val fromClipId: String,
    val toClipId: String,
    val typeId: String,
    val durationUs: Long,
    val easing: Easing = Easing.EASE_IN_OUT,
    val values: Map<String, Double> = emptyMap(),
    val audioCrossfade: Boolean = true,
) {
    /** The kind of transition, or null for an id this version doesn't know (it then draws as a plain cut). */
    val def: TransitionDef? get() = TransitionRegistry.byId(typeId)

    /** [values] completed with the defaults and clamped to each setting's range. */
    fun settings(): Map<String, Double> = def?.normalized(values) ?: values

    /** Progress (0..1) after easing, for a raw time fraction [x]. */
    fun eased(x: Double): Double = easing.curve(null).progress(x).coerceIn(0.0, 1.0)

    /** A number that depends only on the transition's clips, for random patterns (dissolve, glitch). */
    val seed: Int get() = (fromClipId + "|" + toClipId).hashCode() and 0x7fffffff
}
