package com.vedit.feature.editor

import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.effect.EffectSetting
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline

/** The tabs of a clip's Style panel (FX-14). Body effects join when they work (FX-15). */
enum class ClipStyleTab(val label: String) { VIDEO("Video effects") }

/**
 * A video or photo clip's Style panel (FX-14): the twenty Style effects as moving tiles. A tile puts that effect on the
 * clip: an effect clip spanning it, applied to its layer only (the same effect clips as Effects › on a clip, so preview
 * and export draw it through `Compositor.renderFrame`). While the clip has a Style effect, that effect clip is selected,
 * so another tile replaces it, None removes it, and the sliders set its strength and other numbers.
 */
class StyleActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val timeline get() = vm.session?.manifest?.value?.timeline

    /** The selected Style effect clip, or null. */
    fun selectedStyle(): Clip? = vm.effects.selectedEffect()?.takeIf { isStyle(it) }

    /** The selected video or photo clip, or the one the selected Style effect is on. */
    fun picture(): Clip? {
        val t = timeline ?: return null
        selectedStyle()?.let { return pictureUnder(t, it) }
        return view.selection.singleOrNull()?.let { t.clip(it) }?.takeIf { it.kind == ClipKind.VIDEO || it.kind == ClipKind.IMAGE }
    }

    /** Style opens on a selected video or photo clip; if it already has a Style effect, that effect is selected. */
    fun open() {
        val t = timeline ?: return
        val clip = picture() ?: return vm.showMessage("Select a video or photo clip first.")
        vm.pause()
        val existing = styleOn(t, clip)
        vm.updateView {
            it.copy(
                selection = setOf((existing ?: clip).id), selectedMarkerId = null, selectedKeyframe = null,
                effectPanel = EffectPanel.STYLE, clipLevel = null, toolLevel = ToolLevel.MAIN,
            )
        }
    }

    fun close() = vm.effects.close()

    /** The Style effect on the clip, shown chosen in the tiles. */
    fun currentId(): String? = selectedStyle()?.videoEffect?.effectId

    /** A tile: puts [def] on the clip (or replaces its Style effect) and plays it once (see [EffectActions.choose]). */
    fun choose(def: EffectDef) {
        if (picture() == null) return vm.showMessage("Select a video or photo clip first.")
        vm.effects.choose(def)
    }

    /** None: removes the clip's Style effect and selects the clip again. */
    fun clear() {
        val fx = selectedStyle() ?: return
        val clip = timeline?.let { pictureUnder(it, fx) }
        vm.edit { t, _ -> ClipEdits.delete(t, setOf(fx.id)).let { r -> if (r is EditResult.Applied) r.copy(selection = clip?.let { setOf(it.id) } ?: emptySet()) else r } }
    }

    /** The number settings of the chosen Style effect, shown as sliders. */
    fun sliders(): List<EffectSetting.Number> =
        selectedStyle()?.videoEffect?.def?.settings?.filterIsInstance<EffectSetting.Number>().orEmpty()

    fun values(): Map<String, Double> = vm.effects.values()

    fun drag(id: String, value: Double) = vm.effects.drag(mapOf(id to value))

    fun set(id: String, value: Double) = vm.effects.set(mapOf(id to value))

    companion object {
        val EFFECTS: List<EffectDef> get() = EffectRegistry.inGroup(EffectGroup.STYLE)

        fun isStyle(c: Clip): Boolean = c.videoEffect?.def?.group == EffectGroup.STYLE

        /** The video or photo clip a Style effect clip [fx] sits on: on its layer, at its start. */
        fun pictureUnder(t: Timeline, fx: Clip): Clip? {
            val v = fx.videoEffect ?: return null
            val trackId = when (v.target) {
                EffectTarget.MAIN_TRACK -> DropEdits.mainTrack(t)?.id
                EffectTarget.ONE_LAYER -> v.targetTrackId
                EffectTarget.ALL_BELOW -> null
            } ?: return null
            return t.track(trackId)?.clips?.firstOrNull { it.covers(fx.startUs) && (it.kind == ClipKind.VIDEO || it.kind == ClipKind.IMAGE) }
        }

        /** The Style effect clip spanning exactly [clip] on its layer, if there is one. */
        fun styleOn(t: Timeline, clip: Clip): Clip? = t.tracks.asSequence().flatMap { it.clips.asSequence() }
            .firstOrNull { it.isEffect && isStyle(it) && it.startUs == clip.startUs && it.endUs == clip.endUs && pictureUnder(t, it)?.id == clip.id }
    }
}
