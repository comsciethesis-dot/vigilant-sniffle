package com.vedit.core.project

import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** AUD-07: voiceovers recorded in the app are project files: in `.vedit` files and duplicates, found again on any phone. */
class RecordingsArchiveTest {
    private val env = TestEnv()
    private val store = env.store()
    private val archive = VeditArchive(store)

    private fun voiceover(projectId: String, name: String, bytes: ByteArray): MediaItem {
        val file = File(store.recordingsDir(projectId).apply { mkdirs() }, name).apply { writeBytes(bytes) }
        return sampleMedia(9).copy(id = "rec-$name", uri = "file://" + file.absolutePath, displayName = name, type = MediaType.AUDIO)
    }

    @Test fun aVeditFileCarriesRecordingsAndAnImportPointsAtItsOwnCopies() {
        val p = store.create("Voice", sampleSettings)
        val wav = ByteArray(300_000) { (it * 7).toByte() }
        store.addMedia(p.id, sampleMedia(1), voiceover(p.id, "voiceover-1.wav", wav))
        val zip = ByteArrayOutputStream().also { archive.export(p.id, it) }.toByteArray()

        // Imported next to the original, the copy gets a new id, its own recordings folder and URIs into it.
        val copy = archive.import(ByteArrayInputStream(zip)).manifest
        assertNotEquals(p.id, copy.id)
        val rec = copy.media.single { it.id == "rec-voiceover-1.wav" }
        assertEquals("file://" + File(store.recordingsDir(copy.id), "voiceover-1.wav").absolutePath, rec.uri)
        assertArrayEquals(wav, File(store.recordingsDir(copy.id), "voiceover-1.wav").readBytes())
        assertEquals("imported media is untouched", sampleMedia(1).uri, copy.media.single { it.id == "m1" }.uri)
        assertEquals(copy, store.loadOrThrow(copy.id))
        assertFalse("no staging left", store.projectsDir.listFiles()!!.any { it.name.startsWith(".staging") })

        // Deleted and imported again under its own id: exactly as before, recording included.
        val original = store.readManifestBytes(p.id)
        store.delete(p.id)
        archive.import(ByteArrayInputStream(zip))
        assertArrayEquals(original, store.readManifestBytes(p.id))
        assertArrayEquals(wav, File(store.recordingsDir(p.id), "voiceover-1.wav").readBytes())
    }

    @Test fun aDuplicateCopiesRecordingsAndPointsAtTheCopies() {
        val p = store.create("Voice", sampleSettings)
        store.addMedia(p.id, voiceover(p.id, "voiceover-2.wav", byteArrayOf(1, 2, 3)))
        val d = store.duplicate(p.id, "Voice copy")
        val rec = store.loadOrThrow(d.id).media.single()
        assertEquals("file://" + File(store.recordingsDir(d.id), "voiceover-2.wav").absolutePath, rec.uri)
        assertArrayEquals(byteArrayOf(1, 2, 3), File(store.recordingsDir(d.id), "voiceover-2.wav").readBytes())
        assertTrue(File(store.recordingsDir(p.id), "voiceover-2.wav").isFile)
    }

    @Test fun relocateOnlyTouchesRecordings() {
        val p = store.create("Moved", sampleSettings)
        val elsewhere = sampleMedia(3).copy(id = "r", uri = "file:///data/user/0/other/files/projects/old-id/recordings/voiceover-3.wav")
        val m = store.addMedia(p.id, sampleMedia(1), elsewhere)
        val moved = Recordings.relocate(m, store.recordingsDir(p.id))
        assertEquals("file://" + File(store.recordingsDir(p.id), "voiceover-3.wav").absolutePath, moved.media.single { it.id == "r" }.uri)
        assertEquals(sampleMedia(1), moved.media.single { it.id == "m1" })
        assertSame("already in place: unchanged", moved, Recordings.relocate(moved, store.recordingsDir(p.id)))
        assertFalse(Recordings.isRecording(sampleMedia(1).uri))
    }
}
