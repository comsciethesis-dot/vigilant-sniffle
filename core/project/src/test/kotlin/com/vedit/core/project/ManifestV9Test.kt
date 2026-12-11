package com.vedit.core.project

import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.audio.LoudnessTarget
import com.vedit.core.model.audio.MasterSound
import com.vedit.core.model.audio.ReverbRoom
import com.vedit.core.model.audio.VoicePreset
import com.vedit.core.model.timeline.ClipKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * M4 Part B: manifest v9 (clip audio effects, the project's master sound) and the v8 → v9 migration, on a v8 fixture
 * written by the 0.4.0-m4a code (a soloed audio track with a clip at 50%, fades and Left only; text with keyframes
 * and animations).
 */
class ManifestV9Test {
    private val codec = ManifestCodec()

    private fun v8Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v8.json")) { "fixture missing" }.readText()

    @Test fun v8FixtureOpensWithNoEffectsLoudnessOffAndEverythingElseTheSame() {
        val v8Json = ManifestCodec.json.parseToJsonElement(v8Fixture()).jsonObject
        assertEquals(8, (v8Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v8Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val clips = m.timeline.allClips().map { it.second }.toList()
        assertTrue(clips.any { it.kind == ClipKind.AUDIO })
        assertTrue("every clip has no effects", clips.all { it.effects == AudioEffects.NONE && it.effects.isNeutral && !it.effects.ducking })
        assertEquals(MasterSound.DEFAULT, m.master)
        assertEquals(0.0, m.master.gainDb, 0.0)
        // The v8 sound settings are unchanged.
        val sound = clips.first { it.volume == 0.5 }
        assertEquals(1_000_000L, sound.fadeInUs)
        assertEquals(ChannelMode.LEFT, sound.channels)
        assertTrue(m.timeline.tracks.any { it.solo })

        val v9Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v9 fields are added", v8Json, stripV9(v9Json))
        assertEquals("the migration writes exactly what the v9 code writes", stripV10(v9Json), Migrations.v8ToV9(v8Json))
    }

    @Test fun aV8FileThatAlreadyHasEffectsIsRefused() {
        val v8Json = ManifestCodec.json.parseToJsonElement(v8Fixture()).jsonObject
        val bad = Migrations.v8ToV9(v8Json) + ("schemaVersion" to JsonPrimitive(8))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v8 file with effects is not a real v8 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(8, e.fromVersion)
        }
    }

    @Test fun effectsAndMasterSoundRoundTrip() {
        val m = codec.decode(v8Fixture())
        val t = m.timeline
        val clip = t.allClips().first { it.second.kind == ClipKind.AUDIO }.second
        val fx = AudioEffects(
            voice = VoicePreset.ROBOT, voiceStrength = 0.4, bassDb = 6.0, middleDb = -2.5, trebleDb = 3.0, pitchSemitones = -3.0,
            reverbRoom = ReverbRoom.CHURCH, reverbAmount = 0.6, echoDelayMs = 420.0, echoAmount = 0.3, evenOut = 0.7,
            ducking = true, duckingDb = -18.0,
        )
        val changed = m.copy(
            timeline = t.copy(tracks = t.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == clip.id) it.copy(effects = fx) else it }) }),
            master = MasterSound(LoudnessTarget.SOCIAL, -20.5),
        )
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed, back)
        assertEquals(fx, back.timeline.clip(clip.id)!!.effects)
        assertEquals(6.5, back.master.gainDb, 1e-9)
    }
}
