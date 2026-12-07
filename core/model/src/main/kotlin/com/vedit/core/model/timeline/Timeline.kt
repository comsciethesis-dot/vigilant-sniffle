package com.vedit.core.model.timeline

import kotlinx.serialization.Serializable

/** Video tracks hold video and image clips; audio tracks hold audio clips. */
@Serializable
enum class TrackKind { VIDEO, AUDIO }

@Serializable
enum class ClipKind(val trackKind: TrackKind) {
    VIDEO(TrackKind.VIDEO),
    IMAGE(TrackKind.VIDEO),
    AUDIO(TrackKind.AUDIO),
}

/**
 * A clip on the timeline (TL-01). Times are microseconds; [startUs] and [endUs] are always project
 * frame boundaries. The clip shows the source from [sourceInUs] onwards, at normal speed.
 *
 * Source bound: `sourceInUs + FrameMath.maxSpanUs(frames) <= sourceDurationUs`, so a clip never reads
 * past the end of its source wherever it is placed. Still images have no source length.
 */
@Serializable
data class Clip(
    val id: String,
    /** The project media item this clip shows. */
    val mediaId: String,
    val kind: ClipKind,
    val startUs: Long,
    val endUs: Long,
    /** Offset into the source where the clip begins; always 0 for images. */
    val sourceInUs: Long = 0,
    /** Length of the source media when the clip was made, or null for still images. */
    val sourceDurationUs: Long? = null,
    /** Clips that share a link id move, trim, split and delete together (TL-25). */
    val linkId: String? = null,
) {
    val durationUs: Long get() = endUs - startUs

    /** True if the clip covers [timeUs] (start inclusive, end exclusive). */
    fun covers(timeUs: Long): Boolean = timeUs >= startUs && timeUs < endUs

    /** Source time shown at timeline time [timeUs]. */
    fun sourceTimeAt(timeUs: Long): Long = if (kind == ClipKind.IMAGE) 0 else sourceInUs + (timeUs - startUs)
}

/** One timeline track. [clips] are sorted by start and never overlap. */
@Serializable
data class Track(
    val id: String,
    val kind: TrackKind,
    val name: String,
    val clips: List<Clip> = emptyList(),
    /** Locked tracks refuse every clip edit (TL-04). */
    val locked: Boolean = false,
    /** Hidden video tracks are skipped by the preview (TL-04). */
    val hidden: Boolean = false,
    /** Muted audio tracks are silent in preview and export (TL-04). */
    val muted: Boolean = false,
)

/** A named point on the timeline (TL-21). */
@Serializable
data class Marker(val id: String, val timeUs: Long, val label: String = "")

/**
 * The project timeline, stored in the v2 manifest. Immutable: every edit is a pure function that
 * returns a new timeline. [tracks] are in display order, top to bottom: all video tracks first
 * (the upper one is drawn over the lower one), then all audio tracks.
 */
@Serializable
data class Timeline(
    val tracks: List<Track> = emptyList(),
    val markers: List<Marker> = emptyList(),
    /** In point (TL-22), or null. */
    val inUs: Long? = null,
    /** Out point (TL-22), or null. */
    val outUs: Long? = null,
    /** Next number for generated ids ("t", "c", "l" and "k" followed by a number). */
    val nextId: Long = 1,
) {
    val isEmpty: Boolean get() = tracks.all { it.clips.isEmpty() }

    val clipCount: Int get() = tracks.sumOf { it.clips.size }

    /** End of the last clip, or 0. */
    val durationUs: Long get() = tracks.maxOfOrNull { t -> t.clips.maxOfOrNull { it.endUs } ?: 0L } ?: 0L

    fun track(id: String): Track? = tracks.firstOrNull { it.id == id }

    fun clip(id: String): Clip? {
        for (t in tracks) for (c in t.clips) if (c.id == id) return c
        return null
    }

    fun trackOf(clipId: String): Track? = tracks.firstOrNull { t -> t.clips.any { it.id == clipId } }

    fun allClips(): Sequence<Pair<Track, Clip>> = tracks.asSequence().flatMap { t -> t.clips.asSequence().map { t to it } }

    fun tracksOf(kind: TrackKind): List<Track> = tracks.filter { it.kind == kind }

    /** [ids] plus every clip linked to one of them (TL-25). Unknown ids are dropped. */
    fun withLinked(ids: Collection<String>): Set<String> {
        val known = ids.filter { clip(it) != null }.toMutableSet()
        val links = known.mapNotNull { clip(it)?.linkId }.toSet()
        if (links.isEmpty()) return known
        allClips().forEach { (_, c) -> if (c.linkId != null && c.linkId in links) known += c.id }
        return known
    }

    /** The clip shown in the preview at [timeUs]: the topmost visible video or image clip there. */
    fun topVisualClipAt(timeUs: Long): Clip? {
        for (t in tracks) {
            if (t.kind != TrackKind.VIDEO || t.hidden) continue
            t.clips.firstOrNull { it.covers(timeUs) }?.let { return it }
        }
        return null
    }

    /** Ids of every clip that uses media [mediaId]. */
    fun clipsUsing(mediaId: String): List<Clip> = allClips().filter { it.second.mediaId == mediaId }.map { it.second }.toList()
}
