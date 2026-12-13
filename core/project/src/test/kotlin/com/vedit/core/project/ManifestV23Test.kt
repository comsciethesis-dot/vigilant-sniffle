package com.vedit.core.project

import com.vedit.core.model.text.TextDirection
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** TXT-15: manifest v23 (font weight, strikethrough, direction, gradient text) and the v22 → v23 migration, on a v22 fixture. */
class ManifestV23Test {
    private val codec = ManifestCodec()

    private fun v22Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v22.json")) { "fixture missing" }.readText()

    @Test fun v22FixtureOpensUnchangedWithTheOldLook() {
        val v22Json = ManifestCodec.json.parseToJsonElement(v22Fixture()).jsonObject
        assertEquals(22, (v22Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v22Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val styles = m.timeline.tracks.mapNotNull { it.textStyle } + m.timeline.tracks.flatMap { it.clips }.mapNotNull { it.textStyle }
        assertTrue(styles.isNotEmpty())
        for (s in styles) {
            assertEquals(400, s.weight)
            assertFalse(s.strikethrough)
            assertEquals(TextDirection.AUTO, s.direction)
            assertFalse(s.gradient)
        }
        val v23Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v23 fields are added", v22Json, stripV23(v23Json))
        assertEquals("the migration writes exactly what the v23 code writes", stripV24(v23Json), Migrations.v22ToV23(v22Json))
    }

    @Test fun aV22FileWithV23FieldsIsRefused() {
        val v22Json = ManifestCodec.json.parseToJsonElement(v22Fixture()).jsonObject
        val bad = Migrations.v22ToV23(v22Json) + ("schemaVersion" to JsonPrimitive(22))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v22 file with v23 style fields is not a real v22 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(22, e.fromVersion)
        }
    }

    @Test fun newStyleFieldsRoundTrip() {
        val m = codec.decode(v22Fixture())
        val tracks = m.timeline.tracks.map { tr ->
            tr.copy(clips = tr.clips.map { c ->
                c.textStyle?.let { c.copy(textStyle = it.copy(fontId = "montserrat", weight = 800, strikethrough = true, direction = TextDirection.RTL,
                    gradient = true, gradientColors = listOf(0xFF00FF00, 0xFF0000FF, 0xFFFF0000), gradientAngle = 90.0)) } ?: c
            })
        }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed, back)
        assertTrue(back.timeline.tracks.flatMap { it.clips }.any { it.textStyle?.gradientColors?.size == 3 })
    }
}
