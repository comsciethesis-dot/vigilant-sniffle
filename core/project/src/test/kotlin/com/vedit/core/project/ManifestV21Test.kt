package com.vedit.core.project

import com.vedit.core.model.CanvasColor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** PRJ-22: manifest v21 (the project's canvas colour) and the v20 → v21 migration, on a v20 fixture. */
class ManifestV21Test {
    private val codec = ManifestCodec()

    private fun v20Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v20.json")) { "fixture missing" }.readText()

    @Test fun v20FixtureOpensUnchangedOnABlackCanvas() {
        val v20Json = ManifestCodec.json.parseToJsonElement(v20Fixture()).jsonObject
        assertEquals(20, (v20Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v20Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertEquals(CanvasColor.BLACK, m.settings.backgroundColor)
        val v21Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v21 field is added", v20Json, stripV21(v21Json))
        assertEquals("the migration writes exactly what the v21 code writes", stripV22(v21Json), Migrations.v20ToV21(v20Json))
    }

    @Test fun aV20FileWithABackgroundColourIsRefused() {
        val v20Json = ManifestCodec.json.parseToJsonElement(v20Fixture()).jsonObject
        val bad = Migrations.v20ToV21(v20Json) + ("schemaVersion" to JsonPrimitive(20))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v20 file with a background colour is not a real v20 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(20, e.fromVersion)
        }
    }

    @Test fun backgroundColourRoundTrips() {
        val m = codec.decode(v20Fixture())
        val teal = CanvasColor.rgb(0, 163, 163)
        val changed = m.copy(settings = m.settings.copy(backgroundColor = teal))
        val back = codec.decode(codec.encode(changed))
        assertEquals(teal, back.settings.backgroundColor)
        assertEquals(changed, back)
    }
}
