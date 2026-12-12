package com.vedit.core.project

import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.SpeedCurve
import com.vedit.core.model.timeline.SpeedPoint
import com.vedit.core.model.timeline.SpeedRamp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M8 Part B: manifest v15 (speed ramps, VID-14) and the v14 → v15 migration, on a v14 fixture in the 0.8.0-m8a format. */
class ManifestV15Test {
    private val codec = ManifestCodec()

    private fun v14Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v14.json")) { "fixture missing" }.readText()

    @Test fun v14FixtureOpensUnchangedWithNoRamps() {
        val v14Json = ManifestCodec.json.parseToJsonElement(v14Fixture()).jsonObject
        assertEquals(14, (v14Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v14Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue(m.timeline.allClips().all { it.second.speedCurve == null })
        val v15Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v15 field is added", v14Json, stripV15(v15Json))
        assertEquals("the migration writes exactly what the v15 code wrote", stripV16(v15Json), Migrations.v14ToV15(v14Json))
    }

    @Test fun aV14FileThatAlreadyHasARampIsRefused() {
        val v14Json = ManifestCodec.json.parseToJsonElement(v14Fixture()).jsonObject
        val bad = Migrations.v14ToV15(v14Json) + ("schemaVersion" to JsonPrimitive(14))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v14 file with speed curves is not a real v14 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(14, e.fromVersion)
        }
    }

    @Test fun rampsRoundTrip() {
        val m = codec.decode(v14Fixture())
        val clip = m.timeline.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        val ramp = SpeedCurve(listOf(SpeedPoint(0, 100), SpeedPoint(500_000, 300), SpeedPoint(900_000, 50)), SpeedRamp.CUSTOM)
        val t = m.timeline.copy(tracks = m.timeline.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == clip.id) it.copy(speedCurve = ramp) else it }) })
        val changed = m.copy(timeline = t)
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        assertEquals(ramp, back.timeline.clip(clip.id)!!.speedCurve)
    }
}
