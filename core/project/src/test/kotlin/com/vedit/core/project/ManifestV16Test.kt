package com.vedit.core.project

import com.vedit.core.model.ReversedFrom
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M8 Part B2: manifest v16 (reversed copies, VID-15) and the v15 → v16 migration, on a v15 fixture in the 0.8.1-m8b format. */
class ManifestV16Test {
    private val codec = ManifestCodec()

    private fun v15Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v15.json")) { "fixture missing" }.readText()

    @Test fun v15FixtureOpensUnchangedWithNothingReversed() {
        val v15Json = ManifestCodec.json.parseToJsonElement(v15Fixture()).jsonObject
        assertEquals(15, (v15Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v15Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue(m.media.all { it.metadata.reversedFrom == null })
        val v16Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v16 field is added", v15Json, stripV16(v16Json))
        assertEquals("the migration writes exactly what the v16 code wrote", stripV17(v16Json), Migrations.v15ToV16(v15Json))
    }

    @Test fun aV15FileThatAlreadyMarksAReversedCopyIsRefused() {
        val v15Json = ManifestCodec.json.parseToJsonElement(v15Fixture()).jsonObject
        val bad = Migrations.v15ToV16(v15Json) + ("schemaVersion" to JsonPrimitive(15))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v15 file with reversed copies is not a real v15 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(15, e.fromVersion)
        }
    }

    @Test fun reversedCopiesRoundTrip() {
        val m = codec.decode(v15Fixture())
        val media = m.media.mapIndexed { i, it -> if (i == 0) it.copy(metadata = it.metadata.copy(reversedFrom = ReversedFrom("m2", 400_000, 2_600_000))) else it }
        val changed = m.copy(media = media)
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        assertEquals(ReversedFrom("m2", 400_000, 2_600_000), back.media[0].metadata.reversedFrom)
    }
}
