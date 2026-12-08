package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaType

/** What the timeline needs to know about a media item to place it. */
data class MediaSource(
    val mediaId: String,
    val type: MediaType,
    /** Source length; required for video and audio, ignored for images. */
    val durationUs: Long?,
    /** True if a video has a sound track this device can decode; a linked audio clip is added for it. */
    val hasAudio: Boolean,
)

/** A copied clip with the track it came from, for paste and duplicate (TL-13). */
data class ClipboardClip(val clip: Clip, val trackId: String, val trackKind: TrackKind)

/** Adding clips from the media library (TL-08), copy, paste and duplicate (TL-13). */
object ClipPlacement {
    /** Default length of a new still-image clip (VID-01); it can be trimmed afterwards. */
    const val DEFAULT_IMAGE_DURATION_US = 5_000_000L

    /**
     * Adds [source] at [atUs] (snapped to a frame). A video with sound becomes a linked video and audio
     * clip (TL-25). Each clip goes on the first unlocked track of its kind with room, or on a new track.
     */
    fun addMedia(
        t: Timeline,
        fm: FrameMath,
        source: MediaSource,
        atUs: Long,
        imageDurationUs: Long = DEFAULT_IMAGE_DURATION_US,
    ): EditResult {
        val startFrame = fm.nearestFrame(atUs).coerceAtLeast(0)
        val frames = when (source.type) {
            MediaType.IMAGE -> fm.nearestFrame(imageDurationUs).coerceAtLeast(1)
            MediaType.VIDEO, MediaType.AUDIO -> {
                val d = source.durationUs ?: return rejected("This file has no known duration, so it cannot be placed on the timeline.")
                fm.framesWithin(d).also { if (it < 1) return rejected("This file is shorter than one frame at ${fm.rate.label} fps.") }
            }
        }
        val start = fm.timeOf(startFrame)
        val end = fm.timeOf(startFrame + frames)
        val gen = t.ids()
        val clips = buildList {
            when (source.type) {
                MediaType.IMAGE -> add(Clip(gen.clip(), source.mediaId, ClipKind.IMAGE, start, end))
                MediaType.AUDIO -> add(Clip(gen.clip(), source.mediaId, ClipKind.AUDIO, start, end, 0, source.durationUs))
                MediaType.VIDEO -> {
                    val link = if (source.hasAudio) gen.link() else null
                    add(Clip(gen.clip(), source.mediaId, ClipKind.VIDEO, start, end, 0, source.durationUs, link))
                    if (link != null) add(Clip(gen.clip(), source.mediaId, ClipKind.AUDIO, start, end, 0, source.durationUs, link))
                }
            }
        }
        var result = t
        for (clip in clips) result = placeOnFreeTrack(result, clip, gen)
        return applied(gen.commit(result), clips.map { it.id }.toSet())
    }

    /**
     * Adds [sources] one after another from [atUs], in the given order, as one edit (one undo step): the
     * new project flow and Add media (CapCut-style). Each item starts where the previous one ends, so on
     * free space they all land on the first video track, with linked sound on the first audio track.
     * Refused, with the item's reason, if any of them can't be placed.
     */
    fun addSequence(
        t: Timeline,
        fm: FrameMath,
        sources: List<MediaSource>,
        atUs: Long,
        imageDurationUs: Long = DEFAULT_IMAGE_DURATION_US,
    ): EditResult {
        if (sources.isEmpty()) return rejected("Nothing to add.")
        var result = t
        var at = fm.timeOf(fm.nearestFrame(atUs).coerceAtLeast(0))
        val added = mutableSetOf<String>()
        for (source in sources) {
            when (val r = addMedia(result, fm, source, at, imageDurationUs)) {
                is EditResult.Rejected -> return r
                is EditResult.Applied -> {
                    val ids = r.selection.orEmpty()
                    added += ids
                    result = r.timeline
                    at = ids.mapNotNull { result.clip(it)?.endUs }.maxOrNull() ?: at
                }
            }
        }
        return applied(result, added)
    }

    /** Size of a new overlay relative to its fitted size (VID-07, CapCut-style). */
    const val OVERLAY_SCALE = 0.5

