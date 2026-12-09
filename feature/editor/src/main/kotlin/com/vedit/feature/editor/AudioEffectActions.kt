package com.vedit.feature.editor

import androidx.lifecycle.viewModelScope
import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.audio.ReverbRoom
import com.vedit.core.model.audio.VoicePreset
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.AudioEffectEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.engine.audio.TimelineMixer
import com.vedit.engine.audio.mix.ClipSourceOpener
import com.vedit.engine.audio.mix.LoudnessScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs
import kotlin.math.log10

/** The tabs of the Audio effects panel (M4 Part B). */
enum class EffectsTab(val label: String) {
    EQUALIZER("Equalizer"), PITCH("Pitch"), REVERB("Reverb"), ECHO("Echo"), EVEN_OUT("Even out"), DUCKING("Ducking"), NORMALIZE("Normalize"),
}

/**
 * The clip sound effects (AUD-08..AUD-13, AUD-17): voice effects, the equalizer, pitch, reverb, echo, Even out,
 * ducking and Normalize, for the sound of the selection ([AudioActions.soundClips]). Every change is one pure edit
 * in `:core:model` ([AudioEffectEdits]), so one undo step; a ruler drag is one step when the finger lifts.
 */
class AudioEffectActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value

    private val _tab = MutableStateFlow(EffectsTab.EQUALIZER)
    val tab: StateFlow<EffectsTab> = _tab.asStateFlow()
    private val _measuring = MutableStateFlow(false)
    /** True while Normalize measures the clip's loudness. */
    val measuring: StateFlow<Boolean> = _measuring.asStateFlow()

    /**
     * Plays a range once in the preview, then calls back. The real player follows the audio clock, which
     * Robolectric tests don't have, so they put a recorder here.
     */
    internal var player: (fromUs: Long, untilUs: Long, onEnd: () -> Unit) -> Unit = { from, until, onEnd ->
        vm.playback.play(from, until, onEnd) { us -> vm.updateView { it.copy(playheadUs = us, stepping = false) } }
    }

    /** The range a voice effect tile last played, for tests. */
    internal var lastAuditioned: Pair<Long, Long>? = null
        private set

    /** Where Normalize reads the clip's sound; tests put a generated sound here. */
    internal var opener: () -> ClipSourceOpener = { TimelineMixer.opener(vm.context.contentResolver) }

    /** The effects the panels show: the first sound clip's. */
    fun current(): AudioEffects = vm.audio.soundClips().firstOrNull()?.effects ?: AudioEffects.NONE

    fun showTab(t: EffectsTab) { _tab.value = t }

    /** Changes the effects of every selected sound clip; nothing (and no undo step) when it changes nothing. */
    fun set(change: (AudioEffects) -> AudioEffects): Boolean {
        val clips = vm.audio.soundClips()
        if (clips.isEmpty()) { vm.showMessage(AudioEdits.NO_SOUND); return false }
        if (clips.all { change(it.effects).clamped() == it.effects }) return false
        return vm.edit { t, _ -> AudioEffectEdits.setEffects(t, view.selection, change) }
    }

    // ---- Voice effects (AUD-17) -----------------------------------------------------------------------

    /** A voice effect tile: applies [preset] (None when null) and plays the clip from the playhead to hear it. */
    fun chooseVoice(preset: VoicePreset?) {
        set { it.copy(voice = preset) }
        if (preset != null) audition()
    }

    fun setStrength(strength: Double) { set { it.copy(voiceStrength = strength.coerceIn(0.0, 1.0)) } }

    /**
     * Plays the clip from the playhead (from its start when the playhead is outside it) to its end, then puts the
     * playhead back. While already playing, the change is heard at once and nothing restarts.
     */
    fun audition() {
        if (vm.playing.value) return
        val clip = vm.audio.soundClips().firstOrNull() ?: return
        val back = view.playheadUs
        val from = if (back >= clip.startUs && back < clip.endUs) back else clip.startUs
        lastAuditioned = from to clip.endUs
        player(from, clip.endUs) { vm.setPlayhead(back) }
    }

    // ---- Audio effects tabs (AUD-08..AUD-13) ----------------------------------------------------------

    fun applyEqPreset(bass: Double, middle: Double, treble: Double) { set { it.copy(bassDb = bass, middleDb = middle, trebleDb = treble) } }
    fun setReverbRoom(room: ReverbRoom) {
        // Choosing a room with no reverb yet gives it a moderate amount, so the chip is heard.
        set { it.copy(reverbRoom = room, reverbAmount = if (it.reverbAmount == 0.0) DEFAULT_AMOUNT else it.reverbAmount) }
    }
    fun setDucking(on: Boolean) { set { it.copy(ducking = on) } }

    /** Reset on the panel: the current tab back to its default (on Normalize, the volume back to 100%). */
    fun resetTab(t: EffectsTab = tab.value) {
        if (t == EffectsTab.NORMALIZE) return vm.audio.resetVolume()
        val d = AudioEffects.NONE
        set { fx ->
            when (t) {
                EffectsTab.EQUALIZER -> fx.copy(bassDb = d.bassDb, middleDb = d.middleDb, trebleDb = d.trebleDb)
                EffectsTab.PITCH -> fx.copy(pitchSemitones = d.pitchSemitones)
                EffectsTab.REVERB -> fx.copy(reverbRoom = d.reverbRoom, reverbAmount = d.reverbAmount)
                EffectsTab.ECHO -> fx.copy(echoDelayMs = d.echoDelayMs, echoAmount = d.echoAmount)
                EffectsTab.EVEN_OUT -> fx.copy(evenOut = d.evenOut)
                EffectsTab.DUCKING -> fx.copy(ducking = d.ducking, duckingDb = d.duckingDb)
                EffectsTab.NORMALIZE -> fx
            }
        }
    }

    // ---- Normalize (AUD-10) ---------------------------------------------------------------------------

    /**
     * Measures each selected sound clip as it sounds (BS.1770, off the main thread) and scales its volume so it
     * measures −14 LUFS: one volume edit, undone like any other.
     */
    fun normalize() {
        if (_measuring.value) return
        val m = vm.session?.manifest?.value ?: return
        val clips = vm.audio.soundClips()
        if (clips.isEmpty()) return vm.showMessage(AudioEdits.NO_SOUND)
        val media = m.media.associateBy { it.id }
        vm.missing.value.keys.firstOrNull { id -> clips.any { it.mediaId == id } }?.let { id ->
            return vm.showMessage("\"${media[id]?.displayName ?: "This file"}\" is offline, so it can't be measured. Relink it first.")
        }
        _measuring.value = true
        vm.viewModelScope.launch {
            try {
                val source = opener()
                val measured = withContext(Dispatchers.Default) {
                    clips.associate { c -> c.id to (LoudnessScan.clip(source, m.timeline, media, c.id) ?: Double.NEGATIVE_INFINITY) }
                }
                val before = clips.associate { it.id to it.volume }
                val ok = vm.edit { t, _ ->
                    var cur = t
                    var any = false
                    for ((id, lufs) in measured) {
                        if (!lufs.isFinite()) continue
                        when (val r = AudioEffectEdits.normalize(cur, id, lufs)) {
                            is EditResult.Applied -> { cur = r.timeline; any = true }
                            is EditResult.Rejected -> return@edit r
                        }
                    }
                    if (any) EditResult.Applied(cur) else EditResult.Rejected("This clip is silent, so there is nothing to normalize.")
                }
                if (ok) vm.showInfo(report(measured, before))
            } catch (e: IOException) {
                vm.showMessage("Normalize couldn't measure the sound: ${e.message}")
            } finally {
                _measuring.value = false
            }
        }
    }

    private fun report(measured: Map<String, Double>, before: Map<String, Double>): String {
        val t = vm.session?.manifest?.value?.timeline ?: return "Normalized."
        val (id, lufs) = measured.entries.firstOrNull { it.value.isFinite() } ?: return "Normalized."
        val volume = t.clip(id)?.volume ?: return "Normalized."
        val reached = lufs + 20 * log10(volume / (before[id] ?: 1.0))
        val percent = "${Math.round(volume * 100)}%"
        val head = "Measured ${"%.1f".format(lufs)} LUFS."
        val tail = if (abs(reached - AudioEffectEdits.NORMALIZE_LUFS) < 0.05) " Volume is now $percent, so it plays at −14 LUFS."
        else " Volume is now $percent, the ${if (volume >= AudioGain.MAX_VOLUME) "most" else "least"} there is, so it plays at ${"%.1f".format(reached)} LUFS."
        val others = measured.size - 1
        return head + tail + if (others > 0) " The other $others selected clip${if (others > 1) "s were" else " was"} normalized too." else ""
    }

    private companion object {
        const val DEFAULT_AMOUNT = 0.4
    }
}
