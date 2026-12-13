package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.ChannelEasing
import com.vedit.core.model.keyframe.KeyChannel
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
        // Unclamped, so the channels the keyframe keys come back exactly as stored.
        keyframeNear(fm, clip, atUs)?.let { return clip.motion.valuesAt(it.offsetUs, clampToLimits = false)!!.applyTo(clip.visual) }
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
        keyframeNear(fm, clip, atUs)?.let { return clip.volumeAt(clip.startUs + it.offsetUs) }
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
            // Without volume keyframes the volume is one value (KF-11: only an animated channel gets keyframes).
            changed[id] = if (!animated(clip, KeyChannel.VOLUME)) clip.copy(volume = v) else {
                val offset = keyframeNear(fm, clip, atUs)?.offsetUs ?: offsetNear(fm, clip, atUs) ?: return rejected(OUTSIDE_ANIMATED_SOUND)
                val now = clip.valuesAt(clip.startUs + offset).copy(volume = v)
                clip.copy(keyframes = keyInto(clip.keyframes, offset, setOf(KeyChannel.VOLUME), now), volume = v)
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

    /** True if some keyframe of [clip] keys [c] (KF-11): changing [c] then adds or updates a keyframe for it. */
    fun animated(clip: Clip, c: KeyChannel): Boolean = clip.keyframes.any { it.keys(c) }

    /** The channels a keyframe can key on [clip]: the look's for pictures, volume for sound, settings for effects. */
    fun channelsOf(clip: Clip): Set<KeyChannel> = when {
        clip.kind == ClipKind.AUDIO -> setOf(KeyChannel.VOLUME)
        clip.isEffect -> setOf(KeyChannel.SETTINGS)
        else -> KeyChannel.LOOK
    }

    /** The channels [kf] keys that matter on [clip], in channel order. */
    fun keyedChannels(clip: Clip, kf: Keyframe): List<KeyChannel> = KeyChannel.entries.filter { kf.keys(it) && it in channelsOf(clip) }

    /** [keyframes] with [channels] keyed at [offset] to [values]: into the keyframe there, or a new one keying only them. */
    fun keyInto(keyframes: List<Keyframe>, offset: Long, channels: Set<KeyChannel>, values: KeyValues): List<Keyframe> {
        val existing = keyframes.firstOrNull { it.offsetUs == offset }
        return if (existing != null) keyframes.map { if (it === existing) it.withChannels(channels, values) else it }
        else (keyframes + Keyframe(offset, values, only = channels.takeIf { it.size < KeyChannel.entries.size })).sortedBy { it.offsetUs }
    }

    /** The keyframe within half a frame of [atUs] that keys [c], or null (the Advanced panel's diamond for [c], KF-11). */
    fun channelKeyNear(fm: FrameMath, clip: Clip, atUs: Long, c: KeyChannel): Keyframe? = keyframeNear(fm, clip, atUs)?.takeIf { it.keys(c) }

    /**
     * A property's own diamond (KF-11, Alight Motion-style): keys [c] alone at the playhead, holding the value it has there
     * (into the keyframe on that frame, or a new one), or, when [c] is keyed there, takes it out of that keyframe.
     */
    fun toggleChannel(t: Timeline, fm: FrameMath, clipId: String, atUs: Long, c: KeyChannel): EditResult = withClip(t, clipId) { clip ->
        val near = keyframeNear(fm, clip, atUs)
        if (near != null && near.keys(c)) return@withClip removeChannel(clip, near, c)
        val offset = near?.offsetUs ?: offsetNear(fm, clip, atUs) ?: return rejected(OUTSIDE)
        clip.copy(keyframes = keyInto(clip.keyframes, offset, setOf(c), clip.valuesAt(clip.startUs + offset)))
    }

    /** Takes [c] out of the keyframe at [offsetUs] (the keyframe tools' Delete for one property, KF-11). */
    fun removeChannelAtOffset(t: Timeline, clipId: String, offsetUs: Long, c: KeyChannel): EditResult = withClip(t, clipId) { clip ->
        val kf = clip.keyframes.firstOrNull { it.offsetUs == offsetUs } ?: return rejected("That keyframe no longer exists.")
        if (!kf.keys(c)) return rejected("This keyframe doesn't key ${c.label.lowercase()}.")
        removeChannel(clip, kf, c)
    }

    private fun removeChannel(clip: Clip, kf: Keyframe, c: KeyChannel): Clip {
        val rest = kf.without(c)
        return dropped(clip, if (rest == null) clip.keyframes - kf else clip.keyframes.map { if (it === kf) rest else it }, kf.offsetUs)
    }

    /**
     * [clip] with [keyframes] in place of its own. A channel that loses its last keyframe stops moving and keeps the
     * value it had at [atOffset] (the removed keyframe's time), so removing a keyframe never makes the clip jump there.
     */
    private fun dropped(clip: Clip, keyframes: List<Keyframe>, atOffset: Long): Clip {
        val v = clip.valuesAt(clip.startUs + atOffset)
        var base = KeyValues.of(clip.visual, clip.volume, clip.videoEffect?.values.orEmpty())
        for (c in KeyChannel.entries) if (animated(clip, c) && keyframes.none { it.keys(c) }) base = c.copy(v, base)
        return clip.copy(
            keyframes = keyframes, visual = base.applyTo(clip.visual), volume = base.volume,
            videoEffect = clip.videoEffect?.let { fx -> if (base.params == fx.values) fx else fx.copy(values = fx.def?.normalized(base.params) ?: fx.values) },
        )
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

    // A channel without keyframes shows the clip's plain value, so it keeps the one it had at the removed keyframe.
    private fun removeKeyframe(clip: Clip, kf: Keyframe): Clip = dropped(clip, clip.keyframes - kf, kf.offsetUs)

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

    /**
     * Sets how the motion leaves the keyframe at [offsetUs] (KF-01, KF-02). [curve] is used with [Easing.CUSTOM]. With
     * [channel] (KF-11) only that property's motion changes; without, every property's, and their own easings are dropped.
     */
    fun setEasing(t: Timeline, clipId: String, offsetUs: Long, easing: Easing, curve: BezierCurve? = null, channel: KeyChannel? = null): EditResult =
        withClip(t, clipId) { clip ->
            val kf = clip.keyframes.firstOrNull { it.offsetUs == offsetUs } ?: return rejected("That keyframe no longer exists.")
            if (channel != null && !kf.keys(channel)) return rejected("This keyframe doesn't key ${channel.label.lowercase()}.")
            val was = if (channel == null) kf.timing else kf.timingFor(channel)
            val custom = if (easing == Easing.CUSTOM) (curve ?: was).clamped() else null
            val updated = if (channel == null) kf.copy(easing = easing, curve = custom, channelEasing = emptyMap())
            else kf.copy(channelEasing = kf.channelEasing + (channel to ChannelEasing(easing, custom))).normalized()
            clip.copy(keyframes = clip.keyframes.map { if (it === kf) updated else it })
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
            // KF-11 (Alight Motion-style): a changed property that has keyframes is keyed at the playhead, alone; one
            // without keyframes simply takes its new value, as on a clip without any keyframes.
            val changedChannels = KeyChannel.changed(KeyValues.of(before), KeyValues.of(after)).filter { it in KeyChannel.LOOK }
            val keyed = changedChannels.filter { animated(clip, it) }.toSet()
            var base = KeyValues.of(clip.visual)
            for (c in changedChannels) if (c !in keyed) base = c.copy(KeyValues.of(after), base)
            val look = base.applyTo(after)
            changed[id] = if (keyed.isEmpty()) clip.copy(visual = look) else {
                // Into the keyframe within half a frame of the playhead, else a new one on the nearest frame (M3 Part C2).
                val offset = near?.offsetUs ?: offsetNear(fm, clip, atUs) ?: return rejected(OUTSIDE_ANIMATED)
                val now = KeyValues.of(after, clip.volume, clip.videoEffect?.values.orEmpty()).let { a ->
                    var v = clip.valuesAt(clip.startUs + offset)
                    for (c in keyed) v = c.copy(a, v)
                    v
                }
                clip.copy(keyframes = keyInto(clip.keyframes, offset, keyed, now), visual = look)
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
