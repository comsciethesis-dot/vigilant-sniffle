package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.effect.VideoEffect
import com.vedit.core.model.keyframe.Keyframe

/**
 * Effect clips (FX-01, FX-02, KF-05): adding at the playhead or over a clip, replacing the effect, changing its
 * settings (with auto-keyframing, as for volume and the look) and choosing what it applies to. Move, trim, split,
 * duplicate, delete, copy and drag-and-drop are the ordinary clip edits. Every function is one pure edit, so one
 * undo step.
 */
object EffectEdits {
    /** Length of a new effect clip, unless the clip under the playhead ends sooner. */
    const val DEFAULT_DURATION_US = 3_000_000L

    /**
     * Adds effect [effectId] at the playhead [atUs] (snapped to a frame): [DEFAULT_DURATION_US] long, or up to the end
     * of the picture clip under the playhead if that is sooner, applied to all layers below. It goes on the lowest
     * unlocked effects track that is free there, or on a new effects track above the topmost video or effects track.
     * The new clip is selected.
     */
    fun add(t: Timeline, fm: FrameMath, atUs: Long, effectId: String): EditResult {
        val def = EffectRegistry.byId(effectId) ?: return rejected("Unknown effect.")
        val start = fm.nearestFrame(atUs).coerceAtLeast(0)
        var end = start + fm.nearestFrame(DEFAULT_DURATION_US).coerceAtLeast(1)
        t.topVisualClipAt(fm.timeOf(start))?.let { under -> if (under.endUs > fm.timeOf(start)) end = minOf(end, fm.frameOf(under.endUs)) }
        if (end <= start) end = start + 1
        val gen = t.ids()
        val id = gen.clip()
        val clip = Clip(id, "", ClipKind.EFFECT, fm.timeOf(start), fm.timeOf(end), videoEffect = VideoEffect.of(def, VideoEffect.seedFor(id)))
        val free = t.placementOrder(TrackKind.EFFECT).firstOrNull { !it.locked && it.overlapping(clip.startUs, clip.endUs) == null }
        val placed = if (free != null) {
            t.replaceTracks(mapOf(free.id to free.copy(clips = free.clips + clip).sorted()))
        } else {
            val at = t.tracks.indexOfFirst { it.kind == TrackKind.VIDEO || it.kind == TrackKind.EFFECT }.let { if (it < 0) t.tracks.indexOfFirst { tr -> tr.kind == TrackKind.AUDIO } else it }
            val (withTrack, track) = t.withNewTrackAt(TrackKind.EFFECT, if (at < 0) t.tracks.size else at, gen)
            withTrack.replaceTracks(mapOf(track.id to track.copy(clips = listOf(clip))))
        }
        return applied(gen.commit(placed), setOf(id))
    }

    /**
     * Adds effect [effectId] over video or photo clip [clipId] (the clip's Effects button): the same span, on an effects
     * track directly above the clip's track (a free one there, else a new one), applied to that clip's layer only
     * (Main track only when it is the main track). The new clip is selected.
     */
    fun addOnClip(t: Timeline, clipId: String, effectId: String, aboveTrackId: String? = null): EditResult {
        val def = EffectRegistry.byId(effectId) ?: return rejected("Unknown effect.")
        val under = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (under.kind != ClipKind.VIDEO && under.kind != ClipKind.IMAGE && under.kind != ClipKind.COLOR) return rejected("Select a video, photo or colour clip first.")
        val track = t.trackOf(clipId)!!
        val gen = t.ids()
        val id = gen.clip()
        val main = DropEdits.mainTrack(t)?.id == track.id
        val fx = VideoEffect.of(def, VideoEffect.seedFor(id), if (main) EffectTarget.MAIN_TRACK else EffectTarget.ONE_LAYER, if (main) null else track.id)
        val clip = Clip(id, "", ClipKind.EFFECT, under.startUs, under.endUs, videoEffect = fx)
        // [aboveTrackId]: an effects track between the clip and the new effect (a colour clip goes above the clip's chroma key).
        val index = aboveTrackId?.let { id -> t.tracks.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: t.tracks.indexOf(track)
        val above = t.tracks.getOrNull(index - 1)
        val placed = if (above != null && above.kind == TrackKind.EFFECT && !above.locked && above.overlapping(clip.startUs, clip.endUs) == null) {
            t.replaceTracks(mapOf(above.id to above.copy(clips = above.clips + clip).sorted()))
        } else {
            val (withTrack, newTrack) = t.withNewTrackAt(TrackKind.EFFECT, index, gen)
            withTrack.replaceTracks(mapOf(newTrack.id to newTrack.copy(clips = listOf(clip))))
        }
        return applied(gen.commit(placed), setOf(id))
    }

    /**
     * Replaces effect clip [clipId]'s effect with [effectId]. Settings the two effects share (same id and kind, for example
     * Strength) keep their values and keyframes; the others start at the new effect's defaults. Place, length, Apply to,
     * seed and keyframe times stay.
     */
    fun replace(t: Timeline, clipId: String, effectId: String): EditResult {
        val def = EffectRegistry.byId(effectId) ?: return rejected("Unknown effect.")
        val clip = effectClip(t, clipId) ?: return rejected(NOT_EFFECT)
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        val old = clip.videoEffect!!
        if (old.effectId == effectId && !old.disabled) return applied(t)
        val oldDef = old.def
        val shared = def.settings.filter { s -> oldDef?.setting(s.id)?.let { it::class == s::class } == true }.flatMap { it.keys }.toSet()
        fun carry(values: Map<String, Double>): Map<String, Double> = def.normalized(def.defaults + values.filterKeys { it in shared })
        val fx = old.copy(effectId = def.id, values = carry(old.values), disabled = false, lutId = old.lutId.takeIf { def.id == old.effectId })
        val kfs = clip.keyframes.map { it.copy(values = it.values.copy(params = carry(it.values.params))) }
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { clip.copy(videoEffect = fx, keyframes = kfs) })
    }

