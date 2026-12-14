package com.vedit.feature.editor

import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.effect.EffectSetting
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.CutoutEdits
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.PoseEdits
import com.vedit.core.model.timeline.Timeline

/** The tabs of a clip's Style panel: Video effects (FX-14), and Body effects on video clips (FX-15). */
enum class ClipStyleTab(val label: String, val group: EffectGroup) { VIDEO("Video effects", EffectGroup.STYLE), BODY("Body effects", EffectGroup.BODY) }

/**
 * A video or photo clip's Style panel (FX-14, FX-15). A tile puts that effect on the clip: an effect clip spanning it,
 * applied to its layer only (the same effect clips as Effects › on a clip, so preview and export draw it through
 * `Compositor.renderFrame`). The clip has at most one effect of each tab: another tile of that tab replaces it, None
 * removes it, and the sliders set its numbers. Body effects first find the person: the clip's part of its video goes
 * through the segmenter once (the video cut-out job, AI-06) and the clip keeps its whole picture with the person matte
 * beside it (`Clip.bodyMatte`), all in one undo step with the effect.
 */
class StyleActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val timeline get() = vm.session?.manifest?.value?.timeline

    /** The selected Style or body effect clip, or null. */
    fun selectedStyle(): Clip? = vm.effects.selectedEffect()?.takeIf { groupOf(it) != null }

    /** The selected video or photo clip, or the one the selected Style effect is on. */
    fun picture(): Clip? {
        val t = timeline ?: return null
        selectedStyle()?.let { return pictureUnder(t, it) }
        return view.selection.singleOrNull()?.let { t.clip(it) }?.takeIf { it.kind == ClipKind.VIDEO || it.kind == ClipKind.IMAGE }
    }

    /** The tabs shown for the clip: body effects need a moving video. */
    fun tabs(): List<ClipStyleTab> {
        val clip = picture() ?: return emptyList()
        return if (clip.kind == ClipKind.VIDEO && !clip.frozen) ClipStyleTab.entries else listOf(ClipStyleTab.VIDEO)
    }

    /** Style opens on a selected video or photo clip, with its Style effect (if any) selected. */
    fun open() {
        val t = timeline ?: return
        val clip = picture() ?: return vm.showMessage("Select a video or photo clip first.")
        vm.pause()
        val existing = styleOn(t, clip, EffectGroup.STYLE) ?: styleOn(t, clip, EffectGroup.BODY)
        vm.updateView {
            it.copy(
                selection = setOf((existing ?: clip).id), selectedMarkerId = null, selectedKeyframe = null,
                effectPanel = EffectPanel.STYLE, clipLevel = null, toolLevel = ToolLevel.MAIN,
            )
        }
    }

    fun close() = vm.effects.close()

    /** The clip's effect of [tab], shown chosen in its tiles. */
    fun currentId(tab: ClipStyleTab): String? {
        val t = timeline ?: return null
        val clip = picture() ?: return null
        return styleOn(t, clip, tab.group)?.videoEffect?.effectId
    }

    /** Selects the clip's effect of [tab] (or the clip), so the sliders show that effect's numbers. */
    fun showTab(tab: ClipStyleTab) {
        val t = timeline ?: return
        val clip = picture() ?: return
        val target = styleOn(t, clip, tab.group) ?: clip
        vm.updateView { it.copy(selection = setOf(target.id)) }
    }

    /** A tile: puts [def] on the clip, replacing its effect of the same tab, and plays it once. */
    fun choose(def: EffectDef) {
        val clip = picture() ?: return vm.showMessage("Select a video or photo clip first.")
        if (def.needsBody) return chooseBody(clip, def)
        if (def.needsPose) return choosePose(clip, def)
        place(clip, def)
    }

    private fun place(clip: Clip, def: EffectDef) {
        val ok = vm.edit { t, _ ->
            val existing = styleOn(t, clip, def.group)
            if (existing != null) {
                val r = EffectEdits.replace(t, existing.id, def.id)
                if (r is EditResult.Applied) r.copy(selection = setOf(existing.id)) else r
            } else {
                EffectEdits.addOnClip(t, clip.id, def.id)
            }
        }
        if (ok) vm.effects.playSelected()
    }

    /** FX-15: a clip without a person matte gets one first (the segmenter's pass over the clip), then the effect. */
    private fun chooseBody(clip: Clip, def: EffectDef) {
        if (clip.kind != ClipKind.VIDEO || clip.frozen) return vm.showMessage("Body effects work on moving video clips.")
        val media = vm.session?.manifest?.value?.media?.firstOrNull { it.id == clip.mediaId }
        if (media?.metadata?.packedAlpha != null) return place(clip, def)
        vm.launch {
            val cut = vm.ai.cutOut(clip) ?: return@launch
            val ok = vm.edit { now, fm ->
                val shown = CutoutEdits.showForBody(now, fm, clip.id, cut.media.id, cut.cut.firstFrameUs, cut.media.metadata.durationUs ?: cut.cut.durationUs, cut.cut.frameUs)
                if (shown !is EditResult.Applied) return@edit shown
                EffectEdits.addOnClip(shown.timeline, clip.id, def.id)
            }
            if (ok) {
                vm.showInfo("Found the person in the clip. The original video is unchanged; Undo takes the effect off.")
                vm.effects.playSelected()
            }
        }
    }

    /** FX-16: a clip without tracked body points gets them first (the pose model's pass over the clip), then the effect. */
    private fun choosePose(clip: Clip, def: EffectDef) {
        if (clip.kind != ClipKind.VIDEO || clip.frozen) return vm.showMessage("Arm and leg effects work on moving video clips.")
        if (clip.pose != null) return place(clip, def)
        vm.launch {
            val tracked = vm.ai.trackPose(clip) ?: return@launch
            val ok = vm.edit { now, _ ->
                val withPose = PoseEdits.attach(now, clip.id, tracked.ref)
                if (withPose !is EditResult.Applied) return@edit withPose
                EffectEdits.addOnClip(withPose.timeline, clip.id, def.id)
            }
            if (ok) {
                val f = tracked.found
                vm.showInfo("Tracked arms and legs in ${f.found} of ${f.looked} frames. The original video is unchanged; Undo takes the effect off.")
                vm.effects.playSelected()
            }
        }
    }

    /** None: removes the clip's effect of [tab] and selects the clip again. */
    fun clear(tab: ClipStyleTab) {
        val t = timeline ?: return
        val clip = picture() ?: return
        val fx = styleOn(t, clip, tab.group) ?: return
        vm.edit { now, _ -> ClipEdits.delete(now, setOf(fx.id)).let { r -> if (r is EditResult.Applied) r.copy(selection = setOf(clip.id)) else r } }
    }

    /** The number settings of the selected Style effect, shown as sliders. */
    fun sliders(): List<EffectSetting.Number> =
        selectedStyle()?.videoEffect?.def?.settings?.filterIsInstance<EffectSetting.Number>().orEmpty()

    fun values(): Map<String, Double> = vm.effects.values()

    fun drag(id: String, value: Double) = vm.effects.drag(mapOf(id to value))

    fun set(id: String, value: Double) = vm.effects.set(mapOf(id to value))

    companion object {
        fun effects(tab: ClipStyleTab): List<EffectDef> = EffectRegistry.inGroup(tab.group)

        /** Style or Body, for an effect clip of either tab. */
        fun groupOf(c: Clip): EffectGroup? = c.videoEffect?.def?.group?.takeIf { it == EffectGroup.STYLE || it == EffectGroup.BODY }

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

        /** The effect clip of [group] spanning exactly [clip] on its layer, if there is one. */
        fun styleOn(t: Timeline, clip: Clip, group: EffectGroup): Clip? = t.tracks.asSequence().flatMap { it.clips.asSequence() }
            .firstOrNull { it.isEffect && groupOf(it) == group && it.startUs == clip.startUs && it.endUs == clip.endUs && pictureUnder(t, it)?.id == clip.id }
    }
}
