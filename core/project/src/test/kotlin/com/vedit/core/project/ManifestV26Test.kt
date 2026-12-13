package com.vedit.core.project

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** FX-16: manifest v26 (a clip's `pose`) and the v25 → v26 migration, on a v25 fixture. */
class ManifestV26Test {
    private val codec = ManifestCodec()

    private fun v25Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v25.json")) { "fixture missing" }.readText()

    @Test fun v25FixtureOpensUnchangedWithNoPose() {
        val oldJson = ManifestCodec.json.parseToJsonElement(v25Fixture()).jsonObject
        assertEquals(25, (oldJson["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v25Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val clips = m.timeline.tracks.flatMap { it.clips }
        assertTrue(clips.isNotEmpty())
        assertTrue(clips.none { it.pose != null })
        val newJson = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v26 field is added", oldJson, stripV26(newJson))
        assertEquals("the migration writes exactly what the v26 code writes", newJson, Migrations.v25ToV26(oldJson))
    }

    @Test fun aV25FileWithPoseIsRefused() {
        val oldJson = ManifestCodec.json.parseToJsonElement(v25Fixture()).jsonObject
        val bad = Migrations.v25ToV26(oldJson) + ("schemaVersion" to JsonPrimitive(25))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v25 file with pose is not a real v25 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(25, e.fromVersion)
        }
    }

    @Test fun poseRoundTrips() {
        val m = codec.decode(v25Fixture())
        val tracks = m.timeline.tracks.map { tr -> tr.copy(clips = tr.clips.map { it.copy(pose = com.vedit.core.model.timeline.PoseRef("file:///p/pose-1.vpose", 1_980_000)) }) }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        assertEquals(changed, codec.decode(codec.encode(changed)))
    }
}
