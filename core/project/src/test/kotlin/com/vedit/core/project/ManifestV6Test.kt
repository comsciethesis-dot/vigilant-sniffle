package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.TimelineValidator
import com.vedit.core.model.timeline.TrackKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * M3 Part C: manifest v6 (keyframes, scale X/Y) and the v5 → v6 migration, on a v5 fixture written by the
 * 0.3.0-m3b2 code (an overlay with a transform, two text clips, two subtitle tracks, linked sound).
 */
class ManifestV6Test {
    private val codec = ManifestCodec()

    private fun v5Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v5.json")) { "fixture missing" }.readText()

    @Test fun v5FixtureMigratesWithNoAnimationAndEveryV5FieldKept() {
        val v5Json = ManifestCodec.json.parseToJsonElement(v5Fixture()).jsonObject
        assertEquals(5, (v5Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v5Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertEquals(emptyList<String>(), TimelineValidator.problems(m.timeline, FrameMath(m.settings.frameRate)))
        val clips = m.timeline.allClips().map { it.second }.toList()
        assertEquals(8, clips.size)
        for (c in clips) {
            assertTrue("${c.id} has no keyframes", c.keyframes.isEmpty())
            assertEquals(1.0, c.visual.scaleX, 0.0)
            assertEquals(1.0, c.visual.scaleY, 0.0)
            // Without keyframes the look at any time is the stored look: what v5 drew.
            assertEquals(c.visual, c.visualAt(c.startUs))
            assertEquals(c.visual, c.visualAt(c.endUs - 1))
        }
        val overlay = clips.first { it.visual.blend.name == "SCREEN" }
        assertEquals(0.5, overlay.visual.scale, 0.0)
        assertEquals(33.5, overlay.visual.rotation, 0.0)
        // Removing the v6 fields gives the v5 JSON back exactly, and the step writes what the v6 encoder writes.
        val v6Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals(v5Json, stripV6(v6Json))
        assertEquals(stripV7(v6Json), Migrations.v5ToV6(v5Json))
    }

    @Test fun stepIsOneVersionAndRefusesAV5FileWithKeyframes() {
        val v5Json = ManifestCodec.json.parseToJsonElement(v5Fixture()).jsonObject
        assertEquals(6, (Migrations.v5ToV6(v5Json)["schemaVersion"] as JsonPrimitive).content.toInt())
        val bad = Migrations.v5ToV6(v5Json) + ("schemaVersion" to JsonPrimitive(5))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v5 file with keyframes is not a real v5 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(5, e.fromVersion)
        }
    }

    @Test fun keyframesWithEasingAndCustomCurvesRoundTrip() {
        val m = codec.decode(v5Fixture())
        val fm = FrameMath(m.settings.frameRate)
        val overlay = m.timeline.tracks.first { it.kind == TrackKind.VIDEO && it.clips.any { c -> c.visual.scale == 0.5 } }.clips.first()
        var t = m.timeline
        fun ok(r: EditResult) = (r as EditResult.Applied).timeline.also { t = it }
        ok(KeyframeEdits.add(t, fm, overlay.id, overlay.startUs))
        ok(KeyframeEdits.setVisualAt(t, fm, listOf(overlay.id), overlay.startUs + 1_000_000) { it.copy(x = -0.3, scaleX = 1.5, opacity = 0.2) })
        ok(KeyframeEdits.setEasing(t, overlay.id, 0, Easing.CUSTOM, BezierCurve(0.1, 0.7, 0.3, 1.0)))
        val animated = m.copy(timeline = t)
        val back = codec.decode(codec.encode(animated))
        assertEquals(animated.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        val clip = back.timeline.clip(overlay.id)!!
        assertEquals(2, clip.keyframes.size)
        assertEquals(Easing.CUSTOM, clip.keyframes.first().easing)
        assertEquals(BezierCurve(0.1, 0.7, 0.3, 1.0), clip.keyframes.first().curve)
        assertEquals(emptyList<String>(), TimelineValidator.problems(back.timeline, fm))
    }
}
