package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.visual.ClipVisual
import kotlin.math.abs

/**
 * Keyframe edits (KF-01..KF-08), CapCut-style. Keyframes belong to video, photo and text clips. Their times
 * are frames counted from the clip's start ([offsetAt]); a keyframe is added for the clip's look at the
 * playhead, and once a clip has keyframes every change of an animated value at the playhead adds or updates
 * the keyframe there ([setVisualAt]). Every function is one pure edit, so one undo step.
 */
object KeyframeEdits {

    /** Frame [k] of [clip] as a keyframe offset (time since the clip's start). */
    fun offsetOf(fm: FrameMath, clip: Clip, k: Long): Long = fm.timeOf(fm.startFrame(clip) + k) - clip.startUs

    /** The keyframe offset of the frame under [atUs], or null when [atUs] is outside the clip. */
    fun offsetAt(fm: FrameMath, clip: Clip, atUs: Long): Long? {
        val k = fm.frameOf(atUs) - fm.startFrame(clip)
        return if (k in 0 until fm.frames(clip)) offsetOf(fm, clip, k) else null
    }

    /** The keyframe of [clip] on the frame under [atUs], or null. */
    fun keyframeAt(fm: FrameMath, clip: Clip, atUs: Long): Keyframe? {
        val offset = offsetAt(fm, clip, atUs) ?: return null
        return clip.keyframes.firstOrNull { it.offsetUs == offset }
    }

    /**
     * The keyframe of [clip] within half a frame of [atUs] (M3 Part C2), or null: the diamond button is filled
     * there, removes it, and every change at the playhead goes into it. This includes keyframes on the clip's
     * first and last frames, and a playhead that stopped between frame starts. The nearest one wins.
     */
    fun keyframeNear(fm: FrameMath, clip: Clip, atUs: Long): Keyframe? {
        if (clip.keyframes.isEmpty()) return null
        val half = halfFrame(fm, atUs)
        val last = offsetOf(fm, clip, fm.frames(clip) - 1)
        return clip.keyframes.filter { it.offsetUs in 0..last && abs(clip.startUs + it.offsetUs - atUs) <= half }
            .minByOrNull { abs(clip.startUs + it.offsetUs - atUs) }
    }

    /**
     * Where a new keyframe for the playhead [atUs] goes: the frame start nearest to it, kept inside the clip,
     * so it is always within half a frame of the playhead ([keyframeNear] finds it there). Null when the
     * playhead is more than half a frame outside the clip.
     */
    fun offsetNear(fm: FrameMath, clip: Clip, atUs: Long): Long? {
        val half = halfFrame(fm, atUs)
        if (atUs < clip.startUs - half || atUs >= clip.endUs) return null
        val n = fm.frames(clip)
        if (n <= 0) return null
        return offsetOf(fm, clip, (fm.nearestFrame(atUs) - fm.startFrame(clip)).coerceIn(0, n - 1))
    }

    private fun halfFrame(fm: FrameMath, atUs: Long): Long {
        val f = fm.nearestFrame(atUs)
        return (fm.timeOf(f + 1) - fm.timeOf(f)) / 2
    }

    /**
     * The clip's look as the editor edits it at [atUs]: the keyframe's own values when the playhead is on one
     * ([keyframeNear]), so a change there keeps the other values exactly; otherwise the animation's look on
     * the frame where a new keyframe would go ([offsetNear]).
     */
    fun lookAt(fm: FrameMath, clip: Clip, atUs: Long): ClipVisual {
        if (clip.keyframes.isEmpty()) return clip.visual
        keyframeNear(fm, clip, atUs)?.let { return it.values.applyTo(clip.visual) }
        val offset = offsetNear(fm, clip, atUs) ?: return clip.visualAt(atUs)
        return clip.visualAt(clip.startUs + offset)
    }

    /**
     * True for clips that can be animated: videos, photos and text clips (subtitle cues follow their track), and
     * audio clips, whose keyframes animate their volume (KF-04).
     */
    fun animatable(clip: Clip): Boolean =
        clip.kind.trackKind == TrackKind.VIDEO || clip.kind == ClipKind.TEXT || clip.kind == ClipKind.AUDIO || (clip.isEffect && clip.videoEffect?.def != null)

    /**
     * The volume the editor shows and edits at [atUs] (KF-04): the keyframe's own volume when the playhead is on
     * one, else the animated volume on the frame where a new keyframe would go, else the clip's volume.
     */
    fun volumeAt(fm: FrameMath, clip: Clip, atUs: Long): Double {
        if (clip.keyframes.isEmpty()) return clip.volume
        keyframeNear(fm, clip, atUs)?.let { return it.values.volume }
        val offset = offsetNear(fm, clip, atUs) ?: return clip.volumeAt(atUs)
        return clip.volumeAt(clip.startUs + offset)
    }

