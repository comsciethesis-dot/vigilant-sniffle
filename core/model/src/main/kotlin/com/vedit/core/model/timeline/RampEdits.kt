package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import java.math.BigInteger

/**
 * Speed ramps (VID-14), CapCut-style curves. Like a constant speed change ([SpeedEdits.setSpeed]), a ramp keeps
 * the clip's start and the part of the source it shows: the clip's length becomes whatever the ramp needs to
 * play that source, to whole frames, and is kept inside the file. Linked clips (the video's sound) get the same
 * ramp and length; later clips on those tracks move by the change ([RippleShift]). Keyframes stay on the
 * content they were on (KF-06).
 */
object RampEdits {
    /** Applies [ramp]'s shape to [clipId] and its linked clips. */
    fun setRamp(t: Timeline, fm: FrameMath, clipId: String, ramp: SpeedRamp): EditResult {
        val (anchor, members) = when (val g = group(t, clipId)) { is Group.Ok -> g.anchor to g.members; is Group.No -> return g.reason }
        return refit(t, fm, anchor, members, SpeedCurves.shaped(ramp, anchor.durationUs))
    }

    /** Sets point [index] of the ramp on [clipId] to [percent]. */
    fun setPoint(t: Timeline, fm: FrameMath, clipId: String, index: Int, percent: Int): EditResult {
        val (anchor, members) = when (val g = group(t, clipId)) { is Group.Ok -> g.anchor to g.members; is Group.No -> return g.reason }
        val curve = anchor.speedCurve?.let { SpeedCurves.cutAt(it, anchor.durationUs) } ?: return rejected("This clip has no speed curve.")
        if (index !in curve.points.indices) return rejected("That point no longer exists.")
        if (percent !in Speed.MIN_PERCENT..Speed.MAX_PERCENT) return rejected("Speed must be between ${Speed.label(Speed.MIN_PERCENT)} and ${Speed.label(Speed.MAX_PERCENT)}.")
        val points = curve.points.toMutableList().also { it[index] = it[index].copy(percent = percent) }
        return refit(t, fm, anchor, members, SpeedCurve(points, SpeedRamp.CUSTOM))
    }

    /** Adds a point to the ramp on [clipId] at timeline time [atUs] (snapped to a frame), at the speed there now. */
    fun addPoint(t: Timeline, fm: FrameMath, clipId: String, atUs: Long): EditResult {
        val (anchor, members) = when (val g = group(t, clipId)) { is Group.Ok -> g.anchor to g.members; is Group.No -> return g.reason }
        val curve = anchor.speedCurve?.let { SpeedCurves.cutAt(it, anchor.durationUs) } ?: return rejected("This clip has no speed curve.")
        val offset = fm.timeOf(fm.nearestFrame(atUs)) - anchor.startUs
        if (offset <= 0 || offset > anchor.durationUs) return rejected("Move the playhead inside the clip to add a point.")
        if (curve.points.any { it.offsetUs == offset }) return rejected("There is already a point here.")
        if (curve.points.size >= SpeedCurves.MAX_POINTS) return rejected("A speed curve has at most ${SpeedCurves.MAX_POINTS} points.")
        val p = SpeedPoint(offset, Math.round(SpeedCurves.percentAt(curve, offset)).toInt())
        return refit(t, fm, anchor, members, SpeedCurve((curve.points + p).sortedBy { it.offsetUs }, SpeedRamp.CUSTOM))
    }

    /** Removes point [index] (not the first) from the ramp on [clipId]. */
    fun removePoint(t: Timeline, fm: FrameMath, clipId: String, index: Int): EditResult {
        val (anchor, members) = when (val g = group(t, clipId)) { is Group.Ok -> g.anchor to g.members; is Group.No -> return g.reason }
        val curve = anchor.speedCurve?.let { SpeedCurves.cutAt(it, anchor.durationUs) } ?: return rejected("This clip has no speed curve.")
        if (index !in curve.points.indices) return rejected("That point no longer exists.")
        if (index == 0) return rejected("The first point can't be removed. Change its speed instead.")
        return refit(t, fm, anchor, members, SpeedCurve(curve.points.filterIndexed { i, _ -> i != index }, SpeedRamp.CUSTOM))
    }

    /** The point of [c]'s ramp nearest to timeline time [atUs], or null without a ramp. */
    fun nearestPoint(c: Clip, atUs: Long): Int? {
        val curve = c.speedCurve?.let { SpeedCurves.cutAt(it, c.durationUs) } ?: return null
        val off = atUs - c.startUs
        return curve.points.indices.minByOrNull { kotlin.math.abs(curve.points[it].offsetUs - off) }
    }

