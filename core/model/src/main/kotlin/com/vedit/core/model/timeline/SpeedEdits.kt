package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/**
 * Constant speed (VID-09) and freeze frames (VID-10).
 *
 * A speed change keeps the clip's start and the part of the source it shows, so its length on the
 * timeline changes: `frames × old speed / new speed`, rounded to whole frames and kept inside the
 * source. Clips linked to it (the video's sound) get the same speed and the same new length, so picture
 * and sound stay in sync. Later clips on the same tracks move by the change, keeping their gaps, and
 * clips linked to those move with them ([RippleShift]); other tracks don't move.
 */
object SpeedEdits {
    /** Default length of a freeze frame (CapCut-style). */
    const val FREEZE_DURATION_US = 3_000_000L

    fun setSpeed(t: Timeline, fm: FrameMath, clipId: String, percent: Int, keepPitch: Boolean): EditResult {
        val anchor = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (anchor.kind == ClipKind.IMAGE) return rejected("Photos have no speed. Set their duration instead.")
        if (anchor.kind == ClipKind.COLOR) return rejected("Colour clips have no speed. Set their duration instead.")
        if (anchor.frozen) return rejected("A freeze frame has no speed. Trim it to change its length.")
        if (percent !in Speed.MIN_PERCENT..Speed.MAX_PERCENT) return rejected("Speed must be between ${Speed.label(Speed.MIN_PERCENT)} and ${Speed.label(Speed.MAX_PERCENT)}.")
        val group = t.withLinked(listOf(clipId))
        t.lockedReason(t.trackIdsOf(group))?.let { return rejected(it) }
        val members = t.allClips().filter { it.second.id in group }.toList()
        if (members.any { (_, c) -> !c.isMoving }) return rejected("A linked clip is a photo or freeze frame. Unlink it first.")
        if (members.groupBy { it.first.id }.any { it.value.size > 1 }) return rejected("Linked clips on the same track can't change speed together. Unlink them first.")

        val oldFrames = fm.frames(anchor)
        // Same source span: frames × old / new, to the nearest frame, at least one.
        var newFrames = if (anchor.speedCurve == null) maxOf(1L, Math.floorDiv(2 * oldFrames * anchor.speedPercent + percent, 2L * percent))
        // From a speed ramp (VID-14): the source it showed, at the new constant speed.
        else maxOf(1L, fm.nearestFrame(Math.floorDiv(Math.multiplyExact(anchor.sourceOffsetAt(anchor.durationUs), 100L), percent.toLong())))
        for ((_, c) in members) fm.maxFramesFrom(c, speedPercent = percent)?.let { newFrames = minOf(newFrames, it) }
        if (newFrames < 1) return rejected("At ${Speed.label(percent)} this clip would read past the end of its file.")
        val delta = newFrames - oldFrames

        val changed = HashMap<String, Track>()
        val shifts = HashMap<String, Long>()
        for ((track, c) in members) {
            val base = changed[track.id] ?: track
            val retimed = c.copy(endUs = fm.timeOf(fm.startFrame(c) + newFrames), speedPercent = percent, speedCurve = null, keepPitch = keepPitch)
            val updated = if (c.speedCurve == null) scaleKeyframes(fm, c, c.speedPercent, percent).copy(endUs = retimed.endUs, speedPercent = percent, keepPitch = keepPitch)
            else RampEdits.remapKeyframes(fm, c, retimed)
            changed[track.id] = base.copy(clips = base.clips.map { if (it.id == c.id) updated else it }).sorted()
            track.clips.filter { it.id !in group && it.startUs >= c.endUs }.forEach { shifts[it.id] = delta }
        }
        val resized = t.replaceTracks(changed)
        val all = RippleShift.withLinkedPartners(resized, shifts) ?: return rejected(RippleShift.UNEVEN)
        return RippleShift.apply(resized, fm, all)
    }

