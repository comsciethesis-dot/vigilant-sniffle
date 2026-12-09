package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.audio.AudioEffects

/**
 * Voiceover (AUD-07): where a recording goes on the timeline, and the one undoable edit that puts it there.
 *
 * Timing: the recorder reports the timeline time of its first sample ([firstSampleUs], from the microphone's and
 * the speaker's timestamps, so the input delay is taken out). The clip starts on the first frame at or after both
 * the playhead where recording started and that first sample, and reads the file from the matching point, so each
 * sample lands at the timeline time it was spoken at, within a frame.
 */
object RecordingEdits {

    /** Where a take sits: on the timeline from [startUs] for [durationUs], reading the file from [sourceInUs]. */
    data class Placement(val startUs: Long, val sourceInUs: Long, val durationUs: Long) {
        val endUs: Long get() = startUs + durationUs
    }

    /**
     * The placement of a take of [frames] samples at [sampleRate] whose first sample was heard at timeline time
     * [firstSampleUs] (null if the timestamps never came: then at [playheadUs], uncompensated). Null if the take is
     * shorter than one frame. The clip never reads past the file's end ([fileDurationUs]).
     */
    fun place(fm: FrameMath, playheadUs: Long, firstSampleUs: Long?, frames: Long, sampleRate: Int): Placement? {
        val r0 = firstSampleUs ?: playheadUs
        val from = maxOf(playheadUs, r0)
        val startFrame = fm.frameOf(from).let { if (fm.timeOf(it) == from) it else it + 1 }
        val start = fm.timeOf(startFrame)
        val sourceIn = start - r0
        val fileUs = fileDurationUs(frames, sampleRate)
        var count = fm.frameOf(r0 + fileUs) - startFrame
        while (count > 0 && sourceIn + fm.maxSpanUs(count) > fileUs) count--
        if (count <= 0) return null
        return Placement(start, sourceIn, fm.timeOf(startFrame + count) - start)
    }

    /** Length in microseconds of [frames] samples at [sampleRate], rounded down. */
    fun fileDurationUs(frames: Long, sampleRate: Int): Long = Math.floorDiv(Math.multiplyExact(frames, 1_000_000L), sampleRate.toLong())

    /**
     * The audio track a recording starting at [startUs] grows on while it is being made: the topmost unlocked audio
     * track that is empty from [startUs] on, or null when a new track is needed.
     */
    fun trackFor(t: Timeline, startUs: Long): String? =
        t.tracksOf(TrackKind.AUDIO).firstOrNull { tr -> !tr.locked && tr.clips.none { it.endUs > startUs } }?.id

    /**
     * Adds the take of [mediaId] (a file of [fileDurationUs]) at [p]: on [preferredTrackId] if it is free there,
     * else on another free unlocked audio track, else on a new audio track at the bottom. The new clip is selected.
     */
    fun add(t: Timeline, mediaId: String, fileDurationUs: Long, p: Placement, preferredTrackId: String?): EditResult {
        val gen = t.ids()
        val clip = Clip(
            id = gen.clip(), mediaId = mediaId, kind = ClipKind.AUDIO, startUs = p.startUs, endUs = p.endUs,
            sourceInUs = p.sourceInUs, sourceDurationUs = fileDurationUs,
            // A new voiceover lowers the other sounds while it plays (AUD-11, owner, M4 Part B).
            effects = AudioEffects.VOICEOVER,
        )
        val free = t.tracksOf(TrackKind.AUDIO).filter { !it.locked && it.overlapping(p.startUs, p.endUs) == null }
        val track = free.firstOrNull { it.id == preferredTrackId } ?: free.firstOrNull()
        val placed = if (track != null) {
            t.replaceTracks(mapOf(track.id to track.copy(clips = track.clips + clip).sorted()))
        } else {
            val (withTrack, created) = t.withNewTrack(TrackKind.AUDIO, gen)
            withTrack.replaceTracks(mapOf(created.id to created.copy(clips = listOf(clip))))
        }
        return applied(gen.commit(placed), setOf(clip.id))
    }
}
