package com.vedit.core.model.timeline

/**
 * Reduce noise (AI-10): the cleaned copy of clip [clipId]'s sound (file [mediaId], [fileDurationUs] long, starting at
 * the clip's source in-point) goes on an audio track under the same stretch of the timeline, with the clip's speed,
 * volume and fades, linked to the clip so they move together; the original clip is muted, never deleted, so its sound
 * can be brought back by raising its volume. The clip's volume keyframes move to the cleaned copy. One edit; the new clip is selected.
 */
object CleanedSoundEdits {
    fun add(t: Timeline, clipId: String, mediaId: String, fileDurationUs: Long): EditResult {
        val clip = t.clip(clipId) ?: return rejected("The clip is no longer there.")
        if (clip.kind != ClipKind.AUDIO) return rejected("Only a clip's sound can be cleaned.")
        val gen = t.ids()
        val link = clip.linkId ?: gen.link()
        val cleaned = Clip(
            id = gen.clip(), mediaId = mediaId, kind = ClipKind.AUDIO, startUs = clip.startUs, endUs = clip.endUs,
            sourceInUs = 0, sourceDurationUs = fileDurationUs, linkId = link,
            speedPercent = clip.speedPercent, speedCurve = clip.speedCurve, keepPitch = clip.keepPitch,
            volume = clip.volume, fadeInUs = clip.fadeInUs, fadeOutUs = clip.fadeOutUs,
            // An audio clip's keyframes are its volume keyframes: they move to the cleaned sound.
            keyframes = clip.keyframes,
        )
        val muted = ClipEdits.mapClips(t, setOf(clip.id)) { it.copy(volume = 0.0, keyframes = emptyList(), linkId = link) }
        val free = muted.tracksOf(TrackKind.AUDIO).filter { !it.locked && it.overlapping(clip.startUs, clip.endUs) == null }
        val placed = free.firstOrNull()?.let { tr -> muted.replaceTracks(mapOf(tr.id to tr.copy(clips = tr.clips + cleaned).sorted())) }
            ?: muted.withNewTrack(TrackKind.AUDIO, gen).let { (withTrack, created) -> withTrack.replaceTracks(mapOf(created.id to created.copy(clips = listOf(cleaned)))) }
        return applied(gen.commit(placed), setOf(cleaned.id))
    }
}
