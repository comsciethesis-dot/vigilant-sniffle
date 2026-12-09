package com.vedit.core.project

import com.vedit.core.model.VLog
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Failure reading a `.vedit` file; [message] is shown to the owner. */
class VeditArchiveException(message: String, cause: Throwable? = null) : IOException(message, cause)

data class VeditImportResult(
    val manifest: ProjectManifest,
    /** True if a project with the same id already existed, so the import got a new id and name. */
    val importedAsCopy: Boolean,
)

/**
 * `.vedit` archives (PRJ-16): a zip of `project.json` plus thumbnails, and the voiceovers recorded in the app
 * (AUD-07, owner decision 2026-12-09). Never contains imported media.
 * Export writes the manifest bytes unchanged, and import of an archive whose id is free writes
 * them back unchanged, so export → delete → import reproduces the manifest exactly.
 */
class VeditArchive(private val store: ProjectStore) {

    fun export(id: String, out: OutputStream) {
        val manifestBytes = store.readManifestBytes(id)
        store.codec.decode(manifestBytes)
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(FORMAT_ENTRY))
            zip.write("$FORMAT_HEADER\n".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(ProjectStore.MANIFEST))
            zip.write(manifestBytes)
            zip.closeEntry()
            store.thumbsDir(id).listFiles()
                ?.filter { it.isFile && !AtomicFileWriter.isTempFile(it) }
                ?.sortedBy { it.name }
                ?.forEach { thumb ->
                    zip.putNextEntry(ZipEntry("${ProjectStore.THUMBS}/${thumb.name}"))
                    thumb.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            store.recordingsDir(id).listFiles()
                ?.filter { it.isFile && !AtomicFileWriter.isTempFile(it) }
                ?.sortedBy { it.name }
                ?.forEach { rec ->
                    zip.putNextEntry(ZipEntry("${ProjectStore.RECORDINGS}/${rec.name}"))
                    rec.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
        VLog.i(TAG, "Exported project $id")
    }

    fun import(input: InputStream): VeditImportResult {
        var manifestBytes: ByteArray? = null
        var sawHeader = false
        val thumbs = LinkedHashMap<String, ByteArray>()
        var total = 0L
        // Recordings can be large: they are streamed to files, not held in memory.
        val recordings = File(store.projectsDir, ".staging-import-${System.nanoTime()}")
        try {
            ZipInputStream(input).use { zip ->
                var entries = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++entries > MAX_ENTRIES) throw VeditArchiveException("The file has too many entries to be a VEDIT project.")
                    val name = entry.name
                    if (entry.isDirectory) continue
                    if (name.contains("..") || name.startsWith("/") || name.contains('\\')) {
                        throw VeditArchiveException("The file contains an unsafe path ($name) and was not imported.")
                    }
                    when {
                        name == FORMAT_ENTRY -> {
                            val header = readLimited(zip, 1024).toString(Charsets.UTF_8).trim()
                            if (header != FORMAT_HEADER) {
                                throw VeditArchiveException("Unsupported .vedit format \"$header\". This app reads \"$FORMAT_HEADER\".")
                            }
                            sawHeader = true
                        }
                        name == ProjectStore.MANIFEST -> manifestBytes = readLimited(zip, MAX_MANIFEST_BYTES)
                        name.startsWith("${ProjectStore.THUMBS}/") && name.count { it == '/' } == 1 -> {
                            val bytes = readLimited(zip, MAX_THUMB_BYTES)
                            total += bytes.size
                            if (total > MAX_TOTAL_BYTES) throw VeditArchiveException("The file is too large to be a VEDIT project.")
                            thumbs[name.substringAfter('/')] = bytes
                        }
                        name.startsWith("${ProjectStore.RECORDINGS}/") && name.count { it == '/' } == 1 -> {
                            recordings.mkdirs()
                            copyLimited(zip, File(recordings, name.substringAfter('/')), MAX_RECORDING_BYTES)
                        }
                        else -> VLog.w(TAG, "Ignoring unknown entry $name")
                    }
                }
            }
        } catch (e: VeditArchiveException) {
            recordings.deleteRecursively()
            throw e
        } catch (e: IOException) {
            recordings.deleteRecursively()
            throw VeditArchiveException("The file is not a readable .vedit archive (${e.message}).", e)
        }
        try {
            return install(manifestBytes, sawHeader, thumbs, recordings)
        } finally {
            recordings.deleteRecursively()
        }
    }

    private fun install(manifestBytes: ByteArray?, sawHeader: Boolean, thumbs: Map<String, ByteArray>, recordings: File): VeditImportResult {
        if (!sawHeader) throw VeditArchiveException("This is not a VEDIT Studio project file (format marker missing).")
        val original = manifestBytes ?: throw VeditArchiveException("The .vedit file has no project.json.")
        val decoded = store.codec.decode(original) // refuses newer formats, upgrades older ones
        val wasMigrated = isOlderFormat(original)
        val conflict = try {
            store.exists(decoded.id)
        } catch (e: IllegalArgumentException) {
            throw VeditArchiveException("The project inside the file has an invalid id.", e)
        }
        val renamed = if (conflict) {
            decoded.copy(id = store.newProjectId(), name = ProjectStore.cleanName("${decoded.name} (imported)"))
        } else {
            decoded
        }
        // Recordings point into this phone's copy of the project folder.
        val manifest = Recordings.relocate(renamed, store.recordingsDir(renamed.id))
        val bytes = if (conflict || wasMigrated || manifest != renamed) store.codec.encodeBytes(manifest) else original
        store.installNew(manifest.id, bytes) { staging ->
            val dir = File(staging, ProjectStore.THUMBS).apply { mkdirs() }
            thumbs.forEach { (name, data) -> File(dir, name).writeBytes(data) }
            if (recordings.isDirectory) {
                java.nio.file.Files.move(recordings.toPath(), File(staging, ProjectStore.RECORDINGS).toPath())
            }
        }
        VLog.i(TAG, "Imported project ${manifest.id} (copy=$conflict)")
        return VeditImportResult(manifest, conflict)
    }

    private fun isOlderFormat(bytes: ByteArray): Boolean = try {
        val root = ManifestCodec.json.parseToJsonElement(bytes.toString(Charsets.UTF_8))
        val version = ((root as? JsonObject)?.get("schemaVersion") as? JsonPrimitive)?.intOrNull
        version != null && version < ManifestCodec.CURRENT_SCHEMA_VERSION
    } catch (_: Exception) {
        false
    }

    private fun copyLimited(input: InputStream, target: File, limit: Long) {
        var written = 0L
        val buf = ByteArray(64 * 1024)
        target.outputStream().use { out ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                written += n
                if (written > limit) throw VeditArchiveException("A recording in the file is larger than allowed ($limit bytes).")
                out.write(buf, 0, n)
            }
            out.fd.sync()
        }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > limit) throw VeditArchiveException("An entry in the file is larger than allowed ($limit bytes).")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        private const val TAG = "VeditArchive"
        const val FORMAT_ENTRY = "vedit-format.txt"
        const val FORMAT_HEADER = "vedit-archive/1"
        const val EXTENSION = "vedit"
        const val MIME_TYPE = "application/zip"
        private const val MAX_ENTRIES = 20_000
        private const val MAX_MANIFEST_BYTES = 32 * 1024 * 1024
        private const val MAX_THUMB_BYTES = 8 * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 512L * 1024 * 1024
        /** A WAV holds at most 4 GiB. */
        private const val MAX_RECORDING_BYTES = 0xFFFF_FFFFL + 44
    }
}
