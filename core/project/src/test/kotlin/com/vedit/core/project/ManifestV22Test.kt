package com.vedit.core.project

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** TXT-14: manifest v22 (lasting text) and the v21 → v22 migration, on a v21 fixture. */
class ManifestV22Test {
    private val codec = ManifestCodec()

    private fun v21Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v21.json")) { "fixture missing" }.readText()

    @Test fun v21FixtureOpensUnchangedWithNoLastingText() {
        val v21Json = ManifestCodec.json.parseToJsonElement(v21Fixture()).jsonObject
        assertEquals(21, (v21Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v21Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val clips = m.timeline.tracks.flatMap { it.clips }
        assertTrue(clips.isNotEmpty())
        assertTrue(clips.none { it.lasting })
        val v22Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v22 field is added", v21Json, stripV22(v22Json))
        assertEquals("the migration writes exactly what the v22 code writes", stripV23(v22Json), Migrations.v21ToV22(v21Json))
    }

    @Test fun aV21FileWithLastingTextIsRefused() {
        val v21Json = ManifestCodec.json.parseToJsonElement(v21Fixture()).jsonObject
        val bad = Migrations.v21ToV22(v21Json) + ("schemaVersion" to JsonPrimitive(21))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v21 file with lasting text is not a real v21 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(21, e.fromVersion)
        }
    }

    @Test fun lastingTextRoundTrips() {
        val m = codec.decode(v21Fixture())
        val tracks = m.timeline.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == "c10") it.copy(lasting = true) else it }) }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed, back)
        assertTrue(back.timeline.clip("c10")!!.lasting)
    }
}
