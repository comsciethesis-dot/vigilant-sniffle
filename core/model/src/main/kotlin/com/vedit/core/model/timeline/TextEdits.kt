package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.text.SrtCue
import com.vedit.core.model.text.TextStyle

/**
 * Text clips (TXT-01..TXT-04) and subtitle cues (TXT-08..TXT-11). Pure edits like every other: text clips
 * and cues are clips without media on text and subtitle tracks, so move, trim, split, delete, copy and
 * paste work on them unchanged; these add, retype, restyle and retime them.
 */
object TextEdits {
    /** Length of a new text clip (CapCut-style). */
    const val TEXT_DURATION_US = 3_000_000L
    /** Length of a new subtitle cue, if there is room before the next one. */
    const val CUE_DURATION_US = 2_000_000L
    const val NEW_TEXT = "Text"

    /**
     * Adds a text clip at [atUs] (snapped to a frame), [TEXT_DURATION_US] long, centred, on the lowest
     * unlocked text track that is free there, or on a new text track on top. The new clip is selected.
     */
    fun addText(t: Timeline, fm: FrameMath, atUs: Long, text: String = NEW_TEXT, style: TextStyle = TextStyle()): EditResult {
        if (text.isBlank()) return rejected("Type some text first.")
        val start = fm.nearestFrame(atUs).coerceAtLeast(0)
        val frames = fm.nearestFrame(TEXT_DURATION_US).coerceAtLeast(1)
        val gen = t.ids()
        val clip = Clip(gen.clip(), "", ClipKind.TEXT, fm.timeOf(start), fm.timeOf(start + frames), text = text, textStyle = style.clamped())
        return applied(gen.commit(placeOn(t, clip, gen, TrackKind.TEXT)), setOf(clip.id))
    }

