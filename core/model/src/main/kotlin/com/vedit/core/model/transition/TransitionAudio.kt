package com.vedit.core.model.transition

import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.Speed
import com.vedit.core.model.timeline.SpeedCurves
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A sound crossfade on one clip (FX-09): an equal-power rise over `[inStartUs, inEndUs)` and fall over
 * `[outStartUs, outEndUs)`, each null when absent. Each curve reaches silence exactly at the clip's edge, so
 * nothing clicks, and the two clips together keep an even loudness (cos² + sin² = 1) where both have footage.
 */
data class Crossfade(
    val inStartUs: Long? = null,
    val inEndUs: Long? = null,
    val outStartUs: Long? = null,
    val outEndUs: Long? = null,
) {
    fun gainAt(timeUs: Long): Double {
        var g = 1.0
        if (inStartUs != null && inEndUs != null && inEndUs > inStartUs && timeUs < inEndUs) {
            val p = ((timeUs - inStartUs).toDouble() / (inEndUs - inStartUs)).coerceIn(0.0, 1.0)
            g *= sin(PI / 2 * p)
        }
        if (outStartUs != null && outEndUs != null && outEndUs > outStartUs && timeUs >= outStartUs) {
            val p = ((timeUs - outStartUs).toDouble() / (outEndUs - outStartUs)).coerceIn(0.0, 1.0)
            g *= cos(PI / 2 * p)
        }
        return g
    }
}

/**
 * The sound of transitions (FX-09): the copy of the timeline the mixer plays, for preview and export alike. For every
 * transition with its sound crossfade on, the sound linked to the outgoing clip (its audio clip that ends at the cut)
 * runs on past the cut and fades out over the transition, and the sound linked to the incoming clip starts before
 * the cut and fades in. Each runs only as far as its source has footage; where it has none, it stops at the cut and
 * its fade is shorter. The transition's crossfade replaces the clip's own fade at that edge. Nothing is saved.
 */
object TransitionAudio {
    /** [t] with the crossfades applied, or [t] itself when there are none. */
    fun apply(t: Timeline): Timeline {
        val changes = HashMap<String, Clip>()
        for (track in t.tracks) {
            if (track.kind != TrackKind.VIDEO || track.transitions.isEmpty()) continue
            for (p in Transitions.placed(track)) {
                // On a cut inside one continuous video the sound already runs on unbroken: nothing to cross.
                if (!p.transition.audioCrossfade || Transitions.continuous(p)) continue
                val cut = p.cutUs
                val outLink = p.from.linkId
                val inLink = p.to.linkId
                for (audio in t.tracks) {
                    if (audio.kind != TrackKind.AUDIO) continue
                    for (c0 in audio.clips) {
                        if (outLink != null && c0.linkId == outLink && c0.endUs == cut) {
                            val c = changes[c0.id] ?: c0
                            val ext = minOf(p.endUs - cut, Transitions.spareAfterUs(c0))
                            val end = cut + ext
                            changes[c0.id] = c.copy(
                                endUs = end,
                                fadeOutUs = 0,
                                crossfade = (c.crossfade ?: Crossfade()).copy(outStartUs = p.startUs, outEndUs = end),
                            )
                        }
                        if (inLink != null && c0.linkId == inLink && c0.startUs == cut) {
                            val c = changes[c0.id] ?: c0
                            val ext = minOf(cut - p.startUs, Transitions.spareBeforeUs(c0))
                            val start = cut - ext
                            val back = if (c0.isMoving) Speed.sourceSpanCeil(ext, c0.startPercent) else 0
                            changes[c0.id] = c.copy(
                                startUs = start,
                                sourceInUs = maxOf(0L, c.sourceInUs - back),
                                fadeInUs = 0,
                                keyframes = c.keyframes.map { k: Keyframe -> k.copy(offsetUs = k.offsetUs + ext) },
                                speedCurve = c.speedCurve?.let { SpeedCurves.shifted(it, -ext) },
                                crossfade = (c.crossfade ?: Crossfade()).copy(inStartUs = start, inEndUs = p.endUs),
                            )
                        }
                    }
                }
            }
        }
        if (changes.isEmpty()) return t
        return t.copy(tracks = t.tracks.map { tr ->
            if (tr.kind != TrackKind.AUDIO || tr.clips.none { it.id in changes }) tr
            else tr.copy(clips = tr.clips.map { changes[it.id] ?: it })
        })
    }
}
