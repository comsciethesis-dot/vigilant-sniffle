package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.preset.EffectPreset

/** Using a saved effect (FX-11): one edit, so one undo step. */
object PresetEdits {
    /**
     * Uses effect preset [p] the way an effect tile is used: on the selected effect clip [effectClipId] its effect is
     * replaced and the preset's settings set at [atUs] (into the keyframe there when the clip is animated); over the
     * selected picture clip [pictureClipId] a new effect clip spans it; otherwise a new effect clip goes at [atUs].
     * The new or changed effect clip is selected.
     */
    fun applyEffect(t: Timeline, fm: FrameMath, p: EffectPreset, atUs: Long, effectClipId: String? = null, pictureClipId: String? = null): EditResult {
        val def = EffectRegistry.byId(p.effectId) ?: return rejected("\"${p.name}\" uses an effect this version of the app doesn't know.")
        val placed = when {
            effectClipId != null -> EffectEdits.replace(t, effectClipId, def.id).let { r -> if (r is EditResult.Applied) r.copy(selection = setOf(effectClipId)) else r }
            pictureClipId != null -> EffectEdits.addOnClip(t, pictureClipId, def.id)
            else -> EffectEdits.add(t, fm, atUs, def.id)
        }
        if (placed !is EditResult.Applied) return placed
        val id = placed.selection?.singleOrNull() ?: return placed
        val clip = placed.timeline.clip(id) ?: return placed
        val at = if (clip.covers(atUs)) atUs else clip.startUs
        return when (val r = EffectEdits.setValuesAt(placed.timeline, fm, id, at, def.normalized(p.values))) {
            // A colour preset (COL-07) brings its LUT; other presets leave the clip without one.
            is EditResult.Applied -> applied(ClipEdits.mapClips(r.timeline, setOf(id)) { c -> c.copy(videoEffect = c.videoEffect?.copy(lutId = p.lutId)) }, setOf(id))
            is EditResult.Rejected -> r
        }
    }
}
