package com.vedit.core.project

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M8 Part C: manifest v17 (track groups, TL-07) and the v16 → v17 migration, on a v16 fixture in the 0.8.2-m8b2 format. */
class ManifestV17Test {
    private val codec = ManifestCodec()

    private fun v16Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v16.json")) { "fixture missing" }.readText()

    @Test fun v16FixtureOpensUnchangedWithNoGroups() {
        val v16Json = ManifestCodec.json.parseToJsonElement(v16Fixture()).jsonObject
        assertEquals(16, (v16Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v16Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue(m.timeline.tracks.isNotEmpty())
        assertTrue(m.timeline.tracks.all { it.groupId == null })
        val v17Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v17 field is added", v16Json, stripV17(v17Json))
        assertEquals("the migration writes exactly what the v17 code wrote", stripV18(v17Json), Migrations.v16ToV17(v16Json))
    }

    @Test fun aV16FileWithGroupsIsRefused() {
        val v16Json = ManifestCodec.json.parseToJsonElement(v16Fixture()).jsonObject
        val bad = Migrations.v16ToV17(v16Json) + ("schemaVersion" to JsonPrimitive(16))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v16 file with track groups is not a real v16 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(16, e.fromVersion)
        }
    }

    @Test fun groupsRoundTrip() {
        val m = codec.decode(v16Fixture())
        val tracks = m.timeline.tracks.mapIndexed { i, t -> if (i < 2) t.copy(groupId = "g90") else t }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        assertEquals(listOf("g90", "g90"), back.timeline.tracks.take(2).map { it.groupId })
    }
}
