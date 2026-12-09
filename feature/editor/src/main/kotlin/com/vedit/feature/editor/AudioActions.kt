package com.vedit.feature.editor

import com.vedit.core.model.MediaItem
import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import kotlinx.coroutines.flow.MutableStateFlow

/** The sound panels shown in place of the toolbar (AUD-03; Voice effects and Audio effects, M4 Part B). */
enum class SoundPanel { VOLUME, FADE, VOICE, EFFECTS }

/**
 * The editor's sound commands (M4 Part A): volume, fades, channels, extract audio, solo and the main track's
 * clip sound. A selected video edits its linked sound (TL-25). Each change is one pure edit in `:core:model`
 * through [EditorViewModel.edit], so one undo step; a ruler drag is one step when the finger lifts.
 */
class AudioActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val manifest get() = vm.session?.manifest?.value
    private val timeline: Timeline? get() = manifest?.timeline

    /** The Volume ruler's value while the finger is down; null otherwise. */
    val liveVolume = MutableStateFlow<Double?>(null)

    /** The audio clips that carry the selection's sound. */
    fun soundClips(selection: Set<String> = view.selection): List<Clip> =
        timeline?.let { AudioEdits.soundClips(it, selection) }.orEmpty()

    /** The one selected video clip that can give its sound (not a freeze frame), or null. */
    fun selectedVideo(): Clip? = timeline?.let { extractable(it, view.selection) }

    // ---- Panels -------------------------------------------------------------------------------------

    fun open(panel: SoundPanel) {
        if (soundClips().isEmpty()) return vm.showMessage(AudioEdits.NO_SOUND)
        vm.updateView { it.copy(soundPanel = panel, clipLevel = null, transformTab = null) }
    }

    /** The check mark or the back gesture: the panel closes and every change stays. */
    fun close() {
        commitVolume()
        vm.updateView { it.copy(soundPanel = null) }
    }

    /** The panel shown now, or null: it needs selected sound and no keyframe or curve editor on top. */
    fun panelShown(v: EditorView = view): SoundPanel? =
        v.soundPanel?.takeIf { v.selectedKeyframe == null && !v.curveEditor && v.selection.isNotEmpty() && soundClips(v.selection).isNotEmpty() }

    // ---- Volume (AUD-03, KF-04) ---------------------------------------------------------------------

    /** The volume the panel shows: the ruler's while dragging, else the sound's at the playhead (its keyframe's there). */
    fun volumeShown(): Double {
        liveVolume.value?.let { return it }
        val clip = soundClips().firstOrNull() ?: return 1.0
        val fm = vm.session?.frameMath ?: return clip.volumeAt(view.playheadUs)
        return KeyframeEdits.volumeAt(fm, clip, view.playheadUs)
    }

    fun previewVolume(volume: Double) { liveVolume.value = AudioGain.clampVolume(volume) }

    /** The finger lifted: the ruler's value becomes one undoable edit. */
    fun commitVolume() {
        val v = liveVolume.value ?: return
        liveVolume.value = null
        setVolume(v)
    }

    /**
     * Sets the volume at the playhead (ruler, typed value or Reset): into the keyframe there when the sound has
     * volume keyframes (KF-04), else for the whole clip.
     */
    fun setVolume(volume: Double) {
        val v = AudioGain.clampVolume(volume)
        if (soundClips().all { c -> vm.session?.frameMath?.let { KeyframeEdits.volumeAt(it, c, view.playheadUs) } == v }) return
        vm.edit { t, fm -> AudioEdits.setVolume(t, fm, view.selection, view.playheadUs, v) }
    }

    fun resetVolume() = setVolume(1.0)

    // ---- Fades (AUD-03) -------------------------------------------------------------------------------

    /** Sets the fade in, the fade out, or both (null keeps one); each up to half the clip, on the frame grid. */
    fun setFades(fadeInUs: Long? = null, fadeOutUs: Long? = null) {
        val clip = soundClips().firstOrNull() ?: return vm.showMessage(AudioEdits.NO_SOUND)
        if ((fadeInUs == null || fadeInUs == clip.fadeInHeardUs) && (fadeOutUs == null || fadeOutUs == clip.fadeOutHeardUs) && soundClips().size == 1) return
        vm.edit { t, fm -> AudioEdits.setFades(t, fm, view.selection, fadeInUs, fadeOutUs) }
    }

    // ---- Channels (AUD-06) ----------------------------------------------------------------------------

    fun setChannels(mode: ChannelMode) {
        if (soundClips().all { it.channels == mode }) return
        vm.edit { t, _ -> AudioEdits.setChannels(t, view.selection, mode) }
    }

    // ---- Extract audio (AUD-05) -----------------------------------------------------------------------

    /** Extract audio on a selected video clip: its sound on a new clip directly below; the video's own sound goes to 0%. */
    fun extract() {
        val video = selectedVideo() ?: return vm.showMessage("Select one video clip to extract its sound.")
        val item = manifest?.media?.firstOrNull { it.id == video.mediaId }
        val hasSound = item?.hasUsableAudio == true
        if (vm.edit { t, _ -> AudioEdits.extract(t, video.id, hasSound) }) {
            vm.showInfo("Extracted the sound to its own clip below. The video's own sound is now at 0%; Volume turns it up again.")
        }
    }

    /** Audio › Extract: only the sound of a video picked in the photo picker, at the playhead. */
    internal fun placeSoundOf(item: MediaItem) {
        val at = view.playheadUs
        if (vm.edit { t, fm -> AudioEdits.addSoundOf(t, fm, item.id, item.metadata.durationUs, item.hasUsableAudio, fm.timeOf(fm.frameOf(at))) }) {
            vm.showInfo("Added the sound of \"${item.displayName}\" at the playhead.")
        }
    }

    // ---- Solo and the main track's sound (TL-05) ------------------------------------------------------

    fun setSolo(trackId: String, solo: Boolean) = vm.edit { t, _ -> TrackEdits.setSolo(t, trackId, solo) }

    /** The main track (the bottom video track), or null when there is none. */
    fun mainTrackId(t: Timeline? = timeline): String? = t?.let { DropEdits.mainTrack(it) }?.takeIf { it.kind == TrackKind.VIDEO }?.id

    /** The speaker at the start of the main track: mutes or unmutes the sound of every clip on it. */
    fun toggleMainSound() {
        val t = timeline ?: return
        val id = mainTrackId(t) ?: return
        val muted = t.track(id)?.muted == true
        if (vm.edit { tl, _ -> TrackEdits.setMuted(tl, id, !muted) }) {
            vm.showInfo(if (muted) "The main track's clip sound is on again." else "Muted the main track's clip sound. Tap the speaker again to hear it.")
        }
    }

    companion object {
        /** The one selected video clip in [selection] that can give its sound (not a freeze frame), or null. */
        fun extractable(t: Timeline, selection: Set<String>): Clip? =
            selection.singleOrNull()?.let { t.clip(it) }?.takeIf { it.kind == ClipKind.VIDEO && !it.frozen }
    }
}
