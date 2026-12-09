package com.vedit.core.project

import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.timeline.ClipKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * M4 Part A: manifest v8 (clip volume, fades, channels, keyframe volume, solo) and the v7 → v8 migration, on a v7
 * fixture written by the 0.3.0-m3d code (text with keyframes and animations, a subtitle track with a caption
 * animation, an overlay, linked sound).
 */
class ManifestV8Test {
    private val codec = ManifestCodec()

    private fun v7Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v7.json")) { "fixture missing" }.readText()

    @Test fun v7FixtureOpensAt100PercentWithNoFadesStereoNoSoloAndTheSameAnimations() {
        val v7Json = ManifestCodec.json.parseToJsonElement(v7Fixture()).jsonObject
        assertEquals(7, (v7Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v7Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val clips = m.timeline.allClips().map { it.second }.toList()
        assertTrue(clips.any { it.kind == ClipKind.AUDIO })
        for (c in clips) {
            assertEquals(1.0, c.volume, 0.0)
            assertEquals(0L, c.fadeInUs)
            assertEquals(0L, c.fadeOutUs)
            assertEquals(ChannelMode.STEREO, c.channels)
            assertTrue(c.keyframes.all { it.values.volume == 1.0 })
        }
        assertTrue(m.timeline.tracks.none { it.solo })
        // Text animations are unchanged.
        assertTrue(clips.any { it.animation?.loopId == "loop.donut" && it.animation?.inId == "in.fade_in" })
        assertTrue(m.timeline.tracks.any { it.animation?.captionId == "cap.simple_karaoke" })
        assertTrue(clips.any { it.keyframes.size == 2 })

        val v8Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals(v7Json, stripV8(v8Json))
        assertEquals(stripV9(v8Json), Migrations.v7ToV8(v7Json))
    }

    @Test fun aV7FileThatAlreadyHasSoundFieldsIsRefused() {
        val v7Json = ManifestCodec.json.parseToJsonElement(v7Fixture()).jsonObject
        val bad = Migrations.v7ToV8(v7Json) + ("schemaVersion" to JsonPrimitive(7))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v7 file with sound fields is not a real v7 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(7, e.fromVersion)
        }
    }

    @Test fun soundSettingsRoundTrip() {
        val m = codec.decode(v7Fixture())
        val t = m.timeline
        val audioTrack = t.tracks.first { tr -> tr.clips.any { it.kind == ClipKind.AUDIO } }
        val clip = audioTrack.clips.first()
        val changed = t.copy(tracks = t.tracks.map { tr ->
            if (tr.id != audioTrack.id) tr else tr.copy(solo = true, clips = tr.clips.map {
                if (it.id == clip.id) it.copy(volume = 0.5, fadeInUs = 1_000_000, fadeOutUs = 250_000, channels = ChannelMode.LEFT) else it
            })
        })
        val sound = m.copy(timeline = changed)
        val back = codec.decode(codec.encode(sound))
        assertEquals(sound, back)
        val c = back.timeline.clip(clip.id)!!
        assertEquals(0.5, c.volume, 0.0)
        assertEquals(ChannelMode.LEFT, c.channels)
        assertTrue(back.timeline.track(audioTrack.id)!!.solo)
        assertFalse(back.timeline.tracks.filter { it.id != audioTrack.id }.any { it.solo })
    }
}
