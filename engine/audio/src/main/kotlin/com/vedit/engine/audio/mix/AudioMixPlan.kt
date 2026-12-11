package com.vedit.engine.audio.mix

import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.transition.TransitionAudio

/** The internal audio format (CLAUDE.md): 48 kHz stereo float. Sample ↔ time conversion, integer maths. */
object AudioTime {
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 2

    /** The first sample at or after [us]. */
    fun sampleAt(us: Long): Long = -Math.floorDiv(-Math.multiplyExact(us, SAMPLE_RATE.toLong()), 1_000_000L)

    /** Timeline time of sample [n] (rounded down to the microsecond). */
    fun timeOf(n: Long): Long = Math.floorDiv(Math.multiplyExact(n, 1_000_000L), SAMPLE_RATE.toLong())
}

/** Part of one audio clip that sounds inside a mix block. */
data class MixSegment(
    val clipId: String,
    val mediaId: String,
    /** First frame of the block this clip fills. */
    val offset: Int,
    val frames: Int,
    /** Source time of the clip's first frame in this block. */
    val sourceUs: Long,
    /** True if this block starts the clip partway (playback began inside it, or after a seek). */
    val clipStartsInBlock: Boolean,
    /** The clip's speed (VID-09) and whether its sound keeps its pitch. */
    val speedPercent: Int = 100,
    val keepPitch: Boolean = true,
    /** The clip, for its gain (volume, fades, volume keyframes) and channels (AUD-03, AUD-04, AUD-06). */
    val clip: Clip? = null,
)

/**
 * Which audio clips sound in a block of samples (AUD-01, AUD-02, TL-04, TL-05). Pure, so preview and export mix
 * exactly the same clips. The rules ([audible]):
 * - Only audio tracks make sound (a video's sound is its linked audio clip, TL-25).
 * - A muted audio track is silent, always ("mute wins").
 * - While any audio track is soloed, only soloed audio tracks are heard.
 * - A muted video track (the main track's speaker button, CapCut's "Mute clip audio") silences the sound linked
 *   to its clips; an extracted sound is not linked, so it still plays.
 * - A clip at 0% without volume keyframes is silent and isn't decoded at all.
 */
object AudioMixPlan {
    fun segments(t: Timeline, firstSample: Long, frames: Int, unavailable: Set<String> = emptySet()): List<MixSegment> {
        val blockEnd = firstSample + frames
        val out = mutableListOf<MixSegment>()
        val rules = Rules(t)
        // Transitions' sound crossfades (FX-09), exactly as the mixer plays them.
        for (track in TransitionAudio.apply(t).tracks) {
            if (!rules.trackAudible(track)) continue
            for (clip in track.clips) {
                if (clip.mediaId in unavailable || !rules.clipAudible(clip)) continue
                val cs = AudioTime.sampleAt(clip.startUs)
                val ce = AudioTime.sampleAt(clip.endUs)
                val from = maxOf(cs, firstSample)
                val to = minOf(ce, blockEnd)
                if (from >= to) continue
                out += MixSegment(
                    clipId = clip.id,
                    mediaId = clip.mediaId,
                    offset = (from - firstSample).toInt(),
                    frames = (to - from).toInt(),
                    sourceUs = clip.sourceTimeAt(AudioTime.timeOf(from).coerceAtLeast(clip.startUs)),
                    clipStartsInBlock = from == cs,
                    speedPercent = clip.speedPercent,
                    keepPitch = clip.keepPitch,
                    clip = clip,
                )
            }
        }
        return out
    }

    /** True if the clip [clipId] on [t] is heard by the rules above (whatever its volume at a moment). */
    fun audible(t: Timeline, clipId: String): Boolean {
        val track = t.trackOf(clipId) ?: return false
        val rules = Rules(t)
        return rules.trackAudible(track) && rules.clipAudible(t.clip(clipId)!!)
    }

    /** The audio clips of [t] that are not heard (muted, outside the solo, or at 0%): the timeline greys their waveform. */
    fun silentClips(t: Timeline): Set<String> {
        val rules = Rules(t)
        return t.tracks.filter { it.kind == TrackKind.AUDIO }.flatMap { tr ->
            tr.clips.filter { !rules.trackAudible(tr) || !rules.clipAudible(it) }.map { it.id }
        }.toSet()
    }

    /** True if anything on the timeline can be heard; otherwise playback runs on the system clock. */
    fun hasAudibleAudio(t: Timeline, unavailable: Set<String> = emptySet()): Boolean {
        val rules = Rules(t)
        return t.tracks.any { tr -> rules.trackAudible(tr) && tr.clips.any { it.mediaId !in unavailable && rules.clipAudible(it) } }
    }

    internal class Rules(t: Timeline) {
        val anySolo = t.tracks.any { it.kind == TrackKind.AUDIO && it.solo }
        val mutedLinks: Set<String> = t.tracks.filter { it.kind == TrackKind.VIDEO && it.muted }
            .flatMap { tr -> tr.clips.mapNotNull { it.linkId } }.toSet()

        fun trackAudible(track: Track): Boolean =
            track.kind == TrackKind.AUDIO && !track.muted && (!anySolo || track.solo)

        fun clipAudible(clip: Clip): Boolean =
            (clip.linkId == null || clip.linkId !in mutedLinks) && !(clip.keyframes.isEmpty() && clip.volume == 0.0)
    }
}
