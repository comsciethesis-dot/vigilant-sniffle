package com.vedit.feature.editor

import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.ClipboardClip
import com.vedit.core.model.timeline.MarkerEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.TrimEdits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Copied clips (TL-13). Lives as long as the editor screen; never written to the project. */
class ClipboardState {
    private val _items = MutableStateFlow<List<ClipboardClip>>(emptyList())
    val items: StateFlow<List<ClipboardClip>> = _items.asStateFlow()
    fun set(items: List<ClipboardClip>) { _items.value = items }
}

/**
 * The editor's commands. Each one is a single call to a pure edit in `:core:model`, applied through
 * [EditorViewModel.edit] so it is undoable, saved, and refused with a visible reason when it can't apply.
 */
class EditorActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val timeline: Timeline? get() = vm.session?.manifest?.value?.timeline

    // ---- Selection (TL-16) -------------------------------------------------------------------

    fun select(clipId: String) = vm.updateView {
        val same = clipId in it.selection
        it.copy(selection = setOf(clipId), selectedMarkerId = null, clipLevel = it.clipLevel.takeIf { _ -> same }, selectedKeyframe = null, curveEditor = false,
            soundPanel = it.soundPanel.takeIf { _ -> same }, effectPanel = it.effectPanel.takeIf { p -> same || p == EffectPanel.BROWSE })
    }

    /** Long-press: add a clip to the selection or take it out. */
    fun toggle(clipId: String) = vm.updateView {
        it.copy(selection = if (clipId in it.selection) it.selection - clipId else it.selection + clipId, selectedMarkerId = null, clipLevel = null, selectedKeyframe = null, curveEditor = false, soundPanel = null,
            effectPanel = it.effectPanel.takeIf { p -> p == EffectPanel.BROWSE })
    }

    fun clearSelection() = vm.updateView {
        it.copy(selection = emptySet(), selectedMarkerId = null, clipLevel = null, selectedKeyframe = null, curveEditor = false, soundPanel = null,
            effectPanel = it.effectPanel.takeIf { p -> p == EffectPanel.BROWSE })
    }

    fun selectMarker(markerId: String) {
        val marker = timeline?.markers?.firstOrNull { it.id == markerId } ?: return
        vm.updateView { it.copy(selection = emptySet(), selectedMarkerId = markerId, playheadUs = marker.timeUs, selectedKeyframe = null, curveEditor = false) }
    }

    // ---- Clips -------------------------------------------------------------------------------

    /** TL-08: adds [item] at the playhead; a video with sound arrives as linked video and audio clips. */
    fun addMedia(item: MediaItem) {
        vm.missing.value[item.id]?.let { reason ->
            vm.showMessage("\"${item.displayName}\" can't be added: $reason Relink it in Project › Media first.")
            return
        }
        val source = MediaSource(item.id, item.type, item.metadata.durationUs, item.hasUsableAudio)
        vm.edit { t, fm -> ClipPlacement.addMedia(t, fm, source, fm.timeOf(fm.frameOf(view.playheadUs))) }
    }

    /** TL-10: splits the selected clips, or with nothing selected every unlocked clip, at the playhead. */
    fun split() = vm.edit { t, fm -> ClipEdits.split(t, fm, fm.timeOf(fm.frameOf(view.playheadUs)), view.selection) }

    fun delete() = vm.edit { t, _ -> ClipEdits.delete(t, view.selection) }

    /** TL-12: deletes and closes the gap on the tracks that lost clips. */
    fun rippleDelete() = vm.edit { t, fm -> ClipEdits.rippleDelete(t, fm, view.selection) }

    fun duplicate() = vm.edit { t, fm -> ClipPlacement.duplicate(t, fm, view.selection) }

    fun copy() {
        val t = timeline ?: return
        val items = ClipPlacement.copy(t, view.selection)
        vm.clipboard.set(items)
        vm.showInfo(if (items.size == 1) "Copied 1 clip. Paste puts it at the playhead." else "Copied ${items.size} clips. Paste puts them at the playhead.")
    }

    fun paste() {
        val items = vm.clipboard.items.value
        if (items.isEmpty()) return vm.showMessage("Nothing to paste: copy clips first.")
        vm.edit { t, fm -> ClipPlacement.paste(t, fm, items, fm.timeOf(fm.frameOf(view.playheadUs))) }
    }

    /** TL-25: unlinks the selection if any of it is linked, otherwise links the selected clips together. */
    fun toggleLink() {
        val t = timeline ?: return
        val anyLinked = view.selection.any { t.clip(it)?.linkId != null }
        if (anyLinked) {
            if (vm.edit { tl, _ -> ClipEdits.unlink(tl, view.selection) }) vm.showInfo("Unlinked. The clips now move and trim separately.")
        } else {
            if (vm.edit { tl, _ -> ClipEdits.link(tl, view.selection) }) vm.showInfo("Linked. The clips now move, trim, split and delete together.")
        }
    }

    /** VID-01: length of the selected photo clip. */
    fun setPhotoDuration(clipId: String, durationUs: Long) =
        vm.edit { t, fm -> TrimEdits.setImageDuration(t, fm, clipId, durationUs, view.ripple) }

    /** The single selected photo or colour clip (PRJ-23): both have a length you set, not a source's. */
    fun selectedStill(): String? {
        val t = timeline ?: return null
        return view.selection.singleOrNull()?.takeIf { t.clip(it)?.kind.let { k -> k == ClipKind.IMAGE || k == ClipKind.COLOR } }
    }

    fun selectedPhoto(): String? {
        val t = timeline ?: return null
        return view.selection.singleOrNull()?.takeIf { t.clip(it)?.kind == ClipKind.IMAGE }
    }

    // ---- Tracks (TL-01..TL-04) ---------------------------------------------------------------

    fun addTrack(kind: TrackKind) = vm.edit { t, _ -> TrackEdits.add(t, kind) }

    fun deleteTrack(trackId: String) {
        val track = timeline?.track(trackId) ?: return
        if (vm.edit { t, _ -> TrackEdits.delete(t, trackId) }) {
            val n = track.clips.size
            vm.showInfo("Deleted \"${track.name}\"" + (if (n > 0) " and its $n clip${if (n == 1) "" else "s"}" else "") + ". Undo brings it back.")
        }
    }

    fun renameTrack(trackId: String, name: String) = vm.edit { t, _ -> TrackEdits.rename(t, trackId, name) }
    fun moveTrack(trackId: String, up: Boolean) = vm.edit { t, _ -> TrackEdits.move(t, trackId, up) }
    /** A track header dropped at place [groupIndex] among the layers (or among the audio tracks). */
    fun moveTrackTo(trackId: String, groupIndex: Int) = vm.edit { t, _ -> TrackEdits.moveTo(t, trackId, groupIndex) }
    fun setLocked(trackId: String, locked: Boolean) = vm.edit { t, _ -> TrackEdits.setLocked(t, trackId, locked) }
    fun setHidden(trackId: String, hidden: Boolean) = vm.edit { t, _ -> TrackEdits.setHidden(t, trackId, hidden) }
    fun setMuted(trackId: String, muted: Boolean) = vm.edit { t, _ -> TrackEdits.setMuted(t, trackId, muted) }
    fun setSolo(trackId: String, solo: Boolean) = vm.audio.setSolo(trackId, solo)
    /** Track groups (TL-07): grouped tracks lock, hide, mute and solo together. */
    fun groupTracks(trackId: String, otherId: String) = vm.edit { t, _ -> TrackEdits.group(t, trackId, otherId) }
    fun ungroupTrack(trackId: String) = vm.edit { t, _ -> TrackEdits.ungroup(t, trackId) }

    // ---- Markers and in/out (TL-21, TL-22) ---------------------------------------------------

    fun addMarker() {
        val before = timeline?.markers?.map { it.id }?.toSet() ?: return
        if (vm.edit { t, fm -> MarkerEdits.addMarker(t, fm, view.playheadUs, "") }) {
            timeline?.markers?.firstOrNull { it.id !in before }?.let { m -> vm.updateView { it.copy(selection = emptySet(), selectedMarkerId = m.id) } }
        }
    }

    fun renameMarker(markerId: String, label: String) = vm.edit { t, _ -> MarkerEdits.renameMarker(t, markerId, label) }
    fun removeMarker(markerId: String) = vm.edit { t, _ -> MarkerEdits.removeMarker(t, markerId) }
    fun setIn() = vm.edit { t, fm -> MarkerEdits.setIn(t, fm, view.playheadUs) }
    fun setOut() = vm.edit { t, fm -> MarkerEdits.setOut(t, fm, view.playheadUs) }
    fun clearInOut() = vm.edit { t, _ -> MarkerEdits.clearInOut(t) }

    /** Moves the playhead to the previous or next marker (TL-21). */
    fun jumpToMarker(forward: Boolean) {
        val t = timeline ?: return
        val now = view.playheadUs
        val times = t.markers.map { it.timeUs }.sorted()
        val target = if (forward) times.firstOrNull { it > now } else times.lastOrNull { it < now }
        if (target != null) vm.setPlayhead(target) else vm.showInfo(if (forward) "No marker after the playhead." else "No marker before the playhead.")
    }

    /** Moves the playhead to the previous or next clip edge or marker. */
    fun jumpToEdit(forward: Boolean) {
        val t = timeline ?: return
        val now = view.playheadUs
        val points = (t.allClips().flatMap { (_, c) -> sequenceOf(c.startUs, c.endUs) } + t.markers.asSequence().map { it.timeUs } + sequenceOf(0L)).toSortedSet()
        val target = if (forward) points.firstOrNull { it > now } else points.lastOrNull { it < now }
        if (target != null) vm.setPlayhead(target)
    }
}