    /** New words for a text clip or subtitle cue. Blank text is refused (delete the clip instead). */
    fun setText(t: Timeline, clipId: String, text: String): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (!clip.isText) return rejected("Only text clips and subtitle cues have text.")
        if (text.isBlank()) return rejected("Type some text first, or delete the clip.")
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { it.copy(text = text) })
    }

    /** Applies [change] to the style of every text clip in [clipIds] (cues are styled through their track). */
    fun setStyle(t: Timeline, clipIds: Collection<String>, change: (TextStyle) -> TextStyle): EditResult {
        val ids = clipIds.filter { t.clip(it)?.kind == ClipKind.TEXT }.toSet()
        if (ids.isEmpty()) return rejected("Select a text clip first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, ids) { it.copy(textStyle = change(it.textStyle ?: TextStyle()).clamped()) })
    }

    /** The track-wide style of subtitle track [trackId] (TXT-09). */
    fun setTrackStyle(t: Timeline, trackId: String, change: (TextStyle) -> TextStyle): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.kind != TrackKind.SUBTITLE) return rejected("Only subtitle tracks have a track style.")
        if (track.locked) return rejected("Track \"${track.name}\" is locked. Unlock it to edit its clips.")
        return applied(t.replaceTracks(mapOf(trackId to track.copy(textStyle = change(track.textStyle ?: TextStyle.SUBTITLE_DEFAULT).clamped()))))
    }

    /** Height of subtitle track [trackId]'s cues: their centre's offset from the canvas centre, in canvas heights. */
    fun setSubtitleY(t: Timeline, trackId: String, y: Double): EditResult {
        val track = t.track(trackId)?.takeIf { it.kind == TrackKind.SUBTITLE } ?: return rejected("That subtitle track no longer exists.")
        if (track.locked) return rejected("Track \"${track.name}\" is locked. Unlock it to edit its clips.")
        return applied(t.replaceTracks(mapOf(trackId to track.copy(subtitleY = y.coerceIn(-0.5, 0.5)))))
    }

    /**
     * Adds a cue at [atUs] on subtitle track [trackId] (or a new subtitle track when null), [CUE_DURATION_US]
     * long or up to the next cue. Refused if a cue is already under the playhead there.
     */
    fun addCue(t: Timeline, fm: FrameMath, trackId: String?, atUs: Long, text: String): EditResult {
        if (text.isBlank()) return rejected("Type the cue's text first.")
        val gen = t.ids()
        val (withTrack, track) = if (trackId == null) t.withNewTrack(TrackKind.SUBTITLE, gen) else {
            val tr = t.track(trackId)?.takeIf { it.kind == TrackKind.SUBTITLE } ?: return rejected("That subtitle track no longer exists.")
            t to tr
        }
        if (track.locked) return rejected("Track \"${track.name}\" is locked. Unlock it to edit its clips.")
        val start = fm.nearestFrame(atUs).coerceAtLeast(0)
        val startUs = fm.timeOf(start)
        if (track.clips.any { it.covers(startUs) }) return rejected("There is already a cue here on \"${track.name}\". Move the playhead to a gap.")
        var end = start + fm.nearestFrame(CUE_DURATION_US).coerceAtLeast(1)
        track.clips.filter { it.startUs > startUs }.minOfOrNull { fm.frameOf(it.startUs) }?.let { end = minOf(end, it) }
        val cue = Clip(gen.clip(), "", ClipKind.SUBTITLE, startUs, fm.timeOf(end), text = text)
        val placed = withTrack.replaceTracks(mapOf(track.id to track.copy(clips = track.clips + cue).sorted()))
        return applied(gen.commit(placed), setOf(cue.id))
    }

    /**
     * Exact timing for a cue or text clip: [startUs] and [endUs] snapped to frames. Refused if it would
     * be shorter than one frame or overlap a neighbour on its track.
     */
    fun setTiming(t: Timeline, fm: FrameMath, clipId: String, startUs: Long, endUs: Long): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (!clip.isText) return rejected("Only text clips and subtitle cues can be timed this way; trim other clips on the timeline.")
        val track = t.trackOf(clipId)!!
        if (track.locked) return rejected("Track \"${track.name}\" is locked. Unlock it to edit its clips.")
        val s = fm.nearestFrame(startUs).coerceAtLeast(0)
        val e = fm.nearestFrame(endUs)
        if (e <= s) return rejected("The end must be at least one frame after the start.")
        val moved = clip.copy(startUs = fm.timeOf(s), endUs = fm.timeOf(e)).let {
            // Retimed: the measured word times (AI-03) no longer match the speech.
            if (it.startUs != clip.startUs || it.endUs != clip.endUs) it.copy(wordTimes = null) else it
        }
        track.overlapping(moved.startUs, moved.endUs, setOf(clipId))?.let {
            return rejected("That overlaps \"${it.text?.lineSequence()?.firstOrNull()?.take(30) ?: "another clip"}\" on \"${track.name}\". Overlapping cues go on another subtitle track.")
        }
        return applied(t.replaceTracks(mapOf(track.id to track.copy(clips = track.clips.map { if (it.id == clipId) moved else it }).sorted())))
    }

    /**
     * Imported SRT cues (TXT-10) on a new subtitle track named [name], times snapped to the nearest frame
     * (a cue shorter than a frame gets one frame). Cues that would overlap an earlier one go on a further
     * new subtitle track (TXT-11), so no cue is lost or retimed. The new tracks get the default subtitle style.
     */
    fun importCues(t: Timeline, fm: FrameMath, cues: List<SrtCue>, name: String): EditResult {
        if (cues.isEmpty()) return rejected("The file has no cues to import.")
        val gen = t.ids()
        val lanes = ArrayList<MutableList<Clip>>()
        for (c in cues.sortedWith(compareBy({ it.startMs }, { it.endMs }))) {
            val s = fm.nearestFrame(c.startMs * 1000).coerceAtLeast(0)
            val e = maxOf(fm.nearestFrame(c.endMs * 1000), s + 1)
            val clip = Clip(gen.clip(), "", ClipKind.SUBTITLE, fm.timeOf(s), fm.timeOf(e), text = c.text)
            val lane = lanes.firstOrNull { l -> l.last().endUs <= clip.startUs } ?: ArrayList<Clip>().also { lanes += it }
            lane += clip
        }
        var result = t
        // Lane 0 ends up on top.
        for ((i, lane) in lanes.withIndex().reversed()) {
            val trackName = if (i == 0) name else "$name (${i + 1})"
            val (withTrack, track) = result.withNewTrack(TrackKind.SUBTITLE, gen, trackName)
            result = withTrack.replaceTracks(mapOf(track.id to track.copy(clips = lane)))
        }
        return applied(gen.commit(result))
    }

    /** The cues of subtitle track [trackId] for SRT export, in milliseconds (rounded to the nearest). */
    fun cuesOf(t: Timeline, trackId: String): List<SrtCue> =
        t.track(trackId)?.clips.orEmpty().filter { it.kind == ClipKind.SUBTITLE }
            .map { SrtCue((it.startUs + 500) / 1000, (it.endUs + 500) / 1000, it.text.orEmpty()) }

    private fun placeOn(t: Timeline, clip: Clip, gen: IdGen, kind: TrackKind): Timeline {
        val target = t.placementOrder(kind).firstOrNull { !it.locked && it.overlapping(clip.startUs, clip.endUs) == null }
        if (target != null) return t.replaceTracks(mapOf(target.id to target.copy(clips = target.clips + clip).sorted()))
        val (withTrack, track) = t.withNewTrack(kind, gen)
        return withTrack.replaceTracks(mapOf(track.id to track.copy(clips = listOf(clip))))
    }
}