    /** Keep pitch on or off for [clipId] and its linked clips, without changing the speed. */
    fun setKeepPitch(t: Timeline, clipId: String, keepPitch: Boolean): EditResult {
        val group = t.withLinked(listOf(clipId))
        if (group.isEmpty()) return rejected("That clip no longer exists.")
        t.lockedReason(t.trackIdsOf(group))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, group) { if (it.isMoving) it.copy(keepPitch = keepPitch) else it })
    }

    /**
     * Freeze frame (VID-10): splits the video clip [clipId] (and its linked sound) at the frame under
     * [atUs], and inserts a still of that frame, [durationUs] long, on the same track. The still has no
     * sound. The second half and every later clip on the clip's track and on its sound's track move later
     * by the still's length, with their linked clips. The still keeps the clip's look (transform, crop…).
     */
    fun freeze(t: Timeline, fm: FrameMath, clipId: String, atUs: Long, durationUs: Long = FREEZE_DURATION_US): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || clip.frozen) return rejected("Freeze frame works on video clips. Select a video clip.")
        val at = fm.timeOf(fm.frameOf(atUs))
        if (at < clip.startUs || at >= clip.endUs) return rejected("Move the playhead over the selected clip first.")
        val track = t.trackOf(clipId)!!
        val group = t.withLinked(listOf(clipId))
        t.lockedReason(t.trackIdsOf(group))?.let { return rejected(it) }
        val stillSource = clip.sourceTimeAt(at)
        // 1. Split the clip and its sound at the playhead (nothing to split when it is the first frame).
        var current = t
        if (at > clip.startUs) {
            current = when (val r = ClipEdits.split(t, fm, at, listOf(clipId))) {
                is EditResult.Applied -> r.timeline
                is EditResult.Rejected -> return r
            }
        }
        // 2. Everything from the playhead on, on the clip's tracks, moves later by the still's length.
        val frames = fm.nearestFrame(durationUs).coerceAtLeast(1)
        val tracks = t.trackIdsOf(group)
        val shifts = HashMap<String, Long>()
        current.tracks.filter { it.id in tracks }.forEach { tr -> tr.clips.filter { it.startUs >= at }.forEach { shifts[it.id] = frames } }
        val all = RippleShift.withLinkedPartners(current, shifts) ?: return rejected(RippleShift.UNEVEN)
        current = when (val r = RippleShift.apply(current, fm, all)) {
            is EditResult.Applied -> r.timeline
            is EditResult.Rejected -> return r
        }
        // 3. The still fills the gap.
        val gen = current.ids()
        val startFrame = fm.frameOf(at)
        // A still has no animation: it holds the look the clip had at that frame (its stabilization's window move;
        // the turn is drawn per frame and is not part of a stored look).
        val still = clip.copy(
            id = gen.clip(), startUs = at, endUs = fm.timeOf(startFrame + frames), sourceInUs = stillSource,
            linkId = null, frozen = true, speedPercent = Speed.NORMAL, speedCurve = null, visual = clip.shownAt(at, pictureAspect = null), keyframes = emptyList(), stabilization = null,
        )
        val target = current.track(track.id)!!
        if (target.overlapping(still.startUs, still.endUs) != null) return rejected("There is no room for the freeze frame on \"${track.name}\".")
        val result = current.replaceTracks(mapOf(target.id to target.copy(clips = target.clips + still).sorted()))
        return applied(gen.commit(result), setOf(still.id))
    }

    /**
     * Keyframes follow the content through a speed change (KF-06): a keyframe `k` frames into the clip moves to
     * `k × old / new` frames (to the nearest frame), so the animation keeps its place in the picture.
     */
    private fun scaleKeyframes(fm: FrameMath, c: Clip, oldPercent: Int, newPercent: Int): Clip {
        if (c.keyframes.isEmpty() || oldPercent == newPercent) return c
        val s = fm.startFrame(c)
        val scaled = c.keyframes.map { kf ->
            val k = fm.nearestFrame(c.startUs + kf.offsetUs) - s
            val nk = Math.floorDiv(2 * k * oldPercent + newPercent, 2L * newPercent)
            kf.copy(offsetUs = fm.timeOf(s + nk) - c.startUs)
        }
        return fm.canonicalKeyframes(c.copy(keyframes = scaled))
    }
}
