package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.audio.ChannelMode

/**
 * Sound edits (AUD-03, AUD-05, AUD-06, M4 Part A), each one pure edit and so one undo step. A video's sound is
 * the audio clip linked to it (TL-25), so a selected video edits its linked sound.
 */
object AudioEdits {

    /** The audio clips that carry the sound of [clipIds]: audio clips themselves, and the sound linked to videos. */
    fun soundClips(t: Timeline, clipIds: Collection<String>): List<Clip> {
        val out = LinkedHashMap<String, Clip>()
        for (id in clipIds) {
            val c = t.clip(id) ?: continue
            when (c.kind) {
                ClipKind.AUDIO -> out[c.id] = c
                ClipKind.VIDEO -> c.linkId?.let { link ->
                    t.allClips().filter { (_, o) -> o.kind == ClipKind.AUDIO && o.linkId == link }.forEach { (_, o) -> out[o.id] = o }
                }
                else -> Unit
            }
        }
        return out.values.toList()
    }

    /** Volume (AUD-03) at the playhead [atUs], into the keyframe there when the clip has volume keyframes (KF-04). */
    fun setVolume(t: Timeline, fm: FrameMath, clipIds: Collection<String>, atUs: Long, volume: Double): EditResult {
        val sound = soundClips(t, clipIds)
        if (sound.isEmpty()) return rejected(NO_SOUND)
        return KeyframeEdits.setVolumeAt(t, fm, sound.map { it.id }, atUs, volume)
    }

    /**
     * Fade in and fade out (AUD-03): either can be left as it is (null). Each is put on the frame grid and
     * limited to half the clip, so the two never overlap.
     */
    fun setFades(t: Timeline, fm: FrameMath, clipIds: Collection<String>, fadeInUs: Long? = null, fadeOutUs: Long? = null): EditResult {
        val sound = soundClips(t, clipIds)
        if (sound.isEmpty()) return rejected(NO_SOUND)
        t.lockedReason(t.trackIdsOf(sound.map { it.id }))?.let { return rejected(it) }
        fun fit(c: Clip, us: Long): Long = fm.timeOf(fm.nearestFrame(us.coerceAtLeast(0))).coerceAtMost(c.durationUs / 2)
        return applied(ClipEdits.mapClips(t, sound.map { it.id }.toSet()) { c ->
            c.copy(fadeInUs = fadeInUs?.let { fit(c, it) } ?: c.fadeInHeardUs, fadeOutUs = fadeOutUs?.let { fit(c, it) } ?: c.fadeOutHeardUs)
        })
    }

    /** Channels (AUD-06): Stereo, Mono mix, Left only or Right only. */
    fun setChannels(t: Timeline, clipIds: Collection<String>, mode: ChannelMode): EditResult {
        val sound = soundClips(t, clipIds)
        if (sound.isEmpty()) return rejected(NO_SOUND)
        t.lockedReason(t.trackIdsOf(sound.map { it.id }))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, sound.map { it.id }.toSet()) { it.copy(channels = mode) })
    }

    /**
     * Extract audio (AUD-05) from the video clip [videoClipId] whose file has sound ([hasSound]): its sound becomes
     * a new audio clip of its own (not linked), on the same frames and reading the same part of the file at the same
     * speed, directly below the video tracks: on the top audio track if it is free there, otherwise on a new audio
     * track at the top of the audio tracks. The new clip keeps the sound's volume, fades, keyframes and channels,
     * so it sounds the same. The video's own sound (its linked audio clips) is set to 0%, with its volume keyframes
     * removed; the owner can turn it up again with Volume. The new clip is selected.
     */
    fun extract(t: Timeline, videoClipId: String, hasSound: Boolean): EditResult {
        val video = t.clip(videoClipId) ?: return rejected("That clip no longer exists.")
        if (video.kind != ClipKind.VIDEO) return rejected("Select a video clip to extract its sound.")
        if (video.frozen) return rejected("A freeze frame has no sound to extract.")
        if (!hasSound) return rejected("This video has no sound this phone can play.")
        val own = soundClips(t, listOf(videoClipId))
        t.lockedReason(t.trackIdsOf(own.map { it.id } + videoClipId))?.let { return rejected(it) }
        val gen = t.ids()
        val template = own.firstOrNull { it.startUs == video.startUs && it.endUs == video.endUs }
        val extracted = (template ?: Clip(
            id = "", mediaId = video.mediaId, kind = ClipKind.AUDIO, startUs = video.startUs, endUs = video.endUs,
            sourceInUs = video.sourceInUs, sourceDurationUs = video.sourceDurationUs, speedPercent = video.speedPercent, speedCurve = video.speedCurve, keepPitch = video.keepPitch,
        )).copy(id = gen.clip(), linkId = null, kind = ClipKind.AUDIO, mediaId = video.mediaId, startUs = video.startUs, endUs = video.endUs,
            sourceInUs = video.sourceInUs, sourceDurationUs = video.sourceDurationUs, speedPercent = video.speedPercent, speedCurve = video.speedCurve, keepPitch = video.keepPitch)
        val muted = ClipEdits.mapClips(t, own.map { it.id }.toSet()) { it.copy(volume = 0.0, keyframes = emptyList()) }
        val placed = placeBelowVideo(muted, extracted, gen)
        return applied(gen.commit(placed), setOf(extracted.id))
    }

    /**
     * Audio › Extract (AUD-05): the sound of a picked video file only, at the playhead [atUs], on the first audio
     * track with room (or a new one). [durationUs] is the file's length.
     */
    fun addSoundOf(t: Timeline, fm: FrameMath, mediaId: String, durationUs: Long?, hasSound: Boolean, atUs: Long): EditResult {
        if (!hasSound) return rejected("This video has no sound this phone can play.")
        return ClipPlacement.addMedia(t, fm, MediaSource(mediaId, com.vedit.core.model.MediaType.AUDIO, durationUs, hasAudio = true), atUs)
    }

    /** [clip] on the top audio track when it is free and unlocked there, else on a new audio track above the others. */
    internal fun placeBelowVideo(t: Timeline, clip: Clip, gen: IdGen): Timeline {
        val top = t.tracksOf(TrackKind.AUDIO).firstOrNull()
        if (top != null && !top.locked && top.overlapping(clip.startUs, clip.endUs) == null) {
            return t.replaceTracks(mapOf(top.id to top.copy(clips = top.clips + clip).sorted()))
        }
        val (withTrack, track) = t.withNewTrack(TrackKind.AUDIO, gen)
        val list = withTrack.tracks.filterNot { it.id == track.id }.toMutableList()
        val firstAudio = list.indexOfFirst { it.kind == TrackKind.AUDIO }.let { if (it < 0) list.size else it }
        list.add(firstAudio, track.copy(clips = listOf(clip)))
        return withTrack.copy(tracks = list)
    }

    /** What a sound edit says when nothing selected has sound. */
    const val NO_SOUND = "Select a clip with sound first."
}
