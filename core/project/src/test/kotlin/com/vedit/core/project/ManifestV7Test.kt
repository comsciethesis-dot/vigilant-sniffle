package com.vedit.core.project

import com.vedit.core.model.VLog
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.TextAnimEdits
import com.vedit.core.model.timeline.TrackKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * M3 Part D: manifest v7 (text animations, TXT-07) and the v6 → v7 migration, on a v6 fixture written by the
 * 0.3.0-m3c2 code (text with keyframes, subtitle tracks, an overlay, linked sound).
 */
class ManifestV7Test {
    private val codec = ManifestCodec()

    private fun v6Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v6.json")) { "fixture missing" }.readText()

    @Test fun v6FixtureOpensWithNoAnimationsAndEveryV6FieldKept() {
        val v6Json = ManifestCodec.json.parseToJsonElement(v6Fixture()).jsonObject
        assertEquals(6, (v6Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v6Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue(m.timeline.tracks.all { it.animation == null })
        assertTrue(m.timeline.allClips().all { it.second.animation == null })
        // The keyframes written by v6 are still there.
        assertTrue(m.timeline.allClips().any { it.second.keyframes.size == 2 })
        val v7Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals(v6Json, stripV7(v7Json))
        assertEquals(stripV8(v7Json), Migrations.v6ToV7(v6Json))
    }

    @Test fun aV6FileThatAlreadyHasAnimationsIsRefused() {
        val v6Json = ManifestCodec.json.parseToJsonElement(v6Fixture()).jsonObject
        val bad = Migrations.v6ToV7(v6Json) + ("schemaVersion" to JsonPrimitive(6))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v6 file with animations is not a real v6 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(6, e.fromVersion)
        }
    }

    @Test fun animationsRoundTripAndUnknownPresetsBecomeNoneWithALogEntry() {
        val m = codec.decode(v6Fixture())
        val text = m.timeline.tracks.first { it.kind == TrackKind.TEXT }.clips.first()
        val subs = m.timeline.tracks.first { it.kind == TrackKind.SUBTITLE }
        var t = (TextAnimEdits.setForClips(m.timeline, listOf(text.id)) { TextAnimation(inId = "in.fade_in", inUs = 700_000, loopId = "loop.donut", loopSpeed = 1.5) } as EditResult.Applied).timeline
        t = (TextAnimEdits.setForTrack(t, subs.id) { TextAnimation(captionId = "cap.simple_karaoke", highlightColor = 0xFF00E5FF) } as EditResult.Applied).timeline
        val animated = m.copy(timeline = t)
        val back = codec.decode(codec.encode(animated))
        assertEquals(animated, back)
        assertEquals("loop.donut", back.timeline.clip(text.id)!!.animation!!.loopId)

        val logged = ArrayList<String>()
        VLog.install { _, _, message, _ -> logged += message }
        try {
            val unknown = codec.encode(animated).replace("\"in.fade_in\"", "\"in.from_the_future\"").replace("\"cap.simple_karaoke\"", "\"cap.nope\"")
            val loaded = codec.decode(unknown)
            val a = loaded.timeline.clip(text.id)!!.animation!!
            assertNull(a.inId)
            assertEquals("loop.donut", a.loopId)
            // The subtitle track had only the unknown caption: nothing is left.
            assertNull(loaded.timeline.track(subs.id)!!.animation)
            assertTrue(logged.any { "in.from_the_future" in it })
            assertTrue(logged.any { "cap.nope" in it })
        } finally {
            VLog.install { _, _, _, _ -> }
        }
    }
}
