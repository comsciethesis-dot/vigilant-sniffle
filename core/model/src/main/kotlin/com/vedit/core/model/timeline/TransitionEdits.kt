package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.transition.PlacedTransition
import com.vedit.core.model.transition.Transition
import com.vedit.core.model.transition.TransitionRegistry
import com.vedit.core.model.transition.Transitions

/**
 * Transition edits (FX-08..FX-11): each a pure function, one undo step. A transition is addressed by the clip before
 * its cut ([fromClipId]); the clip after it must touch it on the same video track.
 */
object TransitionEdits {
    const val NO_NEXT = "A transition needs another video or photo clip starting right where this one ends, on the same track."
    const val NONE_HERE = "There is no transition at the end of this clip."

    private fun track(t: Timeline, clipId: String): Track? = t.trackOf(clipId)

    /** The transition after [fromClipId] as it stands, or null. */
    fun at(t: Timeline, fromClipId: String): PlacedTransition? = track(t, fromClipId)?.let { Transitions.after(it, fromClipId) }

    /** Whether a transition can go at the end of [clipId], and the longest one that fits; null with the reason when not. */
    fun room(t: Timeline, clipId: String): Pair<Long?, String?> {
        val tr = track(t, clipId) ?: return null to "That clip no longer exists."
        val next = Transitions.nextTouching(tr, clipId) ?: return null to NO_NEXT
        val max = Transitions.maxDurationUs(tr.clips.first { it.id == clipId }, next)
        if (max < TransitionRegistry.MIN_DURATION_US) return null to "These clips are too short for a transition: each needs at least 0.1 s."
        return max to null
    }

    /**
     * Puts transition [typeId] at the cut after [fromClipId]. An existing transition there keeps its length, easing and
     * sound setting and takes the new kind's default settings; a new one is 0.5 s long (shorter if the clips are).
     */
    fun set(t: Timeline, fm: FrameMath, fromClipId: String, typeId: String): EditResult {
        val def = TransitionRegistry.byId(typeId) ?: return rejected("That transition is unknown.")
        val (max, why) = room(t, fromClipId)
        if (max == null) return rejected(why!!)
        val tr = track(t, fromClipId)!!
        t.lockedReason(listOf(tr.id))?.let { return rejected(it) }
        val next = Transitions.nextTouching(tr, fromClipId)!!
        val old = tr.transitions.firstOrNull { it.fromClipId == fromClipId && it.toClipId == next.id }
        val made = old?.copy(typeId = def.id, values = def.defaults)
            ?: Transition(fromClipId, next.id, def.id, fit(fm, TransitionRegistry.DEFAULT_DURATION_US, max), values = def.defaults)
        return put(t, tr, made.copy(durationUs = fit(fm, made.durationUs, max)))
    }

    /**
     * Puts a whole transition (a preset, FX-11) at the cut after [fromClipId], kind, length, easing, settings and sound,
     * its length shortened to what the clips allow.
     */
    fun setFull(t: Timeline, fm: FrameMath, fromClipId: String, like: Transition): EditResult {
        val def = TransitionRegistry.byId(like.typeId) ?: return rejected("That transition is unknown to this version of the app.")
        val (max, why) = room(t, fromClipId)
        if (max == null) return rejected(why!!)
        val tr = track(t, fromClipId)!!
        t.lockedReason(listOf(tr.id))?.let { return rejected(it) }
        val next = Transitions.nextTouching(tr, fromClipId)!!
        return put(t, tr, like.copy(fromClipId = fromClipId, toClipId = next.id, values = def.normalized(like.values), durationUs = fit(fm, like.durationUs, max)))
    }

    /** Removes the transition after [fromClipId]: a plain cut again. */
    fun remove(t: Timeline, fromClipId: String): EditResult {
        val tr = track(t, fromClipId) ?: return rejected(NONE_HERE)
        if (tr.transitions.none { it.fromClipId == fromClipId }) return rejected(NONE_HERE)
        t.lockedReason(listOf(tr.id))?.let { return rejected(it) }
        return applied(t.replaceTracks(mapOf(tr.id to tr.copy(transitions = tr.transitions.filterNot { it.fromClipId == fromClipId }))))
    }

