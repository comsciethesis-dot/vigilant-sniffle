package com.vedit.feature.media

import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.data.OpenResult
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSession
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.db.VeditDatabase
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.ProjectSettings
import com.vedit.core.project.BackupManager
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.SessionMarkers
import com.vedit.core.project.VeditArchive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Acceptance criteria 10 and 11 on a real device stack: duplicate detection, missing-media detection
 * on project open, relink to the same file (restored) and to a different file (mismatch reported).
 */
@RunWith(AndroidJUnit4::class)
class MediaLibraryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var media: File
    private lateinit var db: VeditDatabase
    private lateinit var store: ProjectStore
    private lateinit var repo: ProjectRepository
    private lateinit var manager: ProjectSessionManager
    private lateinit var library: MediaLibrary

    @Before fun setUp() {
        root = File(context.cacheDir, "lib-${UUID.randomUUID()}").apply { mkdirs() }
        media = File(context.cacheDir, "media-${UUID.randomUUID()}").apply { mkdirs() }
        store = ProjectStore(File(root, "app"))
        db = Room.inMemoryDatabaseBuilder(context, VeditDatabase::class.java).build()
        repo = ProjectRepository(store, BackupManager(store), VeditArchive(store), db.projectDao(), Dispatchers.IO)
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") })
        manager = ProjectSessionManager(repo, settings, SessionMarkers(File(root, "app")), CoroutineScope(SupervisorJob() + Dispatchers.Default))
        // Plain file URIs cannot hold persistable grants; everything else is the production code path.
        library = MediaLibrary(context, repo, Dispatchers.IO, persistReadAccess = { _, _ -> })
    }

    @After fun tearDown() {
        runBlocking { manager.close() }
        db.close()
        root.deleteRecursively()
        media.deleteRecursively()
    }

    private suspend fun open(id: String): ProjectSession = (manager.open(id) as OpenResult.Opened).session
    private suspend fun import(s: ProjectSession, f: File) = library.import(s, listOf(Uri.fromFile(f)), null) { _, _, _ -> }

    @Test fun duplicatesAreDetected() = runBlocking {
        val p = repo.create("Dupes", ProjectSettings.DEFAULT, null)
        val s = open(p.id)
        val a = File(media, "a.wav").also { wav(it, 1_000) }
        assertEquals(1, import(s, a).added.size)
        // Same file picked again.
        import(s, a).let { assertEquals(0, it.added.size); assertEquals(1, it.duplicates.size) }
        // A byte-identical copy at another path is the same media.
        val copy = File(media, "copy-of-a.wav").also { a.copyTo(it) }
        import(s, copy).let {
            assertEquals(0, it.added.size)
            assertEquals("a.wav", it.duplicates.single().existingName)
        }
        // A different file is not a duplicate.
        assertEquals(1, import(s, File(media, "b.wav").also { wav(it, 1_200) }).added.size)
        // Unsupported files get a specific reason.
        val gif = File(media, "anim.gif").apply { writeBytes("GIF89a".toByteArray() + ByteArray(64)) }
        assertTrue(import(s, gif).failures.single().reason.startsWith("GIF files are not supported"))
        assertEquals(2, s.manifest.value.media.size)
    }

    @Test fun missingMediaIsFlaggedOnOpenAndRelinkChecksFingerprint() = runBlocking {
        val p = repo.create("Relink", ProjectSettings.DEFAULT, null)
        var s = open(p.id)
        val original = File(media, "clip.wav").also { wav(it, 1_000) }
        val originalBytes = original.readBytes()
        assertEquals(1, import(s, original).added.size)
        val item = s.manifest.value.media.single()
        assertTrue(library.findMissing(s.manifest.value.media).isEmpty())
        assertArrayEquals("import must not modify the file", originalBytes, original.readBytes())

        // The file disappears; reopening the project flags it.
        assertTrue(s.flush())
        manager.close()
        original.delete()
        s = open(p.id)
        val missing = library.findMissing(s.manifest.value.media)
        assertEquals(setOf(item.id), missing.keys)

        // Relinking to a different file reports the differences.
        val different = File(media, "other.wav").also { wav(it, 1_500) }
        val mismatch = library.checkRelink(item, Uri.fromFile(different))
        assertTrue("got $mismatch", mismatch is RelinkCheck.Mismatch)
        val diffs = (mismatch as RelinkCheck.Mismatch).differences
        assertTrue(diffs.any { it.startsWith("Size differs") })
        assertTrue(diffs.any { it.startsWith("Duration differs") })

        // Relinking to the same content (found elsewhere) matches and restores the item.
        val moved = File(media, "moved/clip.wav").also { it.parentFile!!.mkdirs(); wav(it, 1_000) }
        val match = library.checkRelink(item, Uri.fromFile(moved))
        assertTrue("got $match", match is RelinkCheck.Match)
        assertTrue(library.applyRelink(s, item, Uri.fromFile(moved), (match as RelinkCheck.Match).probe).isSuccess)
        assertTrue(library.findMissing(s.manifest.value.media).isEmpty())

        // The relink is saved to the manifest on disk.
        assertTrue(s.flush())
        manager.close()
        assertEquals(Uri.fromFile(moved).toString(), store.loadOrThrow(p.id).media.single().uri)
        assertEquals(item.id, store.loadOrThrow(p.id).media.single().id)
    }

    /** Deterministic 16-bit stereo 48 kHz WAV, so equal durations give byte-identical files. */
    /** MED-16: picked files are copied into the project's media folder; the originals are unchanged. */
    @Test fun mediaIsCopiedIntoTheProjectAndTheOriginalIsUntouched() = runBlocking {
        val p = repo.create("Copies", ProjectSettings.DEFAULT, null)
        val s = open(p.id)
        val a = File(media, "a.wav").also { wav(it, 1_000) }
        val original = a.readBytes()
        val modified = a.lastModified()
        import(s, a)
        var last = 0.0
        val copied = library.copyIntoProject(s, emptySet(), { _, _, f, _ -> last = f }) { false }.getOrThrow()
        assertEquals(1, copied)
        assertEquals(1.0, last, 1e-9)
        val item = s.manifest.value.media.single()
        val copy = File(Uri.parse(item.uri).path!!)
        assertEquals(repo.mediaDir(p.id), copy.parentFile)
        assertArrayEquals(original, copy.readBytes())
        assertArrayEquals(original, a.readBytes())
        assertEquals(modified, a.lastModified())
        assertTrue(repo.mediaDir(p.id).listFiles()!!.none { it.name.endsWith(".part") })
        // Copies are not copied again, and readability still holds after the original is gone.
        assertEquals(0, library.copyIntoProject(s, emptySet(), { _, _, _, _ -> }) { false }.getOrThrow())
        a.delete()
        assertTrue(library.findMissing(s.manifest.value.media).isEmpty())
        // A duplicate project gets its own copy.
        assertTrue(s.flush())
        val dup = repo.duplicate(p.id, "Copies 2")
        val dupUri = dup.media.single().uri
        assertTrue(dupUri, dupUri.contains(dup.id) && File(Uri.parse(dupUri).path!!).isFile)
    }

    /** MED-16: a cancelled copy leaves no partial file and the item keeps pointing at the picked file. */
    @Test fun aCancelledCopyLeavesNothing() = runBlocking {
        val p = repo.create("Cancel copy", ProjectSettings.DEFAULT, null)
        val s = open(p.id)
        val a = File(media, "long.wav").also { wav(it, 30_000) }
        import(s, a)
        val before = s.manifest.value.media.single().uri
        var calls = 0
        assertEquals(0, library.copyIntoProject(s, emptySet(), { _, _, _, _ -> calls++ }) { calls > 0 }.getOrThrow())
        assertEquals(before, s.manifest.value.media.single().uri)
        assertTrue(repo.mediaDir(p.id).listFiles().orEmpty().isEmpty())
    }

    private fun wav(file: File, durationMs: Int) {
        val frames = 48_000L * durationMs / 1000
        val dataBytes = (frames * 4).toInt()
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(48_000).putInt(192_000).putShort(4).putShort(16)
        buf.put("data".toByteArray()).putInt(dataBytes)
        for (i in 0 until frames) {
            val v = (Math.sin(2 * Math.PI * 330 * i / 48_000) * 2000).toInt().toShort()
            buf.putShort(v).putShort(v)
        }
        file.writeBytes(buf.array())
    }
}