    /**
     * Sets the volume of the audio clips [clipIds] at the playhead [atUs] (AUD-03, KF-04), the way [setVisualAt]
     * sets a look: a clip without keyframes just takes [volume]; a clip with keyframes gets it in the keyframe
     * within half a frame of the playhead, or in a new one on the nearest frame. Refused when the playhead is
     * outside an animated clip.
     */
    fun setVolumeAt(t: Timeline, fm: FrameMath, clipIds: Collection<String>, atUs: Long, volume: Double): EditResult {
        val ids = clipIds.filter { t.clip(it)?.kind == ClipKind.AUDIO }.toSet()
        if (ids.isEmpty()) return rejected("Select a clip with sound first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        val v = com.vedit.core.model.audio.AudioGain.clampVolume(volume)
        val changed = HashMap<String, Clip>()
        for (id in ids) {
            val clip = t.clip(id)!!
            changed[id] = if (clip.keyframes.isEmpty()) clip.copy(volume = v) else {
                val offset = keyframeNear(fm, clip, atUs)?.offsetUs ?: offsetNear(fm, clip, atUs) ?: return rejected(OUTSIDE_ANIMATED_SOUND)
                val existing = clip.keyframes.firstOrNull { it.offsetUs == offset }
                val kfs = if (existing != null) clip.keyframes.map { if (it === existing) it.copy(values = it.values.copy(volume = v)) else it }
                else (clip.keyframes + Keyframe(offset, clip.valuesAt(clip.startUs + offset).copy(volume = v))).sortedBy { it.offsetUs }
                clip.copy(keyframes = kfs, volume = v)
            }
        }
        return applied(ClipEdits.mapClips(t, ids) { changed[it.id] ?: it })
    }

    /** The diamond button: adds a keyframe of the look at the playhead, or removes the one on that frame. */
    fun toggle(t: Timeline, fm: FrameMath, clipId: String, atUs: Long): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        return if (keyframeNear(fm, clip, atUs) != null) remove(t, fm, clipId, atUs) else add(t, fm, clipId, atUs)
    }

    /** Adds a keyframe holding the clip's look at the playhead (KF-06). */
    fun add(t: Timeline, fm: FrameMath, clipId: String, atUs: Long): EditResult = withClip(t, clipId) { clip ->
        val offset = offsetNear(fm, clip, atUs) ?: return rejected(OUTSIDE)
        if (clip.keyframes.any { it.offsetUs == offset } || keyframeNear(fm, clip, atUs) != null) return rejected("There is already a keyframe on this frame.")
        // The look the clip has on that frame, which is what the preview shows with the playhead there.
        val kf = Keyframe(offset, clip.valuesAt(clip.startUs + offset))
        clip.copy(keyframes = (clip.keyframes + kf).sortedBy { it.offsetUs })
    }

    /** Removes the keyframe on the frame under [atUs]. The clip keeps the look the animation had there. */
    fun remove(t: Timeline, fm: FrameMath, clipId: String, atUs: Long): EditResult = withClip(t, clipId) { clip ->
        val kf = keyframeNear(fm, clip, atUs) ?: return rejected("There is no keyframe on this frame.")
        removeKeyframe(clip, kf)
    }

    /** Removes the keyframe at [offsetUs] (a selected diamond on the timeline). */
    fun removeAtOffset(t: Timeline, clipId: String, offsetUs: Long): EditResult = withClip(t, clipId) { clip ->
        val kf = clip.keyframes.firstOrNull { it.offsetUs == offsetUs } ?: return rejected("That keyframe no longer exists.")
        removeKeyframe(clip, kf)
    }

    private fun removeKeyframe(clip: Clip, kf: Keyframe): Clip {
        val rest = clip.keyframes - kf
        // Without keyframes the clip shows its plain look, so it keeps the values of the last one removed.
        return if (rest.isNotEmpty()) clip.copy(keyframes = rest)
        else clip.copy(
            keyframes = rest, visual = kf.values.applyTo(clip.visual), volume = kf.values.volume,
            videoEffect = clip.videoEffect?.let { fx -> fx.copy(values = fx.def?.normalized(kf.values.params) ?: fx.values) },
        )
    }

    /**
     * Moves the keyframe at [offsetUs] to the frame under timeline time [toUs], kept inside the clip (KF-06).
     * Refused when another keyframe is on that frame.
     */
    /** Where a keyframe dragged to timeline time [toUs] lands: the nearest frame, kept inside [clip]. */
    fun targetOffset(fm: FrameMath, clip: Clip, toUs: Long): Long =
        offsetOf(fm, clip, (fm.nearestFrame(toUs) - fm.startFrame(clip)).coerceIn(0, fm.frames(clip) - 1))

