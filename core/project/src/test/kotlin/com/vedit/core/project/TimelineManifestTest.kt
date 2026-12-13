package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TimelineValidator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** PRJ-13: manifest v2 with the timeline, and the v1 → v2 migration. */
class TimelineManifestTest {
    private val codec = ManifestCodec()
    private val env = TestEnv()

    /** Acceptance criterion 2: v1 migrates to v2 with an empty timeline and identical project settings. */
    @Test fun v1FixtureMigratesToV2WithEmptyTimelineAndIdenticalSettings() {
        val v1Text = v1Fixture()
        val v1Json = ManifestCodec.json.parseToJsonElement(v1Text).jsonObject
        assertEquals(1, (v1Json["schemaVersion"] as JsonPrimitive).content.toInt())
        assertFalse(v1Json.containsKey("timeline"))

        val migrated = codec.decode(v1Text)
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, migrated.schemaVersion)
        assertEquals(Timeline(), migrated.timeline)
        assertEquals(sampleSettings, migrated.settings)
        assertEquals("Beach day", migrated.name)
        assertEquals(listOf(sampleMedia(1), sampleMedia(2)), migrated.media)

        // Every v1 field survives unchanged: the v2 JSON minus the timeline is the v1 JSON with version 2.
        // The only addition is settings.originalAspect (M2 Part C), whose default keeps the v1 canvas.
        val v2Json = ManifestCodec.json.parseToJsonElement(codec.encode(migrated)).jsonObject
        val v2Settings = v2Json.getValue("settings").jsonObject
        assertEquals(JsonPrimitive(false), v2Settings["originalAspect"])
        // settings.backgroundColor (v21, PRJ-22) is black, the canvas every older project had.
        assertEquals(JsonPrimitive(-16777216), v2Settings["backgroundColor"])
        // packedAlpha (v14, AI-06) is added to every media item's metadata as null.
        val media = kotlinx.serialization.json.JsonArray(v2Json.getValue("media").let { it as kotlinx.serialization.json.JsonArray }.map { m ->
            val item = m.jsonObject
            JsonObject(item + ("metadata" to JsonObject(item.getValue("metadata").jsonObject - "packedAlpha" - "reversedFrom")))
        })
        val comparable = v2Json - "timeline" - "fonts" - "master" + ("settings" to JsonObject(v2Settings - "originalAspect" - "backgroundColor")) + ("media" to media)
        assertEquals(JsonObject(v1Json + ("schemaVersion" to JsonPrimitive(ManifestCodec.CURRENT_SCHEMA_VERSION))), JsonObject(comparable))
    }

    @Test fun migrationStepIsExactlyOneVersionAndRefusesATimelineInV1() {
        val v1Json = ManifestCodec.json.parseToJsonElement(v1Fixture()).jsonObject
        val v2 = Migrations.v1ToV2(v1Json)
        assertEquals(2, (v2["schemaVersion"] as JsonPrimitive).content.toInt())
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(v1Json + ("timeline" to v2["timeline"]!!))))
            fail("a v1 file with a timeline is not a real v1 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(1, e.fromVersion)
        }
    }

    /** Acceptance criterion 2: a manifest from a newer version is refused, never guessed at. */
    @Test fun newerManifestIsRefused() {
        val newer = codec.encode(codec.decode(v1Fixture())).replace("\"schemaVersion\": 23", "\"schemaVersion\": 24")
        try {
            codec.decode(newer)
            fail()
        } catch (e: ManifestException.NewerVersion) {
            assertEquals(24, e.found)
            assertEquals(23, e.supported)
            assertTrue(e.message!!.contains("newer version of VEDIT Studio"))
        }
    }

    @Test fun existingV1ProjectOpensAndIsSavedAsV2() {
        val store = env.store()
        val id = "0f6c2f2e-6f1d-4c55-9a43-6a2d5b7c9e01"
        store.installNew(id, v1Fixture().toByteArray()) {}
        val loaded = store.loadOrThrow(id)
        assertEquals(Timeline(), loaded.timeline)
        assertTrue(store.readManifestBytes(id).toString(Charsets.UTF_8).contains("\"schemaVersion\": 1")) // opening does not rewrite
        store.save(loaded)
        val text = store.readManifestBytes(id).toString(Charsets.UTF_8)
        assertTrue(text.contains("\"schemaVersion\": 23"))
        assertTrue(text.contains("\"timeline\""))
        assertEquals(loaded.copy(modifiedAtMs = store.loadOrThrow(id).modifiedAtMs), store.loadOrThrow(id))
    }

    @Test fun v1VeditArchiveImportsAsV2() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry(VeditArchive.FORMAT_ENTRY)); z.write(VeditArchive.FORMAT_HEADER.toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry(ProjectStore.MANIFEST)); z.write(v1Fixture().toByteArray()); z.closeEntry()
        }
        val store = env.store()
        val result = VeditArchive(store).import(ByteArrayInputStream(out.toByteArray()))
        assertEquals(Timeline(), result.manifest.timeline)
        assertTrue(store.readManifestBytes(result.manifest.id).toString(Charsets.UTF_8).contains("\"schemaVersion\": 23"))
    }

    /** Acceptance criterion 7: a timeline with 500 clips saves and loads back identical. */
    @Test fun fiveHundredClipTimelineSavesAndLoadsIdentical() {
        val timeline = bigTimeline(500)
        assertTrue(timeline.clipCount >= 500)
        assertEquals(emptyList<String>(), TimelineValidator.problems(timeline, FrameMath(sampleSettings.frameRate)))
        val store = env.store()
        val p = store.create("Big", sampleSettings)
        val saved = store.save(store.loadOrThrow(p.id).copy(media = listOf(sampleMedia(1), sampleMedia(2)), timeline = timeline))
        val bytes = store.readManifestBytes(p.id)

        val reloaded = env.store().loadOrThrow(p.id) // a fresh store, as after process death
        assertEquals(saved, reloaded)
        assertEquals(timeline, reloaded.timeline)
        assertArrayEquals(bytes, codec.encodeBytes(reloaded))
    }

    /** Acceptance criterion 7: the crash-mid-write guarantee holds for v2 manifests with a large timeline. */
    @Test fun crashMidWriteKeepsLastGoodV2Timeline() {
        val store = env.store()
        val p = store.create("Crash", sampleSettings)
        val good = store.save(store.loadOrThrow(p.id).copy(timeline = bigTimeline(500)))
        val goodBytes = store.readManifestBytes(p.id)
        val changed = good.copy(timeline = bigTimeline(520))

        for (failAfter in listOf(10, goodBytes.size / 3, goodBytes.size - 5)) {
            val crashing = AtomicFileWriter(streamWrapper = { out -> Dying(out, failAfter) })
            try {
                ProjectStore(env.root, ManifestCodec(), crashing, env.clock, env.ids).save(changed)
                fail("expected simulated crash")
            } catch (_: IOException) {
            }
            assertArrayEquals(goodBytes, store.readManifestBytes(p.id))
        }
        val diesBeforeRename = AtomicFileWriter(beforeRename = { throw IOException("killed before rename") })
        try {
            ProjectStore(env.root, ManifestCodec(), diesBeforeRename, env.clock, env.ids).save(changed)
            fail()
        } catch (_: IOException) {
        }
        File(store.projectDir(p.id), "project.json${AtomicFileWriter.TEMP_MARKER}dead").writeText("{\"schemaVersion\": 2, \"timeline\": {\"tra")
        val loaded = env.store().load(p.id) as LoadResult.Loaded
        assertEquals(good, loaded.manifest)
        assertEquals(null, loaded.recoveredFromBackup)
    }

    private class Dying(out: OutputStream, private val failAfter: Int) : FilterOutputStream(out) {
        private var written = 0
        override fun write(b: ByteArray, off: Int, len: Int) {
            val allowed = (failAfter - written).coerceAtLeast(0).coerceAtMost(len)
            out.write(b, off, allowed)
            written += allowed
            if (allowed < len) throw IOException("simulated crash after $written bytes")
        }
    }
}