    /**
     * [new] with [old]'s keyframes moved to where [new] shows the same source frame (KF-06), on the frame grid.
     * Used when the mapping from timeline to source changes in a way that isn't a plain scale.
     */
    internal fun remapKeyframes(fm: FrameMath, old: Clip, new: Clip): Clip {
        if (old.keyframes.isEmpty()) return new.copy(keyframes = emptyList())
        val moved = old.keyframes.map { kf ->
            val off = new.offsetOfSource(old.sourceOffsetAt(kf.offsetUs))
            kf.copy(offsetUs = fm.timeOf(fm.nearestFrame(new.startUs + off)) - new.startUs)
        }
        return fm.canonicalKeyframes(new.copy(keyframes = moved))
    }

    /**
     * Gives [anchor] and [members] the ramp shaped like [shape] (laid over the anchor's current length), stretched so
     * it shows the same source as now.
     */
    private fun refit(t: Timeline, fm: FrameMath, anchor: Clip, members: List<Pair<Track, Clip>>, shape: SpeedCurve): EditResult {
        if (!SpeedCurves.valid(shape)) return rejected("That speed curve isn't valid.")
        val d = anchor.durationUs
        val source = anchor.sourceOffsetAt(d)
        val shown = SpeedCurves.sourceFloor(shape, d)
        if (source <= 0 || shown <= 0) return rejected("This clip is too short for a speed curve.")
        var frames = maxOf(1L, fm.nearestFrame(mulDiv(d, source, shown)))
        var curve = shape
        // Fit inside every member's source; scaling the ramp down only reduces what it needs, so this settles.
        repeat(4) {
            curve = scaled(shape, d, fm.timeOf(fm.startFrame(anchor) + frames) - anchor.startUs)
            val limit = members.mapNotNull { (_, c) -> fm.maxFramesFrom(c.copy(speedPercent = Speed.NORMAL, speedCurve = curve)) }.minOrNull()
            if (limit == null || frames <= limit) return apply(t, fm, members, frames, curve)
            frames = limit
            if (frames < 1) return rejected("This speed curve would read past the end of the file.")
        }
        return rejected("This speed curve would read past the end of the file.")
    }

    private fun apply(t: Timeline, fm: FrameMath, members: List<Pair<Track, Clip>>, frames: Long, curve: SpeedCurve): EditResult {
        val group = members.map { it.second.id }.toSet()
        val changed = HashMap<String, Track>()
        val shifts = HashMap<String, Long>()
        for ((track, c) in members) {
            val base = changed[track.id] ?: track
            val retimed = c.copy(endUs = fm.timeOf(fm.startFrame(c) + frames), speedPercent = Speed.NORMAL, speedCurve = curve)
            val updated = remapKeyframes(fm, c, retimed)
            changed[track.id] = base.copy(clips = base.clips.map { if (it.id == c.id) updated else it }).sorted()
            val delta = frames - fm.frames(c)
            track.clips.filter { it.id !in group && it.startUs >= c.endUs }.forEach { shifts[it.id] = delta }
        }
        val resized = t.replaceTracks(changed)
        val all = RippleShift.withLinkedPartners(resized, shifts) ?: return rejected(RippleShift.UNEVEN)
        return RippleShift.apply(resized, fm, all)
    }

    /** [c] laid over [toUs] instead of [fromUs]: every point's offset scaled. */
    internal fun scaled(c: SpeedCurve, fromUs: Long, toUs: Long): SpeedCurve =
        if (fromUs == toUs) c
        else c.copy(points = c.points.map { it.copy(offsetUs = mulDiv(it.offsetUs, toUs, fromUs)) }
            .fold(ArrayList()) { acc, p -> if (acc.isNotEmpty() && acc.last().offsetUs == p.offsetUs) acc[acc.size - 1] = p else acc += p; acc })

    private fun mulDiv(a: Long, b: Long, c: Long): Long =
        BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).divide(BigInteger.valueOf(c)).longValueExact()

    private sealed interface Group {
        data class Ok(val anchor: Clip, val members: List<Pair<Track, Clip>>) : Group
        data class No(val reason: EditResult) : Group
    }

    private fun group(t: Timeline, clipId: String): Group {
        val anchor = t.clip(clipId) ?: return Group.No(rejected("That clip no longer exists."))
        if (!anchor.isMoving) return Group.No(rejected("Speed curves work on video and audio clips, not photos or freeze frames."))
        val ids = t.withLinked(listOf(clipId))
        t.lockedReason(t.trackIdsOf(ids))?.let { return Group.No(rejected(it)) }
        val members = t.allClips().filter { it.second.id in ids }.toList()
        if (members.any { (_, c) -> !c.isMoving }) return Group.No(rejected("A linked clip is a photo or freeze frame. Unlink it first."))
        if (members.groupBy { it.first.id }.any { it.value.size > 1 }) return Group.No(rejected("Linked clips on the same track can't change speed together. Unlink them first."))
        return Group.Ok(anchor, members)
    }
}