    fun move(t: Timeline, fm: FrameMath, clipId: String, offsetUs: Long, toUs: Long): EditResult = withClip(t, clipId) { clip ->
        val kf = clip.keyframes.firstOrNull { it.offsetUs == offsetUs } ?: return rejected("That keyframe no longer exists.")
        val target = targetOffset(fm, clip, toUs)
        if (target == offsetUs) return applied(t)
        if (clip.keyframes.any { it.offsetUs == target }) return rejected("There is already a keyframe on that frame.")
        clip.copy(keyframes = (clip.keyframes - kf + kf.copy(offsetUs = target)).sortedBy { it.offsetUs })
    }

    /** Sets how the motion leaves the keyframe at [offsetUs] (KF-01, KF-02). [curve] is used with [Easing.CUSTOM]. */
    fun setEasing(t: Timeline, clipId: String, offsetUs: Long, easing: Easing, curve: BezierCurve? = null): EditResult = withClip(t, clipId) { clip ->
        val kf = clip.keyframes.firstOrNull { it.offsetUs == offsetUs } ?: return rejected("That keyframe no longer exists.")
        val custom = if (easing == Easing.CUSTOM) (curve ?: kf.curve ?: kf.timing).clamped() else null
        clip.copy(keyframes = clip.keyframes.map { if (it === kf) kf.copy(easing = easing, curve = custom) else it })
    }

    /**
     * Pastes copied keyframes onto [clipId] (KF-08), replacing its own, at the same offsets from the clip's
     * start (put on this project's frame grid). Keyframes past the clip's end are kept, as after a trim.
     */
    fun paste(t: Timeline, fm: FrameMath, clipId: String, keyframes: List<Keyframe>): EditResult = withClip(t, clipId) { clip ->
        if (keyframes.isEmpty()) return rejected("Copy a clip's keyframes first.")
        fm.canonicalKeyframes(clip.copy(keyframes = keyframes.sortedBy { it.offsetUs }))
    }

    /**
     * Changes the look of [clipIds] at the playhead [atUs] (auto-keyframing, KF-06). A clip without keyframes
     * just takes the new look. A clip with keyframes gets the change in its keyframe on that frame, which is
     * added if needed; changing only what isn't animated (flip, fit, background, blend) adds none. Refused
     * when an animated value would change while the playhead is outside an animated clip.
     */
    fun setVisualAt(t: Timeline, fm: FrameMath, clipIds: Collection<String>, atUs: Long, change: (ClipVisual) -> ClipVisual): EditResult {
        val ids = VisualEdits.visualIds(t, clipIds)
        if (ids.isEmpty()) return rejected("Select a video, photo or text clip first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        val changed = HashMap<String, Clip>()
        for (id in ids) {
            val clip = t.clip(id)!!
            val near = keyframeNear(fm, clip, atUs)
            val before = lookAt(fm, clip, atUs)
            val after = change(before).clamped()
            changed[id] = when {
                clip.keyframes.isEmpty() -> clip.copy(visual = after)
                KeyValues.of(after) == KeyValues.of(before) -> clip.copy(visual = KeyValues.of(clip.visual).applyTo(after))
                else -> {
                    // Into the keyframe within half a frame of the playhead, else a new one on the nearest frame (M3 Part C2).
                    val offset = near?.offsetUs ?: offsetNear(fm, clip, atUs) ?: return rejected(OUTSIDE_ANIMATED)
                    val values = KeyValues.of(after)
                    val existing = clip.keyframes.firstOrNull { it.offsetUs == offset }
                    val kfs = if (existing != null) clip.keyframes.map { if (it === existing) it.copy(values = values) else it }
                    else (clip.keyframes + Keyframe(offset, values)).sortedBy { it.offsetUs }
                    clip.copy(keyframes = kfs, visual = KeyValues.of(clip.visual).applyTo(after))
                }
            }
        }
        return applied(ClipEdits.mapClips(t, ids) { changed[it.id] ?: it })
    }

    private inline fun withClip(t: Timeline, clipId: String, change: (Clip) -> Clip): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (!animatable(clip)) return rejected("Only video, photo, text, audio and effect clips can be animated.")
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        val updated = change(clip)
        return if (updated == clip) applied(t) else applied(ClipEdits.mapClips(t, setOf(clipId)) { updated })
    }

    const val OUTSIDE = "Move the playhead over the clip to add a keyframe."
    const val OUTSIDE_ANIMATED = "This clip is animated. Move the playhead over it to change its look at that moment."
    const val OUTSIDE_ANIMATED_SOUND = "This clip's volume has keyframes. Move the playhead over it to change the volume at that moment."
}
