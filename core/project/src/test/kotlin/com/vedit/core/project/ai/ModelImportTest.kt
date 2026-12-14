package com.vedit.core.project.ai

import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.model.ai.ModelRoles
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** AI-01: importing archives and loose files, what is kept, checksums, failures and Cancel leave nothing behind. */
class ModelImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun tarBz2(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(bytes)).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            for ((name, data) in entries) {
                val e = TarArchiveEntry(name)
                e.size = data.size.toLong()
                tar.putArchiveEntry(e)
                tar.write(data)
                tar.closeArchiveEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun zip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z -> for ((n, d) in entries) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } }
        return bytes.toByteArray()
    }

    private fun source(name: String, data: ByteArray) = ModelImport.Source(name, data.size.toLong()) { ByteArrayInputStream(data) }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun data(tag: String, n: Int = 3000) = ByteArray(n) { (it * 31 + tag.hashCode()).toByte() }

    private val whisper = "sherpa-onnx-whisper-tiny.en/"
    private val whisperEntries = listOf(
        "${whisper}tiny.en-encoder.int8.onnx" to data("enc8"),
        "${whisper}tiny.en-encoder.onnx" to data("enc", 9000),
        "${whisper}tiny.en-decoder.int8.onnx" to data("dec8"),
        "${whisper}tiny.en-decoder.onnx" to data("dec", 9000),
        "${whisper}tiny.en-tokens.txt" to "a 0\nb 1\n".toByteArray(),
        "${whisper}test_wavs/0.wav" to data("wav", 20000),
        "${whisper}README.md" to "hi".toByteArray(),
    )

    @Test
    fun tarBz2ArchiveKeepsOnlyTheModelFilesWithTheirChecksums() {
        val store = ModelStore(tmp.newFolder("models"))
        val progress = mutableListOf<Float>()
        val r = ModelImport(store, clock = { 42L }).run(listOf(source("sherpa-onnx-whisper-tiny.en.tar.bz2", tarBz2(whisperEntries))), ModelPrecision.SMALLER) { f, _ -> progress += f }
        val m = r.manifest
        assertEquals(AiTask.SPEECH_TO_TEXT, m.task)
        assertEquals("whisper", m.architecture)
        assertEquals("whisper-tiny.en", m.name)
        assertEquals(42L, m.importedAtMs)
        // The archive's top folder is dropped from the paths.
        assertEquals("tiny.en-encoder.int8.onnx", m.file(ModelRoles.ENCODER)!!.path)
        assertEquals(sha(whisperEntries[0].second), m.file(ModelRoles.ENCODER)!!.sha256)
        assertEquals(3, m.files.size)
        assertEquals(4, r.leftOut)
        // Only the kept files and the manifest are on disk, and nothing else is left in the models folder.
        val dir = store.dir(m.id)
        assertEquals(setOf("tiny.en-encoder.int8.onnx", "tiny.en-decoder.int8.onnx", "tiny.en-tokens.txt", ModelStore.MANIFEST), dir.list()!!.toSet())
        assertEquals(listOf(m.id), store.root.list()!!.toList())
        assertEquals(m, store.read(m.id))
        assertTrue(store.fileProblems(m).isEmpty())
        assertTrue(store.verify(m).isEmpty())
        assertTrue(progress.isNotEmpty() && progress.all { it <= 1f })
    }

    @Test
    fun theSameModelTwiceIsRefused() {
        val store = ModelStore(tmp.newFolder("models"))
        val archive = tarBz2(whisperEntries)
        ModelImport(store).run(listOf(source("sherpa-onnx-whisper-tiny.en.tar.bz2", archive)), ModelPrecision.SMALLER)
        try {
            ModelImport(store).run(listOf(source("copy.tar.bz2", archive)), ModelPrecision.SMALLER)
            fail("imported twice")
        } catch (e: ModelImportException) {
            assertTrue(e.message!!.contains("already imported"))
        }
        assertEquals(1, store.list().size)
        assertEquals(1, store.root.list()!!.size)
    }

    @Test
    fun looseFilesAndZipArchivesImportToo() {
        val store = ModelStore(tmp.newFolder("models"))
        val vad = ModelImport(store).run(listOf(source("silero_vad.onnx", data("vad"))), ModelPrecision.SMALLER).manifest
        assertEquals(AiTask.VOICE_ACTIVITY, vad.task)
        assertEquals("silero_vad.onnx", vad.file(ModelRoles.MODEL)!!.path)

        val kokoro = listOf("kokoro-en-v0_19/model.onnx" to data("k"), "kokoro-en-v0_19/voices.bin" to data("v"), "kokoro-en-v0_19/tokens.txt" to data("t", 10))
        val tts = ModelImport(store).run(listOf(source("kokoro-en-v0_19.zip", zip(kokoro))), ModelPrecision.SMALLER).manifest
        assertEquals(AiTask.TEXT_TO_SPEECH, tts.task)
        assertEquals("kokoro", tts.architecture)

        // Several loose files picked together.
        val parts = listOf("p/model.int8.onnx" to data("m"), "p/tokens.txt" to data("t", 20))
        val pf = ModelImport(store).run(parts.map { (n, d) -> source(n.substringAfter('/'), d) } + source("sherpa-onnx-paraformer-en.txt.orig", ByteArray(0)), ModelPrecision.SMALLER).manifest
        assertEquals(AiTask.SPEECH_TO_TEXT, pf.task)
        assertEquals(3, store.list().size)
    }

    @Test
    fun anUnknownModelFailsWithTheReasonAndLeavesNothing() {
        val store = ModelStore(tmp.newFolder("models"))
        try {
            ModelImport(store).run(listOf(source("stuff.tar.bz2", tarBz2(listOf("stuff/a.onnx" to data("a"), "stuff/b.onnx" to data("b"))))), ModelPrecision.SMALLER)
            fail("imported")
        } catch (e: ModelImportException) {
            assertTrue(e.message!!.contains("a.onnx"))
        }
        assertEquals(0, store.root.list()!!.size)
    }

    @Test
    fun cancelLeavesNothing() {
        val store = ModelStore(tmp.newFolder("models"))
        var calls = 0
        try {
            ModelImport(store).run(listOf(source("sherpa-onnx-whisper-tiny.en.tar.bz2", tarBz2(whisperEntries))), ModelPrecision.SMALLER, cancelled = { ++calls > 3 })
            fail("not cancelled")
        } catch (_: ModelJobCancelled) {
        }
        assertEquals(0, store.root.list()!!.size)
    }

    @Test
    fun entriesOutsideTheFolderAreSkipped() {
        val store = ModelStore(tmp.newFolder("models"))
        val m = ModelImport(store).run(listOf(source("silero.tar.bz2", tarBz2(listOf("../../evil.onnx" to data("e"), "x/silero_vad.onnx" to data("v"))))), ModelPrecision.SMALLER).manifest
        assertEquals(listOf("silero_vad.onnx"), m.files.map { it.path })
        assertFalse(File(tmp.root, "evil.onnx").exists())
        assertNull(ModelImport.safePath("../a"))
        assertEquals("a/b", ModelImport.safePath("./a//b"))
    }

    @Test
    fun notEnoughSpaceIsRefusedBeforeWriting() {
        val store = ModelStore(tmp.newFolder("models"))
        try {
            ModelImport(store, freeBytes = { 10L }).run(listOf(source("silero_vad.onnx", data("vad"))), ModelPrecision.SMALLER)
            fail("imported")
        } catch (e: ModelImportException) {
            assertTrue(e.message!!.contains("free space"))
        }
        assertEquals(0, store.root.list()!!.size)
    }

    @Test
    fun storeRenamesRemovesVerifiesAndCleansLeftovers() {
        val store = ModelStore(tmp.newFolder("models"))
        val m = ModelImport(store).run(listOf(source("silero_vad.onnx", data("vad"))), ModelPrecision.SMALLER).manifest
        assertEquals("Voice", store.update(m.id) { it.copy(name = "Voice") }!!.name)
        // A changed file is caught by size and by checksum.
        val f = store.file(m, "silero_vad.onnx")
        f.writeBytes(data("other", f.length().toInt()))
        assertTrue(store.fileProblems(m).isEmpty())
        assertTrue(store.verify(m).single().contains("checksum"))
        f.writeBytes(ByteArray(5))
        assertTrue(store.fileProblems(m).single().contains("changed size"))
        // Leftovers of an interrupted import go; models stay.
        File(store.root, "${ModelStore.STAGING}x").mkdirs()
        File(store.root, "${ModelStore.INCOMING}y/a.onnx").apply { parentFile.mkdirs(); writeText("a") }
        store.cleanLeftovers()
        assertEquals(listOf(m.id), store.root.list()!!.toList())
        assertTrue(store.remove(m.id))
        assertNotNull(store.root.list())
        assertEquals(0, store.root.list()!!.size)
        assertFalse(store.remove(m.id))
    }

    /** FX-16: a Pose Landmarker bundle is a zip, but it is kept whole (MediaPipe reads the bundle), with its checksum. */
    @Test
    fun aPoseBundleIsKeptWholeNotUnpacked() {
        val store = ModelStore(tmp.newFolder("models"))
        val bundle = zip(listOf("pose_detector.tflite" to data("det"), "pose_landmarks_detector.tflite" to data("lmk", 9000)))
        val m = ModelImport(store, clock = { 7L }).run(listOf(source("pose_landmarker_heavy.task", bundle)), ModelPrecision.SMALLER) { _, _ -> }.manifest
        assertEquals(AiTask.POSE_LANDMARKS, m.task)
        assertEquals("pose_heavy", m.architecture)
        assertEquals(listOf("pose_landmarker_heavy.task"), m.files.map { it.path })
        assertEquals(sha(bundle), m.files.single().sha256)
        assertEquals(bundle.size.toLong(), m.files.single().bytes)
    }

    /** MediaPipe's own `.task` files start with two zero bytes before the first entry (Android's ZipFile refuses them). */
    @Test
    fun aPoseBundleWithBytesBeforeItsFirstEntryIsFound() {
        val store = ModelStore(tmp.newFolder("models"))
        val bundle = byteArrayOf(0, 0) + zip(listOf("pose_detector.tflite" to data("det"), "pose_landmarks_detector.tflite" to data("lmk", 9000)))
        val m = ModelImport(store, clock = { 7L }).run(listOf(source("pose_landmarker_lite.task", bundle)), ModelPrecision.SMALLER) { _, _ -> }.manifest
        assertEquals(AiTask.POSE_LANDMARKS, m.task)
        assertEquals("pose_lite", m.architecture)
        assertEquals(sha(bundle), m.files.single().sha256)
    }
}
