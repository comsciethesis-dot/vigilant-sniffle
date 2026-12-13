package com.vedit.feature.editor

import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.preset.TransitionPreset
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.TransitionEdits
import com.vedit.core.model.transition.PlacedTransition
import com.vedit.core.model.transition.TransitionDef
import com.vedit.core.model.transition.Transitions
import com.vedit.core.project.preset.FxPresetStore
import com.vedit.engine.render.text.AnimTilePreviews
import com.vedit.engine.render.text.TransitionTileSource
import java.io.File
import java.util.Locale

/**
 * The editor's transitions (FX-08..FX-11): the Transitions panel for the cut after the selected clip, choosing a kind
 * (which plays the transition once), its length, easing, settings and sound crossfade, Apply to all, removing it,
 * and the owner's saved transitions. Every change is one pure edit ([TransitionEdits]) through [EditorViewModel.edit],
 * so one undo step.
 */
class TransitionActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val timeline get() = vm.session?.manifest?.value?.timeline

    /** Where the tiles' moving pictures come from; tests may put a stand-in here. */
    internal var tiles: TransitionTileSource? = null
    fun tileSource(): TransitionTileSource = tiles ?: AnimTilePreviews.get(vm.context).also { tiles = it }

    /** Plays a range once in the preview, then calls back; Robolectric tests put a recorder here. */
    internal var player: (fromUs: Long, untilUs: Long, onEnd: () -> Unit) -> Unit = { from, until, onEnd ->
        vm.playback.play(from, until, onEnd) { us -> vm.updateView { it.copy(playheadUs = us, stepping = false) } }
    }

    /** The owner's effect and transition presets (FX-11), shared by every project. */
    internal val presets: FxPresetStore by lazy { FxPresetStore(File(vm.context.filesDir, FxPresetStore.FILE_NAME)).also { it.load() } }

    /** The one selected video or photo clip, if a clip touches its end on its track (so a transition can go there). */
    fun selectedCutClip(): Clip? {
        val t = timeline ?: return null
        val clip = view.selection.singleOrNull()?.let { t.clip(it) } ?: return null
        if (clip.kind != ClipKind.VIDEO && clip.kind != ClipKind.IMAGE && clip.kind != ClipKind.COLOR) return null
        val track = t.trackOf(clip.id) ?: return null
        return clip.takeIf { Transitions.nextTouching(track, clip.id) != null }
    }

    /** The clip whose end the open panel is about, if it still has a clip touching it. */
    fun panelClip(v: EditorView = view): Clip? {
        val id = v.transitionFrom ?: return null
        val t = timeline ?: return null
        val track = t.trackOf(id) ?: return null
        return t.clip(id)?.takeIf { Transitions.nextTouching(track, id) != null }
    }

    /** The transition the open panel shows, if there is one at that cut. */
    fun current(): PlacedTransition? = panelClip()?.let { c -> timeline?.let { TransitionEdits.at(it, c.id) } }

    /** Opens the Transitions panel for the cut after the selected clip. */
    fun open() {
        val clip = view.selection.singleOrNull()?.let { timeline?.clip(it) } ?: return
        val t = timeline ?: return
        val (_, why) = TransitionEdits.room(t, clip.id)
        if (why != null) return vm.showMessage(why)
        vm.pause()
        vm.updateView { it.copy(transitionFrom = clip.id, clipLevel = null, effectPanel = null, toolLevel = ToolLevel.MAIN) }
    }

    /** The transition button on a timeline cut (FX-08): selects the clip before the cut and opens the panel. */
    fun openAt(fromClipId: String) {
        vm.actions.select(fromClipId)
        open()
    }

    fun close() = vm.updateView { it.copy(transitionFrom = null) }

    /** A tile: puts this kind at the cut (keeping the length) and plays it. */
    fun choose(def: TransitionDef) {
        val clip = panelClip() ?: return
        if (vm.edit { t, fm -> TransitionEdits.set(t, fm, clip.id, def.id) }) playCurrent()
    }

    /** None: back to a plain cut. */
    fun remove() {
        val clip = panelClip() ?: return
        if (current() == null) return
        vm.edit { t, _ -> TransitionEdits.remove(t, clip.id) }
    }

    fun setDuration(us: Long) {
        val clip = panelClip() ?: return
        vm.edit { t, fm -> TransitionEdits.setDuration(t, fm, clip.id, us) }
    }

    fun setEasing(e: Easing) {
        val clip = panelClip() ?: return
        vm.edit { t, _ -> TransitionEdits.setEasing(t, clip.id, e) }
    }

    fun setValue(key: String, value: Double) {
        val clip = panelClip() ?: return
        vm.edit { t, _ -> TransitionEdits.setValue(t, clip.id, key, value) }
    }

    fun setAudioCrossfade(on: Boolean) {
        val clip = panelClip() ?: return
        vm.edit { t, _ -> TransitionEdits.setAudioCrossfade(t, clip.id, on) }
    }

    /** Apply to all: this transition at every cut of the track where one fits. */
    fun applyToAll() {
        val clip = panelClip() ?: return
        val t = timeline ?: return
        val n = TransitionEdits.cutCount(t, clip.id)
        if (vm.edit { tl, fm -> TransitionEdits.applyToAll(tl, fm, clip.id) }) {
            vm.showInfo(if (n == 1) "This is the track's only cut." else "Applied to all $n cuts on this track.")
        }
    }

    /** Plays the transition once with a moment either side, then puts the playhead back. */
    fun playCurrent() {
        val p = current() ?: return
        val back = view.playheadUs
        vm.pause()
        player(maxOf(0L, p.startUs - LEAD_US), p.endUs + LEAD_US) { vm.setPlayhead(back) }
    }

    /**
     * What the panel says about held frames (no silent substitution): which side has no footage beyond the cut and
     * how long its edge frame holds; null when both sides have footage.
     */
    fun heldNote(): String? {
        val p = current() ?: return null
        if (Transitions.continuous(p)) return CONTINUOUS_NOTE
        val (after, before) = Transitions.held(p)
        val parts = listOfNotNull(
            if (after > 0) "the first clip's last frame holds for ${seconds(after)} (no footage after its end)" else null,
            if (before > 0) "the second clip's first frame holds for ${seconds(before)} (no footage before its start)" else null,
        )
        if (parts.isEmpty()) return null
        return parts.joinToString("; ").replaceFirstChar { it.uppercase() } + ". Trim the clips to give the transition footage."
    }

    // ---- Presets (FX-11) ------------------------------------------------------------------------------

    fun savePreset() {
        val tr = current()?.transition ?: return vm.showMessage(TransitionEdits.NONE_HERE)
        vm.launch {
            val name = presets.addTransition(tr)
            if (name == null) vm.showMessage("The preset could not be saved: app storage could not be written.")
            else vm.showInfo("Saved \"$name\" in My transitions.")
        }
    }

    fun applyPreset(p: TransitionPreset) {
        val clip = panelClip() ?: return
        if (!p.usable) return vm.showMessage("\"${p.name}\" uses a transition this version of the app doesn't know.")
        if (vm.edit { t, fm -> TransitionEdits.setFull(t, fm, clip.id, p.transition) }) playCurrent()
    }

    fun deletePreset(p: TransitionPreset) {
        vm.launch {
            if (presets.deleteTransition(p.name)) vm.showInfo("Deleted \"${p.name}\".")
            else vm.showMessage("The preset could not be deleted: app storage could not be written.")
        }
    }

    companion object {
        /** Played before and after a transition when it is chosen. */
        const val LEAD_US = 500_000L
        /** Said in the panel on a cut inside one continuous video (a split): how the two sides are made to differ. */
        const val CONTINUOUS_NOTE = "Both sides come from one video, so during the transition each side plays its own frames at half speed, and the sound runs on unbroken."

        fun seconds(us: Long): String = String.format(Locale.ROOT, "%.1f s", us / 1_000_000.0)
    }
}