    /**
     * The settings the editor shows and edits at [atUs]: the keyframe's own when the playhead is on one, else the animated
     * values on the frame where a new keyframe would go, else the clip's values. Every key present, in range.
     */
    fun valuesAt(fm: FrameMath, clip: Clip, atUs: Long): Map<String, Double> {
        val fx = clip.videoEffect ?: return emptyMap()
        val def = fx.def ?: return fx.values
        if (clip.keyframes.isEmpty()) return def.normalized(fx.values)
        KeyframeEdits.keyframeNear(fm, clip, atUs)?.let { return def.normalized(clip.valuesAt(clip.startUs + it.offsetUs).params) }
        val offset = KeyframeEdits.offsetNear(fm, clip, atUs) ?: return def.normalized(clip.valuesAt(atUs).params)
        return def.normalized(clip.valuesAt(clip.startUs + offset).params)
    }

    /**
     * Sets some of effect clip [clipId]'s settings at the playhead [atUs] (KF-05), the way volume and the look are set: a
     * clip without keyframes takes them directly; a clip with keyframes gets them in the keyframe within half a frame of
     * the playhead, or in a new one on the nearest frame. Values are kept in range. Refused when the playhead is outside
     * an animated clip.
     */
    fun setValuesAt(t: Timeline, fm: FrameMath, clipId: String, atUs: Long, changes: Map<String, Double>): EditResult {
        val clip = effectClip(t, clipId) ?: return rejected(NOT_EFFECT)
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        val fx = clip.videoEffect!!
        val def = fx.def ?: return rejected("This effect isn't known to this version of the app, so it can't be adjusted.")
        // Without settings keyframes the settings are one set of values (KF-11: only an animated channel gets keyframes).
        val updated = if (!KeyframeEdits.animated(clip, com.vedit.core.model.keyframe.KeyChannel.SETTINGS)) {
            clip.copy(videoEffect = fx.copy(values = def.normalized(fx.values + changes)))
        } else {
            val offset = KeyframeEdits.keyframeNear(fm, clip, atUs)?.offsetUs ?: KeyframeEdits.offsetNear(fm, clip, atUs) ?: return rejected(OUTSIDE_ANIMATED)
            val at = clip.valuesAt(clip.startUs + offset)
            val now = def.normalized(at.params + changes)
            val kfs = KeyframeEdits.keyInto(clip.keyframes, offset, setOf(com.vedit.core.model.keyframe.KeyChannel.SETTINGS), at.copy(params = now))
            clip.copy(keyframes = kfs, videoEffect = fx.copy(values = now))
        }
        return if (updated == clip) applied(t) else applied(ClipEdits.mapClips(t, setOf(clipId)) { updated })
    }

    /** Puts setting [settingId] of effect clip [clipId] back to its default at the playhead (Reset). */
    fun resetAt(t: Timeline, fm: FrameMath, clipId: String, atUs: Long, settingId: String): EditResult {
        val clip = effectClip(t, clipId) ?: return rejected(NOT_EFFECT)
        val setting = clip.videoEffect?.def?.setting(settingId) ?: return rejected("That setting no longer exists.")
        return setValuesAt(t, fm, clipId, atUs, setting.defaults)
    }

    /**
     * The layers effect clip [clipId] may be applied to on its own ([EffectTarget.ONE_LAYER]): video, photo, text and subtitle
     * tracks below its effects track, top first. Layers above it are never changed.
     */
    fun layersBelow(t: Timeline, clipId: String): List<Track> {
        val track = t.trackOf(clipId) ?: return emptyList()
        val index = t.tracks.indexOf(track)
        return t.tracks.drop(index + 1).filter { it.kind.isVisual && it.kind != TrackKind.EFFECT }
    }

    /**
     * What effect clip [clipId] applies to (FX-02). [EffectTarget.ONE_LAYER] needs [trackId], a layer below the effects
     * track; [EffectTarget.MAIN_TRACK] needs the main track below it.
     */
    fun setTarget(t: Timeline, clipId: String, target: EffectTarget, trackId: String? = null): EditResult {
        val clip = effectClip(t, clipId) ?: return rejected(NOT_EFFECT)
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        val below = layersBelow(t, clipId)
        val fx = clip.videoEffect!!
        val changed = when (target) {
            EffectTarget.ALL_BELOW -> fx.copy(target = target, targetTrackId = null)
            EffectTarget.MAIN_TRACK -> {
                val main = DropEdits.mainTrack(t) ?: return rejected("There is no main video track.")
                if (below.none { it.id == main.id }) return rejected("The main track is above this effect, so the effect can't change it. Move the effects track higher first.")
                fx.copy(target = target, targetTrackId = null)
            }
            EffectTarget.ONE_LAYER -> {
                val id = trackId ?: return rejected("Choose the layer to apply the effect to.")
                if (below.none { it.id == id }) return rejected("Only layers below the effects track can be chosen.")
                fx.copy(target = target, targetTrackId = id)
            }
        }
        if (changed == fx) return applied(t)
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { it.copy(videoEffect = changed) })
    }

    private fun effectClip(t: Timeline, clipId: String): Clip? = t.clip(clipId)?.takeIf { it.isEffect && it.videoEffect != null }

    const val NOT_EFFECT = "Select an effect clip first."
    const val OUTSIDE_ANIMATED = "This effect has keyframes. Move the playhead over it to change its settings at that moment."
}
