package com.vedit.core.project

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ManifestCodecTest {
    private val codec = ManifestCodec()
    private val manifest = ProjectManifest(
        id = "abc", name = "Trip", createdAtMs = 1, modifiedAtMs = 2, lastOpenedAtMs = 3, folder = "Travel",
        settings = sampleSettings, media = listOf(sampleMedia(1), sampleMedia(2)),
    )

    @Test fun roundTripIsExact() {
        val text = codec.encode(manifest)
        val decoded = codec.decode(text)
        assertEquals(manifest, decoded)
        assertEquals(text, codec.encode(decoded))
        assertTrue(text.contains("\"schemaVersion\": 26"))
    }

    @Test fun newerSchemaIsRefusedWithClearMessage() {
        val text = codec.encode(manifest).replace("\"schemaVersion\": 26", "\"schemaVersion\": 27")
        try {
            codec.decode(text)
            fail("expected refusal")
        } catch (e: ManifestException.NewerVersion) {
            assertEquals(27, e.found)
            assertEquals(26, e.supported)
            assertTrue(e.message!!.contains("newer version of VEDIT Studio"))
            assertTrue(e.message!!.contains("project format 27"))
        }
    }

    @Test(expected = ManifestException.Corrupt::class)
    fun missingVersionIsCorrupt() {
        codec.decode("""{"id":"x"}""")
    }

    @Test fun truncatedJsonIsCorrupt() {
        val text = codec.encode(manifest)
        try {
            codec.decode(text.substring(0, text.length / 2))
            fail()
        } catch (e: ManifestException.Corrupt) {
            assertTrue(e.message!!.startsWith("The project file is damaged"))
        }
    }

    @Test(expected = ManifestException.Corrupt::class)
    fun emptyFileIsCorrupt() {
        codec.decode("")
    }

    @Test(expected = ManifestException.Corrupt::class)
    fun unknownFieldsAreRejected() {
        codec.decode(codec.encode(manifest).replaceFirst("{", "{\"bogus\": 1,"))
    }

    // Migration framework, exercised with the real v1 → v2 → v3 → v4 → v5 → v6 → v7 → v8 → v9 → v10 → v11 → v12 → v13 → v14 → v15 → v16 → v17 → v18 → v19 → v20 → v21 → v22 → v23 → v24 → v25 → v26 steps followed by two synthetic steps.
    private fun rename(obj: JsonObject, from: String, to: String, version: Int, transform: (String) -> String = { it }) =
        JsonObject(
            obj.entries.associate { (k, v) ->
                if (k == from) to to JsonPrimitive(transform((v as JsonPrimitive).content)) else k to v
            } + ("schemaVersion" to JsonPrimitive(version)),
        )

    @Test fun migrationStepsRunInOrder() {
        val steps = Migrations.ALL + listOf(
            Migration(26) { rename(it, "name", "projectTitle", 27) },
            Migration(27) { rename(it, "projectTitle", "name", 28) { t -> t.uppercase() } },
        )
        val decoded = ManifestCodec(steps, currentVersion = 28).decode(v1Fixture())
        assertEquals("BEACH DAY", decoded.name)
        assertEquals(28, decoded.schemaVersion)
        assertEquals(2, decoded.media.size)
    }

    @Test fun missingStepFails() {
        val withGap = ManifestCodec(emptyList(), currentVersion = 2)
        try {
            withGap.decode(v1Fixture())
            fail()
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(1, e.fromVersion)
        }
    }

    @Test fun stepThatForgetsVersionFails() {
        val bad = ManifestCodec(listOf(Migration(1) { it }), currentVersion = 2)
        try {
            bad.decode(v1Fixture())
            fail()
        } catch (e: ManifestException.MigrationFailed) {
            assertTrue(e.message!!.contains("expected 2"))
        }
    }

    @Test fun realMigrationListIsContiguous() {
        val froms = Migrations.ALL.map { it.fromVersion }
        assertEquals((1 until ManifestCodec.CURRENT_SCHEMA_VERSION).toList(), froms)
    }
}

