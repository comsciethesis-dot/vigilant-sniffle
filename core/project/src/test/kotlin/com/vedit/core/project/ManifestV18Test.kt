package com.vedit.core.project

import com.vedit.core.model.visual.Stabilization
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M8 Part D: manifest v18 (clip stabilization, VID-16) and the v17 → v18 migration, on a v17 fixture in the 0.8.3-m8c format. */
class ManifestV18Test {
    private val codec = ManifestCodec()

    private fun v17Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v17.json")) { "fixture missing" }.readText()

    @Test fun v17FixtureOpensUnchangedWithNoStabilization() {
        val v17Json = ManifestCodec.json.parseToJsonElement(v17Fixture()).jsonObject
        assertEquals(17, (v17Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v17Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue(m.timeline.tracks.any { it.clips.isNotEmpty() })
        assertTrue(m.timeline.tracks.all { tr -> tr.clips.all { it.stabilization == null } })
        assertEquals("the v17 groups survive", 2, m.timeline.tracks.count { it.groupId == "g7" })
        val v18Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v18 field is added", v17Json, stripV18(v18Json))
        assertEquals("the migration writes exactly what the v18 code wrote", v18Json, Migrations.v25ToV26(Migrations.v24ToV25(Migrations.v23ToV24(Migrations.v22ToV23(Migrations.v21ToV22(Migrations.v20ToV21(Migrations.v19ToV20(Migrations.v18ToV19(Migrations.v17ToV18(v17Json))))))))))
    }

    @Test fun aV17FileWithStabilizationIsRefused() {
        val v17Json = ManifestCodec.json.parseToJsonElement(v17Fixture()).jsonObject
        val bad = Migrations.v17ToV18(v17Json) + ("schemaVersion" to JsonPrimitive(17))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v17 file with stabilization is not a real v17 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(17, e.fromVersion)
        }
    }

    @Test fun stabilizationRoundTrips() {
        val m = codec.decode(v17Fixture())
        val s = Stabilization(50, 0.08, listOf(0L, 33_333L, 66_667L), listOf(0, 120, -40), listOf(0, -15, 60), listOf(0, 250, -100))
        val clipId = m.timeline.tracks.first { it.kind.name == "VIDEO" && it.clips.isNotEmpty() }.clips.first().id
        val tracks = m.timeline.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == clipId) it.copy(stabilization = s) else it }) }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed, back)
        assertEquals(s, back.timeline.clip(clipId)?.stabilization)
    }
}
