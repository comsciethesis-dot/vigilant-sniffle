package com.vedit.core.model.timeline

import com.vedit.core.model.CanvasColor
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution

/**
 * Colour clips (PRJ-23, CapCut-style): a solid colour that is a real clip on a video track, so it can be selected,
 * trimmed, stretched, moved, split and deleted, and media added after it never has the colour behind it. It replaces
 * the project-wide canvas colour of PRJ-22 (see DECISIONS.md 2026-12-13 "Colour clips replace the canvas colour").
 */
object ColorClips {
    /** Length of a new colour clip, like a photo's. */
    const val DEFAULT_DURATION_US = ClipPlacement.DEFAULT_IMAGE_DURATION_US

    /** Container name of the picture a colour clip stands for ([pictureOf]); never a real file's. */
    const val CONTAINER = "COLOR"

    /**
     * Adds a colour clip of [argb] (made opaque) at [atUs], [durationUs] long (both snapped to frames), on the main
     * (bottom) video track when it is free there, else on the first free video track above it, else on a new one.
     * The new clip is selected.
     */
    fun add(t: Timeline, fm: FrameMath, argb: Int, atUs: Long, durationUs: Long = DEFAULT_DURATION_US): EditResult {
        val startFrame = fm.nearestFrame(atUs).coerceAtLeast(0)
        val frames = fm.nearestFrame(durationUs).coerceAtLeast(1)
        val gen = t.ids()
        val clip = Clip(gen.clip(), "", ClipKind.COLOR, fm.timeOf(startFrame), fm.timeOf(startFrame + frames), color = CanvasColor.opaque(argb))
        val target = t.placementOrder(TrackKind.VIDEO).firstOrNull { !it.locked && it.overlapping(clip.startUs, clip.endUs) == null }
        val placed = if (target != null) {
            t.replaceTracks(mapOf(target.id to target.copy(clips = target.clips + clip).sorted()))
        } else {
            t.withNewTrack(TrackKind.VIDEO, gen).let { (tl, tr) -> tl.replaceTracks(mapOf(tr.id to tr.copy(clips = listOf(clip)))) }
        }
        return applied(gen.commit(placed), setOf(clip.id))
    }

    /** Sets the colour of every colour clip in [clipIds] to [argb] (made opaque). Refused when there is none. */
    fun setColor(t: Timeline, clipIds: Collection<String>, argb: Int): EditResult {
        val ids = clipIds.filter { t.clip(it)?.kind == ClipKind.COLOR }.toSet()
        if (ids.isEmpty()) return rejected("Select a colour clip first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        val c = CanvasColor.opaque(argb)
        return applied(t.copy(tracks = t.tracks.map { tr ->
            if (tr.clips.none { it.id in ids }) tr else tr.copy(clips = tr.clips.map { if (it.id in ids) it.copy(color = c) else it })
        }))
    }

    /**
     * Where media added at [atUs] should start: after the colour clip of the main track under [atUs], so a colour
     * never ends up behind a video or photo added to the main track; [atUs] otherwise.
     */
    fun startAfterColor(t: Timeline, atUs: Long): Long {
        val main = DropEdits.mainTrack(t) ?: return atUs
        val under = main.clips.firstOrNull { it.covers(atUs) } ?: return atUs
        return if (under.kind == ClipKind.COLOR) under.endUs else atUs
    }

    /**
     * The picture a colour clip shows on [canvas]: a canvas-sized, opaque still that is not a file. The renderer
     * draws it from [Clip.color]; everything that places pictures (fit, transform, crop, masks) treats it as a photo.
     */
    fun pictureOf(clip: Clip, canvas: Resolution): MediaItem {
        val argb = clip.color ?: CanvasColor.BLACK
        return MediaItem(
            id = mediaIdOf(argb),
            uri = "",
            displayName = "Colour ${CanvasColor.toHex(argb)}",
            type = MediaType.IMAGE,
            metadata = MediaMetadata(container = CONTAINER, width = canvas.width, height = canvas.height, sizeBytes = 0),
            fingerprint = Fingerprint(0, null, "", ""),
            importedAtMs = 0,
        )
    }

    /** The id [pictureOf] gives the picture of [argb]: one per colour, never a project media id (those have no colon). */
    fun mediaIdOf(argb: Int): String = "color:${CanvasColor.toHex(argb)}"
}
