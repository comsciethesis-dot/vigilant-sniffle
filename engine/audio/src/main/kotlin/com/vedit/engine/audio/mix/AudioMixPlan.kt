package com.vedit.engine.audio.mix

import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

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
)

/**
 * Which audio clips sound in a block of samples (AUD-01, AUD-02, TL-04): every clip on an unmuted
 * audio track, including the linked sound of videos (which lives on audio tracks). Pure, so preview and
 * export (Part C) mix exactly the same clips.
 */
object AudioMixPlan {
    fun segments(t: Timeline, firstSample: Long, frames: Int, unavailable: Set<String> = emptySet()): List<MixSegment> {
        val blockEnd = firstSample + frames
        val out = mutableListOf<MixSegment>()
        for (track in t.tracks) {
            if (track.kind != TrackKind.AUDIO || track.muted) continue
            for (clip in track.clips) {
                if (clip.mediaId in unavailable) continue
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
                )
            }
        }
        return out
    }

    /** True if anything on the timeline can be heard; otherwise playback runs on the system clock. */
    fun hasAudibleAudio(t: Timeline, unavailable: Set<String> = emptySet()): Boolean =
        t.tracks.any { tr -> tr.kind == TrackKind.AUDIO && !tr.muted && tr.clips.any { it.mediaId !in unavailable } }
}
