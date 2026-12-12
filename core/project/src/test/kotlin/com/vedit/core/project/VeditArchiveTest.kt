package com.vedit.core.project

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VeditArchiveTest {
    private val env = TestEnv()
    private val store = env.store()
    private val archive = VeditArchive(store)

    private fun exportBytes(id: String) = ByteArrayOutputStream().also { archive.export(id, it) }.toByteArray()

    @Test fun exportDeleteImportReproducesManifestExactly() {
        val p = store.create("Holiday", sampleSettings, folder = "2026")
        store.addMedia(p.id, sampleMedia(1), sampleMedia(2))
        store.thumbsDir(p.id).mkdirs()
        File(store.thumbsDir(p.id), "m1.jpg").writeBytes(byteArrayOf(9, 8, 7))
        val original = store.readManifestBytes(p.id)

        val zip = exportBytes(p.id)
        store.delete(p.id)
        assertFalse(store.exists(p.id))

        val result = archive.import(ByteArrayInputStream(zip))
        assertFalse(result.importedAsCopy)
        assertEquals(p.id, result.manifest.id)
        assertArrayEquals(original, store.readManifestBytes(p.id))
        assertArrayEquals(byteArrayOf(9, 8, 7), File(store.thumbsDir(p.id), "m1.jpg").readBytes())
    }

    @Test fun importingExistingProjectCreatesCopy() {
        val p = store.create("Twice", sampleSettings)
        val r = archive.import(ByteArrayInputStream(exportBytes(p.id)))
        assertTrue(r.importedAsCopy)
        assertNotEquals(p.id, r.manifest.id)
        assertEquals("Twice (imported)", store.loadOrThrow(r.manifest.id).name)
        assertEquals("Twice", store.loadOrThrow(p.id).name)
    }

    @Test fun newerManifestInArchiveIsRefused() {
        val p = store.create("Future", sampleSettings)
        val manifest = store.readManifestBytes(p.id).toString(Charsets.UTF_8).replace("\"schemaVersion\": 13", "\"schemaVersion\": 14")
        store.delete(p.id)
        val zip = zipOf(VeditArchive.FORMAT_ENTRY to "${VeditArchive.FORMAT_HEADER}\n", "project.json" to manifest)
        try {
            archive.import(ByteArrayInputStream(zip))
            fail()
        } catch (e: ManifestException.NewerVersion) {
            assertEquals(14, e.found)
        }
        assertTrue(store.listIds().isEmpty())
    }

    @Test fun pathTraversalIsRefused() {
        val zip = zipOf(VeditArchive.FORMAT_ENTRY to VeditArchive.FORMAT_HEADER, "thumbs/../../evil" to "x")
        try {
            archive.import(ByteArrayInputStream(zip))
            fail()
        } catch (e: VeditArchiveException) {
            assertTrue(e.message!!.contains("unsafe path"))
        }
    }

    @Test fun nonVeditFilesAreRefused() {
        try {
            archive.import(ByteArrayInputStream("not a zip at all".toByteArray()))
            fail()
        } catch (e: VeditArchiveException) {
            assertTrue(e.message!!.contains("not a VEDIT Studio project"))
        }
        try {
            archive.import(ByteArrayInputStream(zipOf("project.json" to "{}")))
            fail()
        } catch (e: VeditArchiveException) {
            assertTrue(e.message!!.contains("format marker"))
        }
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            entries.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() }
        }
        return out.toByteArray()
    }
}