    /** Sets the length, on whole frames, within 0.1 s and what the two clips allow. */
    fun setDuration(t: Timeline, fm: FrameMath, fromClipId: String, durationUs: Long): EditResult =
        change(t, fromClipId) { p -> p.transition.copy(durationUs = fit(fm, durationUs, Transitions.maxDurationUs(p.from, p.to))) }

    fun setEasing(t: Timeline, fromClipId: String, easing: Easing): EditResult {
        if (easing == Easing.CUSTOM || easing == Easing.OVERSHOOT) return rejected("Transitions use the four preset curves.")
        return change(t, fromClipId) { it.transition.copy(easing = easing) }
    }

    /** Sets one of the kind's settings (clamped to its range). */
    fun setValue(t: Timeline, fromClipId: String, key: String, value: Double): EditResult = change(t, fromClipId) { p ->
        val def = p.transition.def ?: return@change null
        val s = def.setting(key) ?: return@change null
        p.transition.copy(values = def.normalized(p.transition.values + (key to s.clamp(value))))
    }

    fun setAudioCrossfade(t: Timeline, fromClipId: String, on: Boolean): EditResult = change(t, fromClipId) { it.transition.copy(audioCrossfade = on) }

    /**
     * Apply to all: the transition after [fromClipId] (kind, length, easing, settings, sound) at every cut of its track
     * where one fits, each shortened to what its clips allow. The selection is unchanged.
     */
    fun applyToAll(t: Timeline, fm: FrameMath, fromClipId: String): EditResult {
        val tr = track(t, fromClipId) ?: return rejected(NONE_HERE)
        val src = Transitions.after(tr, fromClipId)?.transition ?: return rejected(NONE_HERE)
        t.lockedReason(listOf(tr.id))?.let { return rejected(it) }
        val made = tr.clips.mapNotNull { a ->
            val b = Transitions.nextTouching(tr, a.id) ?: return@mapNotNull null
            val max = Transitions.maxDurationUs(a, b)
            if (max < TransitionRegistry.MIN_DURATION_US) return@mapNotNull null
            src.copy(fromClipId = a.id, toClipId = b.id, durationUs = fit(fm, src.durationUs, max))
        }
        return applied(t.replaceTracks(mapOf(tr.id to tr.copy(transitions = made))))
    }

    /** Number of cuts on the track of [clipId] where a transition can go. */
    fun cutCount(t: Timeline, clipId: String): Int {
        val tr = track(t, clipId) ?: return 0
        return tr.clips.count { a -> Transitions.nextTouching(tr, a.id)?.let { b -> Transitions.maxDurationUs(a, b) >= TransitionRegistry.MIN_DURATION_US } == true }
    }

    private fun change(t: Timeline, fromClipId: String, f: (PlacedTransition) -> Transition?): EditResult {
        val tr = track(t, fromClipId) ?: return rejected(NONE_HERE)
        val p = Transitions.after(tr, fromClipId) ?: return rejected(NONE_HERE)
        t.lockedReason(listOf(tr.id))?.let { return rejected(it) }
        val made = f(p) ?: return rejected("That setting doesn't belong to this transition.")
        return put(t, tr, made)
    }

    private fun put(t: Timeline, tr: Track, made: Transition): EditResult {
        val list = tr.transitions.filterNot { it.fromClipId == made.fromClipId } + made
        return applied(t.replaceTracks(mapOf(tr.id to tr.copy(transitions = list.sortedBy { tid -> tr.clips.indexOfFirst { it.id == tid.fromClipId } }))))
    }

    /** [us] on whole frames, within 0.1 s and [max]. */
    private fun fit(fm: FrameMath, us: Long, max: Long): Long {
        val snapped = fm.snap(us).coerceAtLeast(TransitionRegistry.MIN_DURATION_US)
        return if (snapped <= max) snapped else max
    }
}
