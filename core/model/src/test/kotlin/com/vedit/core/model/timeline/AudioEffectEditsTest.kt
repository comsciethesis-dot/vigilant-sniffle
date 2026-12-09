package com.vedit.core.model.timeline

import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.EqPreset
import com.vedit.core.model.audio.LoudnessTarget
import com.vedit.core.model.audio.MasterSound
import com.vedit.core.model.audio.ReverbRoom
import com.vedit.core.model.audio.VoicePreset
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** AUD-08..AUD-13, AUD-17: effect edits on the timeline model (M4 Part B). */
class AudioEffectEditsTest {
    private val t0 = sampleTimeline()
    private val video = t0.clipsOn("Video 1").first()
    private val sound = t0.clipsOn("Audio 1").first()
    private val song = t0.clipsOn("Audio 2").first()
    private val fx = AudioEffects(voice = VoicePreset.ROBOT, voiceStrength = 0.6, bassDb = 4.0, pitchSemitones = -3.0,
        reverbRoom = ReverbRoom.HALL, reverbAmount = 0.5, echoAmount = 0.3, evenOut = 0.7, ducking = true, duckingDb = -18.0)

    @Test fun effectsGoOnTheSoundOfTheSelectionAndAreKeptInRange() {
        val t = AudioEffectEdits.setEffects(t0, listOf(video.id), { fx.copy(bassDb = 40.0, duckingDb = -1.0) }).ok()
        val e = t.clip(sound.id)!!.effects
        assertEquals(12.0, e.bassDb, 0.0)
        assertEquals(-3.0, e.duckingDb, 0.0)
        assertEquals(VoicePreset.ROBOT, e.voice)
        assertEquals(AudioEffects.NONE, t.clip(video.id)!!.effects)
        assertEquals(AudioEdits.NO_SOUND, AudioEffectEdits.setEffects(t0, listOf(t0.clipsOn("Video 1")[1].id)) { fx }.refusal())
    }

    @Test fun splitAndDuplicateKeepEachClipsEffects() {
        val t = AudioEffectEdits.setEffects(t0, listOf(song.id)) { fx }.ok()
        val split = ClipEdits.split(t, fm25, song.startUs + f(50), listOf(song.id)).ok()
        val halves = split.tracks.first { it.name == "Audio 2" }.clips
        assertEquals(2, halves.size)
        assertTrue(halves.all { it.effects == fx })
        val dup = ClipPlacement.duplicate(t, fm25, listOf(song.id)).ok()
        assertEquals(2, dup.allClips().count { it.second.mediaId == song.mediaId && it.second.effects == fx })
    }

    @Test fun eachChangeIsOneUndoStep() {
        var h = UndoHistory(t0)
        val a = AudioEffectEdits.setEffects(t0, listOf(song.id)) { it.copy(trebleDb = 6.0) }.ok()
        h = h.record(a)
        val b = AudioEffectEdits.setEffects(a, listOf(song.id)) { it.copy(voice = VoicePreset.CAVE) }.ok()
        h = h.record(b)
        h = h.undo()
        assertEquals(a, h.present)
        assertEquals(null, h.present.clip(song.id)!!.effects.voice)
        h = h.undo()
        assertEquals(AudioEffects.NONE, h.present.clip(song.id)!!.effects)
        assertEquals(VoicePreset.CAVE, h.redo().redo().present.clip(song.id)!!.effects.voice)
    }

    @Test fun normalizeScalesTheVolumeAndItsKeyframes() {
        val withKeys = ClipEdits.mapClips(t0, setOf(song.id)) {
            it.copy(volume = 0.5, keyframes = listOf(Keyframe(0, KeyValues(volume = 0.5)), Keyframe(f(25), KeyValues(volume = 0.25))))
        }
        // Measured −20 LUFS: +6 dB to reach −14, about 1.995×.
        val t = AudioEffectEdits.normalize(withKeys, song.id, -20.0).ok()
        val c = t.clip(song.id)!!
        assertEquals(0.5 * 1.9953, c.volume, 1e-3)
        assertEquals(0.5 * 1.9953, c.keyframes[0].values.volume, 1e-3)
        assertEquals(0.25 * 1.9953, c.keyframes[1].values.volume, 1e-3)
        // Too quiet: at most 1000%.
        assertEquals(10.0, AudioEffectEdits.normalize(t0, song.id, -80.0).ok().clip(song.id)!!.volume, 0.0)
        // Silence can't be normalized.
        assertEquals("This clip is silent, so there is nothing to normalize.", AudioEffectEdits.normalize(t0, song.id, Double.NEGATIVE_INFINITY).refusal())
    }

    @Test fun newVoiceoverTakesDuckOtherSoundsAndOtherClipsDoNot() {
        assertTrue(AudioEffects.VOICEOVER.ducking)
        assertFalse(AudioEffects.NONE.ducking)
        val p = RecordingEdits.place(fm25, f(10), null, 48_000 * 3, 48_000)!!
        val r = RecordingEdits.add(t0, "rec", RecordingEdits.fileDurationUs(48_000 * 3, 48_000), p, null).applied()
        val take = r.timeline.allClips().first { it.second.mediaId == "rec" }.second
        assertEquals(AudioEffects.VOICEOVER, take.effects)
        assertTrue(t0.allClips().none { it.second.effects.ducking })
    }

    @Test fun neutralEffectsAndPresetsAndMasterGain() {
        assertTrue(AudioEffects.NONE.isNeutral)
        assertTrue(AudioEffects(ducking = true).isNeutral)
        assertTrue(AudioEffects(voice = VoicePreset.HALL, voiceStrength = 0.0).isNeutral)
        assertFalse(fx.isNeutral)
        assertTrue(EqPreset.BASS_BOOST.matches(AudioEffects(bassDb = 6.0)))
        assertFalse(EqPreset.FLAT.matches(AudioEffects(bassDb = 6.0)))
        assertEquals(0.0, MasterSound(LoudnessTarget.OFF, -20.0).gainDb, 0.0)
        assertEquals(0.0, MasterSound(LoudnessTarget.SOCIAL, null).gainDb, 0.0)
        assertEquals(6.0, MasterSound(LoudnessTarget.SOCIAL, -20.0).gainDb, 1e-9)
        assertEquals(-3.0, MasterSound(LoudnessTarget.BROADCAST, -20.0).gainDb, 1e-9)
    }
}
