package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.text.TextCase
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.TimelineValidator
import com.vedit.core.model.timeline.TrackKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.sqrt

/**
 * M3 Part B2: manifest v5 (text glow, underline, case, text opacity, shadow opacity and angle, box padding)
 * and the v4 → v5 migration, on a v4 fixture written by the 0.3.0-m3b code (two text clips, two subtitle
 * tracks, an imported font).
 */
class ManifestV5Test {
    private val codec = ManifestCodec()

    private fun v4Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v4.json")) { "fixture missing" }.readText()

    @Test fun v4FixtureMigratesToTheSameLookWithEveryV4FieldKept() {
        val v4Json = ManifestCodec.json.parseToJsonElement(v4Fixture()).jsonObject
        assertEquals(4, (v4Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v4Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertEquals(emptyList<String>(), TimelineValidator.problems(m.timeline, FrameMath(m.settings.frameRate)))
        val styles = m.timeline.allClips().mapNotNull { it.second.textStyle }.toList() + m.timeline.tracks.mapNotNull { it.textStyle }
        assertEquals(4, styles.size) // two text clips, two subtitle tracks
        for (s in styles) {
            // What v4 drew: opaque letters, no underline or glow, as typed, the box padding v4 had.
            assertEquals(1.0, s.textOpacity, 0.0)
            assertFalse(s.underline)
            assertFalse(s.glow)
            assertEquals(TextCase.AS_TYPED, s.textCase)
            assertEquals(TextStyle.BOX_PADDING, s.boxPadding, 0.0)
            // The v4 shadow: offset 0.05 right and 0.05 down, the colour's own alpha.
            assertEquals(45.0, s.shadowAngle, 0.0)
            assertEquals(1.0, s.shadowOpacity, 0.0)
            assertEquals(0.05 * sqrt(2.0), s.shadowOffset, 1e-12)
            assertEquals(0.05 * s.size, s.shadowDx(), 1e-9)
            assertEquals(0.05 * s.size, s.shadowDy(), 1e-9)
        }
        val shadowed = m.timeline.allClips().map { it.second }.first { it.textStyle?.shadow == true }
        assertEquals(0xB0000000, shadowed.textStyle!!.shadowColor)
        // Removing the v5 fields (and restoring the v4 offset) gives the v4 JSON back exactly.
        val v5Json = stripV6(ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject)
        assertEquals(v4Json, stripV5(v5Json) + ("schemaVersion" to JsonPrimitive(4)))
        // The migration writes exactly what the v5 encoder writes.
        assertEquals(v5Json, Migrations.v4ToV5(v4Json))
    }

    @Test fun stepIsOneVersionAndRefusesAV4FileWithV5Fields() {
        val v4Json = ManifestCodec.json.parseToJsonElement(v4Fixture()).jsonObject
        val bad = Migrations.v4ToV5(v4Json) + ("schemaVersion" to JsonPrimitive(4))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v4 file with glow is not a real v4 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(4, e.fromVersion)
        }
    }

    @Test fun newStyleFieldsRoundTrip() {
        val m = codec.decode(v4Fixture())
        val fm = FrameMath(m.settings.frameRate)
        val style = TextStyle(glow = true, glowColor = 0xFF00BCD4, glowIntensity = 0.4, glowSize = 0.33, underline = true, textCase = TextCase.TITLE,
            textOpacity = 0.5, shadow = true, shadowOpacity = 0.25, shadowAngle = 200.0, shadowOffset = 0.6, box = true, boxPadding = 0.8)
        val t = (TextEdits.addText(m.timeline, fm, 0, "new look", style) as EditResult.Applied).timeline
        val withText = m.copy(timeline = t)
        val back = codec.decode(codec.encode(withText))
        assertEquals(withText, back)
        assertEquals(style, back.timeline.tracks.first { it.kind == TrackKind.TEXT }.clips.first { it.text == "new look" }.textStyle)
        assertNull(back.timeline.tracks.first { it.kind == TrackKind.VIDEO }.clips.first().textStyle)
    }

    private fun stripV5(root: JsonObject): JsonObject {
        fun style(e: kotlinx.serialization.json.JsonElement?): kotlinx.serialization.json.JsonElement? {
            val o = e as? JsonObject ?: return e
            val offset = (o.getValue("shadowOffset") as JsonPrimitive).content.toDouble() / sqrt(2.0)
            return JsonObject(o - V5_FIELDS + ("shadowOffset" to JsonPrimitive(Math.round(offset * 1e9) / 1e9)))
        }
        val tl = root.getValue("timeline").jsonObject
        val tracks = tl.getValue("tracks").jsonArray.map { tr ->
            val o = tr.jsonObject
            JsonObject(o + ("textStyle" to style(o["textStyle"])!!) + ("clips" to JsonArray(o.getValue("clips").jsonArray.map { c ->
                JsonObject(c.jsonObject + ("textStyle" to style(c.jsonObject["textStyle"])!!))
            })))
        }
        return JsonObject(root + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    private companion object {
        val V5_FIELDS = setOf("textOpacity", "underline", "textCase", "shadowOpacity", "shadowAngle", "boxPadding", "glow", "glowColor", "glowIntensity", "glowSize")
    }
}
