package com.vedit.core.project

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** FX-15: manifest v25 (a clip's `bodyMatte`) and the v24 → v25 migration, on a v24 fixture. */
class ManifestV25Test {
    private val codec = ManifestCodec()

    private fun v24Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v24.json")) { "fixture missing" }.readText()

    @Test fun v24FixtureOpensUnchangedWithNoBodyMatte() {
        val v24Json = ManifestCodec.json.parseToJsonElement(v24Fixture()).jsonObject
        assertEquals(24, (v24Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v24Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val clips = m.timeline.tracks.flatMap { it.clips }
        assertTrue(clips.isNotEmpty())
        assertTrue(clips.none { it.bodyMatte })
        val v25Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v25 field is added", v24Json, stripV25(v25Json))
        assertEquals("the migration writes exactly what the v25 code writes", stripV26(v25Json), Migrations.v24ToV25(v24Json))
    }

    @Test fun aV24FileWithBodyMatteIsRefused() {
        val v24Json = ManifestCodec.json.parseToJsonElement(v24Fixture()).jsonObject
        val bad = Migrations.v24ToV25(v24Json) + ("schemaVersion" to JsonPrimitive(24))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v24 file with bodyMatte is not a real v24 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(24, e.fromVersion)
        }
    }

    @Test fun bodyMatteRoundTrips() {
        val m = codec.decode(v24Fixture())
        val tracks = m.timeline.tracks.map { tr -> tr.copy(clips = tr.clips.map { it.copy(bodyMatte = true) }) }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        assertEquals(changed, codec.decode(codec.encode(changed)))
    }
}
