package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.effect.EffectTarget

/**
 * Colour clips (COL-01..COL-07, VID-11): Adjust and Chroma key are effect clips ([ColorDefs]), so adding at the playhead,
 * settings, keyframes, Apply to, split and delete are the effect edits ([EffectEdits]). These are the colour-only edits.
 * Every function is one pure edit, so one undo step.
 */
object ColorEdits {
    /**
     * The colour tool [toolId] of picture clip [clipId] (its Adjust, Filters or Chroma key button): the clip of that tool that
     * already spans exactly this clip and applies to its layer is selected, else a new one is added over it
     * ([EffectEdits.addOnClip]). A chroma key goes below an Adjust of the same clip, so the key reads the clip's own colours.
     */
    fun openOnClip(t: Timeline, clipId: String, toolId: String): EditResult {
        if (!ColorDefs.isColorTool(toolId)) return rejected("Unknown colour tool.")
        val under = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (under.kind != ClipKind.VIDEO && under.kind != ClipKind.IMAGE) return rejected("Select a video or photo clip first.")
        existingOn(t, under, toolId)?.let { return applied(t, setOf(it.id)) }
        val key = if (ColorDefs.isColor(toolId)) existingOn(t, under, ColorDefs.CHROMA_ID)?.let { t.trackOf(it.id)?.id } else null
        return EffectEdits.addOnClip(t, clipId, toolId, aboveTrackId = key)
    }

    /**
     * Auto enhance (AI-14): the Adjust clip of picture clip [clipId] (found or added, as [openOnClip]) gets [values] at its
     * start, the way the sliders set them. One edit, so one undo step; the Adjust clip is selected.
     */
    fun autoEnhance(t: Timeline, fm: FrameMath, clipId: String, values: Map<String, Double>): EditResult {
        val opened = openOnClip(t, clipId, ColorDefs.ADJUST_ID) as? EditResult.Applied ?: return openOnClip(t, clipId, ColorDefs.ADJUST_ID)
        val adjust = opened.selection?.singleOrNull()?.let { opened.timeline.clip(it) } ?: return rejected("The Adjust clip could not be made.")
        return when (val r = EffectEdits.setValuesAt(opened.timeline, fm, adjust.id, adjust.startUs, values)) {
            is EditResult.Applied -> applied(r.timeline, setOf(adjust.id))
            is EditResult.Rejected -> r
        }
    }

    /** The clip of colour tool [toolId] that spans exactly [under] and applies to its layer only, or null. */
    fun existingOn(t: Timeline, under: Clip, toolId: String): Clip? {
        val track = t.trackOf(under.id) ?: return null
        val main = DropEdits.mainTrack(t)?.id == track.id
        val index = t.tracks.indexOf(track)
        return t.tracks.take(index).filter { it.kind == TrackKind.EFFECT }.flatMap { it.clips }.firstOrNull { c ->
            val fx = c.videoEffect ?: return@firstOrNull false
            fx.effectId == toolId && c.startUs == under.startUs && c.endUs == under.endUs &&
                ((main && fx.target == EffectTarget.MAIN_TRACK) || (fx.target == EffectTarget.ONE_LAYER && fx.targetTrackId == track.id))
        }
    }

    /** Sets the `.cube` LUT of Adjust clip [clipId] (COL-06) by its library id, or removes it with null. */
    fun setLut(t: Timeline, clipId: String, lutId: String?): EditResult {
        val clip = adjustClip(t, clipId) ?: return rejected(NOT_ADJUST)
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        val fx = clip.videoEffect!!
        if (fx.lutId == lutId) return applied(t)
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { it.copy(videoEffect = fx.copy(lutId = lutId)) })
    }

    /**
     * Uses built-in filter [index] (COL-07; 0 = none) on Adjust clip [clipId] at the playhead, at full strength, the way any
     * setting is set (into the keyframe there when the clip is animated).
     */
    fun setFilter(t: Timeline, fm: FrameMath, clipId: String, atUs: Long, index: Int): EditResult {
        adjustClip(t, clipId) ?: return rejected(NOT_ADJUST)
        return EffectEdits.setValuesAt(t, fm, clipId, atUs, mapOf(com.vedit.core.model.color.ColorKeys.PRESET_KEY to index.toDouble(), com.vedit.core.model.color.ColorKeys.PRESET_AMOUNT to 100.0))
    }

    /** Puts the settings [keys] of Adjust clip [clipId] back to their defaults at the playhead (a tab's Reset). */
    fun resetAt(t: Timeline, fm: FrameMath, clipId: String, atUs: Long, keys: Collection<String>): EditResult {
        adjustClip(t, clipId) ?: return rejected(NOT_ADJUST)
        val d = ColorDefs.ADJUST.defaults
        return EffectEdits.setValuesAt(t, fm, clipId, atUs, keys.associateWith { d.getValue(it) })
    }

    /**
     * The timeline as it looks before colour grading, for the before/after view (PRV-09): every Adjust clip removed. Chroma
     * keys and effects stay. Preview only: never saved, never exported.
     */
    fun withoutGrading(t: Timeline): Timeline {
        if (t.tracks.none { tr -> tr.kind == TrackKind.EFFECT && tr.clips.any { ColorDefs.isColor(it.videoEffect?.effectId) } }) return t
        return t.copy(tracks = t.tracks.map { tr ->
            if (tr.kind != TrackKind.EFFECT) tr else tr.copy(clips = tr.clips.filterNot { ColorDefs.isColor(it.videoEffect?.effectId) })
        })
    }

    private fun adjustClip(t: Timeline, clipId: String): Clip? = t.clip(clipId)?.takeIf { it.isEffect && ColorDefs.isColor(it.videoEffect?.effectId) }

    const val NOT_ADJUST = "Select an Adjust clip first."
}
