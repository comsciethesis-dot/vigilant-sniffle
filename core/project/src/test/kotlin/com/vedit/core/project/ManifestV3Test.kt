package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Speed
import com.vedit.core.model.timeline.TimelineValidator
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M3 Part A: manifest v3 (clip speed, freeze and look) and the v2 → v3 migration, on a v2 fixture. */
class ManifestV3Test {
    private val codec = ManifestCodec()

    private fun v2Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v2.json")) { "fixture missing" }.readText()

    @Test fun v2FixtureMigratesWithDefaultsAndEveryV2FieldKept() {
        val v2Json = ManifestCodec.json.parseToJsonElement(v2Fixture()).jsonObject
        assertEquals(2, (v2Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v2Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val clips = m.timeline.allClips().map { it.second }.toList()
        assertEquals(4, clips.size)
        for (c in clips) {
            assertEquals(Speed.NORMAL, c.speedPercent)
            assertTrue(c.keepPitch)
            assertEquals(false, c.frozen)
            assertEquals(ClipVisual.DEFAULT, c.visual)
        }
        assertEquals(emptyList<String>(), TimelineValidator.problems(m.timeline, FrameMath(m.settings.frameRate)))
        // Everything v2 had is unchanged: removing the v3 fields from the re-encoded JSON gives the v2 JSON back.
        val v3Json = stripV6(ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject)
        assertEquals(stripV3(v2Json), stripV3(v3Json) - "schemaVersion" + ("schemaVersion" to JsonPrimitive(2)))
        // The migration writes the defaults explicitly, exactly as the encoder writes them (after the v4 step).
        val migrated = Migrations.v3ToV4(Migrations.v2ToV3(v2Json))
        assertEquals(v3Json.getValue("timeline"), migrated.getValue("timeline"))
    }

    @Test fun stepIsOneVersionAndRefusesAV2ClipWithALook() {
        val v2Json = ManifestCodec.json.parseToJsonElement(v2Fixture()).jsonObject
        assertEquals(3, (Migrations.v2ToV3(v2Json)["schemaVersion"] as JsonPrimitive).content.toInt())
        val bad = Migrations.v2ToV3(v2Json) + ("schemaVersion" to JsonPrimitive(2))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v2 clip with a look is not a real v2 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(2, e.fromVersion)
        }
    }

    @Test fun v3LookAndSpeedRoundTrip() {
        val m = codec.decode(v2Fixture())
        val look = ClipVisual(x = 0.25, y = -0.1, scale = 0.5, rotation = 33.5, flipH = true, crop = CropRect(0.1, 0.0, 0.9, 0.75), opacity = 0.6, blend = BlendMode.SCREEN)
        val t = m.timeline.copy(tracks = m.timeline.tracks.map { tr -> tr.copy(clips = tr.clips.map { it.copy(visual = look, speedPercent = 200, keepPitch = false) }) })
        val back = codec.decode(codec.encode(m.copy(timeline = t)))
        assertEquals(t, back.timeline)
    }

    private fun stripV3(root: JsonObject): JsonObject {
        val tl = root.getValue("timeline").jsonObject
        val tracks = tl.getValue("tracks").jsonArray.map { tr ->
            val o = tr.jsonObject
            JsonObject(o - setOf("textStyle", "subtitleY") + ("clips" to kotlinx.serialization.json.JsonArray(o.getValue("clips").jsonArray.map { c ->
                JsonObject(c.jsonObject - setOf("speedPercent", "keepPitch", "frozen", "visual", "text", "textStyle"))
            })))
        }
        return JsonObject(root - "fonts" + ("timeline" to JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
    }
}