    /**
     * Overlay / picture-in-picture (VID-07): adds a video or photo at [atUs] on the nearest video track
     * above the main (bottom) track that is unlocked and free there, or on a new top track, scaled to
     * [OVERLAY_SCALE] and centred. A video's sound goes on a free audio track, linked as usual.
     */
    fun addOverlay(t: Timeline, fm: FrameMath, source: MediaSource, atUs: Long, imageDurationUs: Long = DEFAULT_IMAGE_DURATION_US): EditResult {
        if (source.type == MediaType.AUDIO) return rejected("Overlays are videos or photos. Use Add audio for sound.")
        // With no video track yet, an empty main track is made first, so the overlay still goes above it.
        val withMain = if (t.tracksOf(TrackKind.VIDEO).isNotEmpty()) t else t.ids().let { g -> g.commit(t.withNewTrack(TrackKind.VIDEO, g).first) }
        // Place on an empty scratch timeline first, to get the clips and their lengths.
        val placed = when (val r = addMedia(withMain.copy(tracks = emptyList()), fm, source, atUs, imageDurationUs)) {
            is EditResult.Applied -> r.timeline
            is EditResult.Rejected -> return r
        }
        val gen = IdGen(maxOf(withMain.nextId, placed.nextId))
        var result = withMain
        val ids = mutableSetOf<String>()
        for ((_, c) in placed.allClips()) {
            val clip = if (c.kind.trackKind == TrackKind.VIDEO) c.copy(visual = c.visual.copy(scale = OVERLAY_SCALE)) else c
            ids += clip.id
            result = if (clip.kind.trackKind == TrackKind.VIDEO) {
                val above = result.tracksOf(TrackKind.VIDEO).asReversed().drop(1) // bottom-up, without the main track
                val target = above.firstOrNull { !it.locked && it.overlapping(clip.startUs, clip.endUs) == null }
                if (target != null) result.replaceTracks(mapOf(target.id to target.copy(clips = target.clips + clip).sorted()))
                else result.withNewTrack(TrackKind.VIDEO, gen).let { (tl, tr) -> tl.replaceTracks(mapOf(tr.id to tr.copy(clips = listOf(clip)))) }
            } else {
                placeOnFreeTrack(result, clip, gen)
            }
        }
        return applied(gen.commit(result), ids)
    }

    /** Copies [clipIds] and their linked clips, in timeline order. */
    fun copy(t: Timeline, clipIds: Collection<String>): List<ClipboardClip> {
        val ids = t.withLinked(clipIds)
        return t.allClips().filter { it.second.id in ids }
            .map { (track, clip) -> ClipboardClip(clip, track.id, track.kind) }
            .toList()
    }

    /**
     * Pastes [items] so that the earliest starts at [atUs], keeping their spacing. Clips go back on the
     * track they came from when it is unlocked and has room, otherwise on another track of the same kind
     * with room, otherwise on a new track. Pasted clips get new ids; links among them are kept.
     */
    fun paste(t: Timeline, fm: FrameMath, items: List<ClipboardClip>, atUs: Long): EditResult {
        if (items.isEmpty()) return rejected("Nothing has been copied yet.")
        val base = fm.nearestFrame(atUs).coerceAtLeast(0)
        val firstFrame = items.minOf { fm.startFrame(it.clip) }
        val gen = t.ids()
        val linkCounts = items.mapNotNull { it.clip.linkId }.groupingBy { it }.eachCount()
        val newLinks = HashMap<String, String>()
        val placed = items.map { item ->
            val c = item.clip
            val link = c.linkId?.takeIf { (linkCounts[it] ?: 0) >= 2 }?.let { newLinks.getOrPut(it) { gen.link() } }
            val moved = fm.placeAt(c, base + fm.startFrame(c) - firstFrame)
            item.copy(clip = moved.copy(id = gen.clip(), linkId = link))
        }
        var result = t
        // Clips that came from one track stay together on one track.
        val groups = placed.groupBy { it.trackId }
        for ((trackId, group) in groups) {
            val kind = group.first().trackKind
            val clips = group.map { it.clip }
            val original = result.track(trackId)?.takeIf { it.kind == kind && !it.locked && fitsAll(it, clips) }
            val target = original ?: result.placementOrder(kind).firstOrNull { !it.locked && fitsAll(it, clips) }
            result = if (target != null) {
                result.replaceTracks(mapOf(target.id to target.copy(clips = target.clips + clips).sorted()))
            } else {
                val (withTrack, track) = result.withNewTrack(kind, gen)
                withTrack.replaceTracks(mapOf(track.id to track.copy(clips = clips).sorted()))
            }
        }
        return applied(gen.commit(result), placed.map { it.clip.id }.toSet())
    }

    /** Duplicates [clipIds] (and linked clips) right after the end of the selection. */
    fun duplicate(t: Timeline, fm: FrameMath, clipIds: Collection<String>): EditResult {
        val items = copy(t, clipIds)
        if (items.isEmpty()) return rejected("Select the clips to duplicate first.")
        val end = items.maxOf { it.clip.endUs }
        return paste(t, fm, items, end)
    }

    private fun fitsAll(track: Track, clips: List<Clip>): Boolean = clips.all { track.overlapping(it.startUs, it.endUs) == null }

    private fun placeOnFreeTrack(t: Timeline, clip: Clip, gen: IdGen): Timeline {
        val kind = clip.kind.trackKind
        val target = t.placementOrder(kind).firstOrNull { !it.locked && it.overlapping(clip.startUs, clip.endUs) == null }
        if (target != null) return t.replaceTracks(mapOf(target.id to target.copy(clips = target.clips + clip).sorted()))
        val (withTrack, track) = t.withNewTrack(kind, gen)
        return withTrack.replaceTracks(mapOf(track.id to track.copy(clips = listOf(clip))))
    }
}
