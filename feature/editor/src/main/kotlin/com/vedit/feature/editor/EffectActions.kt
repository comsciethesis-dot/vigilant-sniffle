package com.vedit.feature.editor

import androidx.lifecycle.viewModelScope
import com.vedit.core.model.FrameMath
import com.vedit.core.project.ProjectManifest
import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.PresetEdits
import com.vedit.core.model.preset.EffectPreset
import com.vedit.core.model.timeline.Track
import com.vedit.engine.render.text.AnimTilePreviews
import com.vedit.engine.render.text.EffectTileSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The effect panels (FX-01, FX-02, KF-05): the tile browser, Adjust and Apply to. */
enum class EffectPanel {
    BROWSE, ADJUST, APPLY_TO,
    /** The colour panel of an Adjust clip (COL-01..COL-07), in place of the timeline and toolbar. */
    COLOR,
    /** A clip's Style panel (FX-14), in place of the timeline and toolbar. */
    STYLE,
}

/** Effect settings while a ruler is still moving: shown live, one undoable edit when the finger lifts. */
data class LiveEffect(val clipId: String, val atUs: Long, val changes: Map<String, Double>)

/**
 * The editor's video effects (FX-01..FX-07, KF-05): adding an effect clip at the playhead or over a clip, replacing
 * its effect, its settings (auto-keyframed like the look), what it applies to, bookmarks, and Effects Studio's
 * "Add to project". Every change is one pure edit in `:core:model` ([EffectEdits]) through [EditorViewModel.edit],
 * so one undo step.
 */
class EffectActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val timeline get() = vm.session?.manifest?.value?.timeline

    /** Where the tiles' moving previews come from; tests may put a stand-in here. */
    internal var tiles: EffectTileSource? = null
    fun tileSource(): EffectTileSource = tiles ?: AnimTilePreviews.get(vm.context).also { tiles = it }

    /** Plays a range once in the preview, then calls back; Robolectric tests put a recorder here. */
    internal var player: (fromUs: Long, untilUs: Long, onEnd: () -> Unit) -> Unit = { from, until, onEnd ->
        vm.playback.play(from, until, onEnd) { us -> vm.updateView { it.copy(playheadUs = us, stepping = false) } }
    }

    /** The range a tile last played, for tests. */
    internal var lastPlayed: Pair<Long, Long>? = null
        private set

    /** Settings being dragged on a ruler (see [LiveLook]). */
    val live = MutableStateFlow<LiveEffect?>(null)

    /** Bookmarked effect ids, oldest first; shared with Effects Studio. */
    val bookmarks: StateFlow<List<String>> by lazy {
        vm.settingsRepository.settings.map { it.effectBookmarks }.stateIn(vm.viewModelScope, SharingStarted.Eagerly, emptyList())
    }

    /** The one selected effect clip, or null. */
    fun selectedEffect(): Clip? = view.selection.singleOrNull()?.let { timeline?.clip(it) }?.takeIf { it.isEffect && it.videoEffect != null }

    /** The one selected video, photo or colour clip, or null (its Effects button). */
    private fun selectedPicture(): Clip? =
        view.selection.singleOrNull()?.let { timeline?.clip(it) }?.takeIf { it.kind == ClipKind.VIDEO || it.kind == ClipKind.IMAGE || it.kind == ClipKind.COLOR }

    /** The open effect panel, if it can show: Adjust and Apply to need a selected effect clip. */
    fun panelShown(v: EditorView): EffectPanel? = when (v.effectPanel) {
        null -> null
        EffectPanel.BROWSE -> EffectPanel.BROWSE
        EffectPanel.COLOR -> EffectPanel.COLOR.takeIf { vm.color.selectedAdjust() != null }
        EffectPanel.STYLE -> EffectPanel.STYLE.takeIf { vm.style.picture() != null }
        else -> v.effectPanel.takeIf { selectedEffect() != null }
    }

    fun open(panel: EffectPanel) {
        if (panel == EffectPanel.ADJUST && selectedEffect()?.videoEffect?.def == null) {
            return vm.showMessage("This effect isn't known to this version of the app, so it can't be adjusted. Replace it or delete it.")
        }
        vm.pause()
        vm.updateView { it.copy(effectPanel = panel, clipLevel = null, toolLevel = ToolLevel.MAIN) }
    }

    fun close() {
        live.value = null
        vm.updateView { it.copy(effectPanel = null) }
    }

    /** The effect of the selected effect clip, shown chosen in the tiles. */
    fun currentId(): String? = selectedEffect()?.videoEffect?.effectId

    /**
     * A tile: replaces the selected effect clip's effect; over a selected video or photo clip adds one spanning it,
     * applied to that clip's layer; otherwise adds one at the playhead. Then plays the effect clip once.
     */
    fun choose(def: EffectDef) {
        val fx = selectedEffect()
        val picture = selectedPicture()
        val at = view.playheadUs
        val ok = when {
            fx != null -> vm.edit { t, _ -> EffectEdits.replace(t, fx.id, def.id) }
            picture != null -> vm.edit { t, _ -> EffectEdits.addOnClip(t, picture.id, def.id) }
            else -> vm.edit { t, fm -> EffectEdits.add(t, fm, at, def.id) }
        }
        if (ok) playSelected()
    }

    /** Plays the selected effect clip once, then puts the playhead back where it was. */
    internal fun playSelected() {
        val clip = selectedEffect() ?: return
        val back = view.playheadUs
        lastPlayed = clip.startUs to clip.endUs
        vm.pause()
        player(clip.startUs, clip.endUs) { vm.setPlayhead(back) }
    }

    fun toggleBookmark(def: EffectDef) {
        vm.launch {
            vm.settingsRepository.toggleEffectBookmark(def.id)
            val on = def.id in vm.settingsRepository.current().effectBookmarks
            vm.showInfo(if (on) "Bookmarked \"${def.name}\"." else "Removed \"${def.name}\" from bookmarks.")
        }
    }

    // ---- Adjust (KF-05) ---------------------------------------------------------------------------

    /** The settings Adjust shows at the playhead, with a ruler drag in progress on top. */
    fun values(): Map<String, Double> {
        val clip = selectedEffect() ?: return emptyMap()
        val fm = vm.session?.frameMath ?: return emptyMap()
        val base = EffectEdits.valuesAt(fm, clip, view.playheadUs)
        val l = live.value
        return if (l != null && l.clipId == clip.id) clip.videoEffect?.def?.normalized(base + l.changes) ?: base else base
    }

    /** A ruler moving: shown live in the preview, nothing recorded yet. */
    fun drag(changes: Map<String, Double>) {
        val clip = selectedEffect() ?: return
        vm.pause()
        live.value = LiveEffect(clip.id, view.playheadUs, changes)
    }

    /** Sets settings at the playhead: one undo step (a ruler's when the finger lifts). */
    fun set(changes: Map<String, Double>) {
        val clip = selectedEffect()
        live.value = null
        if (clip == null) return vm.showMessage(EffectEdits.NOT_EFFECT)
        val at = view.playheadUs
        vm.edit { t, fm -> EffectEdits.setValuesAt(t, fm, clip.id, at, changes) }
    }

    /** Reset: every setting back to its default at the playhead, one undo step. */
    fun resetAll() {
        val def = selectedEffect()?.videoEffect?.def ?: return
        set(def.defaults)
    }

    // ---- Presets (FX-11) ----------------------------------------------------------------------------

    /** Saves the selected effect clip's effect and its settings at the playhead as "<effect> N". */
    fun savePreset() {
        val clip = selectedEffect() ?: return vm.showMessage(EffectEdits.NOT_EFFECT)
        val def = clip.videoEffect?.def ?: return vm.showMessage("This effect isn't known to this version of the app, so it can't be saved.")
        val values = values()
        vm.launch {
            val name = vm.transitions.presets.addEffect(def.id, values)
            if (name == null) vm.showMessage("The preset could not be saved: app storage could not be written.")
            else vm.showInfo("Saved \"$name\" in My effects.")
        }
    }

    /** A saved effect, used like a tile: replaces the selected effect, spans the selected clip, or goes at the playhead. */
    fun applyPreset(p: EffectPreset) {
        val fx = selectedEffect()
        val picture = if (fx == null) selectedPicture() else null
        val at = view.playheadUs
        if (vm.edit { t, fm -> PresetEdits.applyEffect(t, fm, p, at, fx?.id, picture?.id) }) playSelected()
    }

    fun deletePreset(p: EffectPreset) {
        vm.launch {
            if (vm.transitions.presets.deleteEffect(p.name)) vm.showInfo("Deleted \"${p.name}\".")
            else vm.showMessage("The preset could not be deleted: app storage could not be written.")
        }
    }

    // ---- Apply to (FX-02) -------------------------------------------------------------------------

    fun target(): Pair<EffectTarget, String?> = selectedEffect()?.videoEffect?.let { it.target to it.targetTrackId } ?: (EffectTarget.ALL_BELOW to null)

    /** Layers the selected effect clip may be applied to on its own, top first. */
    fun layersBelow(): List<Track> {
        val clip = selectedEffect() ?: return emptyList()
        return timeline?.let { EffectEdits.layersBelow(it, clip.id) }.orEmpty()
    }

    fun setTarget(target: EffectTarget, trackId: String? = null) {
        val clip = selectedEffect() ?: return vm.showMessage(EffectEdits.NOT_EFFECT)
        vm.edit { t, _ -> EffectEdits.setTarget(t, clip.id, target, trackId) }
    }

    // ---- Effects Studio's "Add to project" (UI-07) ------------------------------------------------

    /** Adds the effect Effects Studio handed over, if one waits, at the playhead, and plays it. */
    fun takeRequest() {
        if (vm.session == null) return
        val id = vm.effectRequests.take() ?: return
        val def = EffectRegistry.byId(id) ?: return vm.showMessage("That effect is unknown.")
        // A freshly opened editor starts at 0: go back to where the playhead was when this project's editor closed.
        vm.session?.id?.let { pid -> vm.effectRequests.playheadOf(pid) }?.let { if (view.playheadUs == 0L) vm.setPlayhead(it) }
        val at = view.playheadUs
        vm.updateView { it.copy(selection = emptySet(), selectedMarkerId = null, selectedKeyframe = null, clipLevel = null, effectPanel = null) }
        if (vm.edit { t, fm -> EffectEdits.add(t, fm, at, def.id) }) {
            vm.showInfo("Added \"${def.name}\" at the playhead.")
            playSelected()
        }
    }

    companion object {
        /** The live drag put into the manifest the preview draws, exactly as the commit will put it. */
        fun applyLive(m: ProjectManifest, live: LiveEffect?): ProjectManifest {
            live ?: return m
            val r = EffectEdits.setValuesAt(m.timeline, FrameMath(m.settings.frameRate), live.clipId, live.atUs, live.changes)
            return (r as? EditResult.Applied)?.let { m.copy(timeline = it.timeline) } ?: m
        }
    }
}
