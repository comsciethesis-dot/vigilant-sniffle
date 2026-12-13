package com.vedit.core.project

import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.ChannelEasing
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyChannel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Backlog item 2 Part B (KF-11): manifest v20 (per-property keyframes) and the v19 → v20 migration, on a v19 fixture. */
class ManifestV20Test {
    private val codec = ManifestCodec()

    private fun v19Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v19.json")) { "fixture missing" }.readText()

    @Test fun v19FixtureOpensUnchangedWithEveryKeyframeKeyingEverything() {
        val v19Json = ManifestCodec.json.parseToJsonElement(v19Fixture()).jsonObject
        assertEquals(19, (v19Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v19Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val kfs = m.timeline.tracks.flatMap { it.clips }.flatMap { it.keyframes }
        assertTrue(kfs.isNotEmpty())
        assertTrue(kfs.all { it.only == null && it.channelEasing.isEmpty() })
        assertEquals(Easing.OVERSHOOT, m.timeline.clip("c17")!!.keyframes.first().easing)
        val v20Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v20 fields are added", v19Json, stripV20(v20Json))
        assertEquals("the migration writes exactly what the v20 code writes", stripV21(v20Json), Migrations.v19ToV20(v19Json))
    }

    @Test fun aV19FileWithPerPropertyKeyframesIsRefused() {
        val v19Json = ManifestCodec.json.parseToJsonElement(v19Fixture()).jsonObject
        val bad = Migrations.v19ToV20(v19Json) + ("schemaVersion" to JsonPrimitive(19))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v19 file with per-property keyframes is not a real v19 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(19, e.fromVersion)
        }
    }

    @Test fun perPropertyKeyframesRoundTrip() {
        val m = codec.decode(v19Fixture())
        val tracks = m.timeline.tracks.map { tr ->
            tr.copy(clips = tr.clips.map { c ->
                if (c.id != "c10") c else c.copy(keyframes = listOf(
                    c.keyframes[0].copy(only = setOf(KeyChannel.POSITION, KeyChannel.ROTATION),
                        channelEasing = mapOf(KeyChannel.ROTATION to ChannelEasing(Easing.CUSTOM, BezierCurve(0.2, -0.5, 0.7, 1.4)))),
                    c.keyframes[1].copy(only = setOf(KeyChannel.OPACITY)),
                ))
            })
        }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        val text = codec.encode(changed)
        val back = codec.decode(text)
        assertEquals(changed, back)
        val stored = (ManifestCodec.json.parseToJsonElement(text).jsonObject["timeline"] as JsonObject)
        assertTrue("channels stored by name", stored.toString().contains("\"ROTATION\""))
        assertNull(back.timeline.clip("c17")!!.keyframes.first().only)
        assertTrue((stored["tracks"] as JsonArray).isNotEmpty())
    }
}
