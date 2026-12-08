package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.text.ProjectFont
import com.vedit.core.model.text.SrtCue
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TimelineValidator
import com.vedit.core.model.visual.BlendMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** M3 Part B: manifest v4 (text clips, subtitle tracks, imported fonts) and the v3 → v4 migration, on a v3 fixture. */
class ManifestV4Test {
    private val codec = ManifestCodec()

    private fun v3Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v3.json")) { "fixture missing" }.readText()

    @Test fun v3FixtureMigratesWithNoTextAndEveryV3FieldKept() {
        val v3Json = ManifestCodec.json.parseToJsonElement(v3Fixture()).jsonObject
        assertEquals(3, (v3Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v3Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertEquals(emptyList<ProjectFont>(), m.fonts)
        m.timeline.allClips().forEach { (_, c) -> assertNull(c.text); assertNull(c.textStyle) }
        m.timeline.tracks.forEach { assertNull(it.textStyle); assertEquals(Track.DEFAULT_SUBTITLE_Y, it.subtitleY, 0.0) }
        // The v3 look on the first video is kept.
        assertEquals(BlendMode.SCREEN, m.timeline.allClips().first { it.second.kind.name == "VIDEO" }.second.visual.blend)
        assertEquals(emptyList<String>(), TimelineValidator.problems(m.timeline, FrameMath(m.settings.frameRate)))
        // Removing the v4 fields from the re-encoded JSON gives the v3 JSON back (v5 adds nothing without text).
        val current = stripV6(ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject)
        assertEquals(v3Json, stripV4(current) + ("schemaVersion" to JsonPrimitive(3)))
        // The migration (and the v4 → v5 step after it) writes exactly what the current encoder writes.
        assertEquals(current, stripV6(Migrations.v5ToV6(Migrations.v4ToV5(Migrations.v3ToV4(v3Json)))))
    }

    @Test fun stepIsOneVersionAndRefusesAV3FileWithText() {
        val v3Json = ManifestCodec.json.parseToJsonElement(v3Fixture()).jsonObject
        val bad = Migrations.v3ToV4(v3Json) + ("schemaVersion" to JsonPrimitive(3))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v3 file with fonts is not a real v3 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(3, e.fromVersion)
        }
    }

    @Test fun textSubtitlesAndFontsRoundTrip() {
        val m = codec.decode(v3Fixture())
        val fm = FrameMath(m.settings.frameRate)
        var t = (TextEdits.addText(m.timeline, fm, 0, "Hello 😀\nsecond line", TextStyle(fontId = "u-00112233aabbccdd", bold = true, box = true)) as EditResult.Applied).timeline
        t = (TextEdits.importCues(t, fm, listOf(SrtCue(0, 1500, "Cue one"), SrtCue(500, 900, "Overlap")), "subs.srt") as EditResult.Applied).timeline
        val fonts = listOf(ProjectFont("u-00112233aabbccdd", "My Font", "00112233aabbccdd" + "0".repeat(48), "otf"))
        val withText = m.copy(timeline = t, fonts = fonts)
        val back = codec.decode(codec.encode(withText))
        assertEquals(withText.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        assertEquals(emptyList<String>(), TimelineValidator.problems(back.timeline, fm))
    }

    private fun stripV4(root: JsonObject): JsonObject {
        val tl = root.getValue("timeline").jsonObject
        val tracks = tl.getValue("tracks").jsonArray.map { tr ->
            val o = tr.jsonObject
            JsonObject(o - setOf("textStyle", "subtitleY") + ("clips" to JsonArray(o.getValue("clips").jsonArray.map { c ->
                JsonObject(c.jsonObject - setOf("text", "textStyle"))
            })))
        }
        return JsonObject(root - "fonts" + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }
}
