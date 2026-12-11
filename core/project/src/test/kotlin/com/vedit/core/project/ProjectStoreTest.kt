package com.vedit.core.project

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream

class ProjectStoreTest {
    private val env = TestEnv()

    @Test fun createRenameDuplicateDeleteSurviveProcessDeath() {
        val store = env.store()
        val a = store.create("  My   film ", sampleSettings, folder = "Travel")
        assertEquals("My film", a.name)
        store.addMedia(a.id, sampleMedia(1), sampleMedia(2))
        store.thumbsDir(a.id).mkdirs()
        File(store.thumbsDir(a.id), "m1.jpg").writeBytes(byteArrayOf(1, 2, 3))

        env.now += 1000
        store.rename(a.id, "Renamed")
        val dup = store.duplicate(a.id, "Renamed (copy)")
        assertNotEquals(a.id, dup.id)
        val b = store.create("To delete", sampleSettings)
        store.delete(b.id)

        // Simulated process death: a brand-new store instance reading the same directory.
        val reopened = env.store()
        assertEquals(listOf(a.id, dup.id).sorted(), reopened.listIds())
        val ra = reopened.loadOrThrow(a.id)
        assertEquals("Renamed", ra.name)
        assertEquals("Travel", ra.folder)
        assertEquals(2, ra.media.size)
        val rd = reopened.loadOrThrow(dup.id)
        assertEquals("Renamed (copy)", rd.name)
        assertEquals(ra.media, rd.media)
        assertNull(rd.lastOpenedAtMs)
        assertArrayEquals(byteArrayOf(1, 2, 3), File(reopened.thumbsDir(dup.id), "m1.jpg").readBytes())
        assertFalse(File(reopened.projectsDir, b.id).exists())
        assertTrue(reopened.backupFilesNewestFirst(dup.id).isEmpty())
    }

    @Test fun deleteNeverTouchesMediaFiles() {
        val media = File(env.root, "outside/clip.mp4").apply { parentFile.mkdirs(); writeText("video") }
        val store = env.store()
        val p = store.create("P", sampleSettings)
        store.save(store.loadOrThrow(p.id).copy(media = listOf(sampleMedia(1).copy(uri = media.toURI().toString()))))
        store.delete(p.id)
        assertTrue(media.exists())
        assertEquals("video", media.readText())
    }

    @Test fun crashMidWriteKeepsLastGoodVersion() {
        val store = env.store()
        val p = store.create("Good", sampleSettings)
        val good = store.save(store.loadOrThrow(p.id).copy(name = "Last good"))
        val goodBytes = store.readManifestBytes(p.id)

        // A writer whose stream dies half-way through, like a process killed mid-write.
        val crashing = AtomicFileWriter(streamWrapper = { out -> DyingStream(out, failAfter = 40) })
        val crashingStore = ProjectStore(env.root, ManifestCodec(), crashing, env.clock, env.ids)
        try {
            crashingStore.save(good.copy(name = "Never written", media = listOf(sampleMedia(9))))
            fail("expected simulated crash")
        } catch (_: IOException) {
        }
        assertArrayEquals(goodBytes, store.readManifestBytes(p.id))

        // Also a crash after the temp file is complete but before the rename.
        val diesBeforeRename = AtomicFileWriter(beforeRename = { throw IOException("killed before rename") })
        try {
            ProjectStore(env.root, ManifestCodec(), diesBeforeRename, env.clock, env.ids).save(good.copy(name = "Nope"))
            fail()
        } catch (_: IOException) {
        }

        // A real crash also leaves a partial temp file behind; plant one and reopen.
        val partial = File(store.projectDir(p.id), "project.json${AtomicFileWriter.TEMP_MARKER}dead")
        partial.writeText("{\"schemaVersion\": 1, \"id\": \"${p.id}\", \"na")
        val loaded = env.store().load(p.id) as LoadResult.Loaded
        assertEquals("Last good", loaded.manifest.name)
        assertNull(loaded.recoveredFromBackup)
        assertFalse(partial.exists())
    }

    @Test fun damagedManifestRecoversFromNewestValidBackup() {
        val store = env.store()
        val backups = env.backups(store)
        val p = store.create("V1", sampleSettings)
        backups.backupNow(p.id, keep = 5)
        env.now += 1000
        store.rename(p.id, "V2")
        val v2Bytes = store.readManifestBytes(p.id)
        backups.backupNow(p.id, keep = 5)
        store.manifestFile(p.id).writeText("garbage{")

        val result = env.store().load(p.id) as LoadResult.Loaded
        assertEquals("V2", result.manifest.name)
        assertTrue(result.recoveredFromBackup!!.startsWith("backup-"))
        assertArrayEquals(v2Bytes, store.readManifestBytes(p.id))
        assertTrue(store.projectDir(p.id).list()!!.any { it.contains(ProjectStore.DAMAGED_MARKER) })
    }

    @Test fun damagedWithoutBackupFailsWithReason() {
        val store = env.store()
        val p = store.create("X", sampleSettings)
        store.manifestFile(p.id).writeText("")
        val r = store.load(p.id) as LoadResult.Failed
        assertTrue(r.message.contains("empty"))
        assertTrue(r.message.contains("No valid backup"))
    }

    @Test fun newerManifestIsRefusedAndLeftUntouched() {
        val store = env.store()
        val p = store.create("Future", sampleSettings)
        val newer = store.readManifestBytes(p.id).toString(Charsets.UTF_8).replace("\"schemaVersion\": 12", "\"schemaVersion\": 13")
        store.manifestFile(p.id).writeText(newer)
        val r = store.load(p.id) as LoadResult.Failed
        assertTrue(r.error is ManifestException.NewerVersion)
        assertTrue(r.message.contains("newer version"))
        assertEquals(newer, store.manifestFile(p.id).readText())
    }

    @Test fun interruptedCreateLeavesNoHalfProject() {
        val store = env.store()
        File(store.projectsDir, ".staging-zzz").mkdirs()
        File(store.projectsDir, ".trash-yyy-1").mkdirs()
        val reopened = env.store()
        assertTrue(reopened.listIds().isEmpty())
        assertTrue(reopened.projectsDir.list()!!.isEmpty())
    }

    @Test fun rejectsPathTraversalIds() {
        val store = env.store()
        try {
            store.projectDir("../evil")
            fail()
        } catch (_: IllegalArgumentException) {
        }
    }

    private class DyingStream(out: OutputStream, private val failAfter: Int) : FilterOutputStream(out) {
        private var written = 0
        override fun write(b: ByteArray, off: Int, len: Int) {
            val allowed = (failAfter - written).coerceAtLeast(0).coerceAtMost(len)
            out.write(b, off, allowed)
            written += allowed
            if (allowed < len) throw IOException("simulated crash after $written bytes")
        }
    }
}
