package com.vedit.core.project.ai

import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.project.AtomicFileWriter
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Imported AI models on disk (AI-01): one folder per model under [root], `<id>/model.json` plus the model's own files.
 * A folder counts only once its `model.json` is there; imports are assembled in `.incoming-<id>` and renamed into
 * place, and removal renames a folder to `.trash-<id>` before deleting it, so a crash never leaves a half model listed.
 * Only the AI engine's process writes here; the app's screens read.
 */
class ModelStore(val root: File) {

    /** Every model whose manifest can be read, newest first. A damaged manifest is logged and skipped. */
    fun list(): List<AiModelManifest> = root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty()
        .mapNotNull { dir -> readDir(dir) }
        .sortedByDescending { it.importedAtMs }

    fun read(id: String): AiModelManifest? = readDir(dir(id))

    fun dir(id: String): File {
        require(id.isNotBlank() && !id.contains('/') && !id.startsWith(".")) { "Bad model id" }
        return File(root, id)
    }

    /** The model's file playing [path] (relative to its folder). */
    fun file(m: AiModelManifest, path: String): File = File(dir(m.id), path)

    /** Writes [m]'s manifest atomically into its folder. */
    fun write(m: AiModelManifest) {
        AtomicFileWriter().write(File(dir(m.id), MANIFEST), json.encodeToString(AiModelManifest.serializer(), m).toByteArray(Charsets.UTF_8))
    }

    /** Applies [change] to model [id]'s manifest and writes it; null if the model is gone. */
    @Synchronized
    fun update(id: String, change: (AiModelManifest) -> AiModelManifest): AiModelManifest? {
        val now = read(id) ?: return null
        val next = change(now)
        write(next)
        return next
    }

    /** Each manifest file's size on disk, or null when missing. */
    fun sizesOnDisk(m: AiModelManifest): Map<String, Long?> = m.files.associate { f -> f.path to file(m, f.path).takeIf { it.isFile }?.length() }

    /** Problems with [m]'s files on disk (missing or changed size); empty when all are there. */
    fun fileProblems(m: AiModelManifest): List<String> = ModelChecks.fileProblems(m, sizesOnDisk(m))

    /**
     * Re-hashes every file of [m] (AI-01 "checksum"). Returns the problems: files missing or whose SHA-256 differs
     * from the one recorded at import. [onProgress] gets the share done; [cancelled] stops between blocks.
     */
    fun verify(m: AiModelManifest, cancelled: () -> Boolean = { false }, onProgress: (Float) -> Unit = {}): List<String> {
        val total = m.sizeBytes.coerceAtLeast(1)
        var done = 0L
        val problems = mutableListOf<String>()
        for (f in m.files) {
            val file = file(m, f.path)
            if (!file.isFile) { problems += "${f.path} is missing"; continue }
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(BLOCK)
                while (true) {
                    if (cancelled()) throw ModelJobCancelled()
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    done += n
                    onProgress((done.toDouble() / total).toFloat().coerceAtMost(1f))
                }
            }
            val sha = md.digest().toHex()
            if (sha != f.sha256) problems += "${f.path} doesn't match its checksum: the file changed after it was imported"
        }
        return problems
    }

    /** Bytes used by all models, including leftovers of interrupted imports. */
    fun usageBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Removes model [id] from disk; true if it was there. */
    @Synchronized
    fun remove(id: String): Boolean {
        val dir = dir(id)
        if (!dir.isDirectory) return false
        val trash = File(root, "$TRASH$id")
        Files.move(dir.toPath(), trash.toPath(), StandardCopyOption.ATOMIC_MOVE)
        trash.deleteRecursively()
        return true
    }

    /** Moves an assembled `.incoming` folder into place as model [id] (its manifest must already be inside). */
    @Synchronized
    fun commit(incoming: File, id: String) {
        if (!File(incoming, MANIFEST).isFile) throw IOException("The model's manifest was not written")
        Files.move(incoming.toPath(), dir(id).toPath(), StandardCopyOption.ATOMIC_MOVE)
        AtomicFileWriter.syncDirectory(root)
    }

    /** A new, empty folder for assembling an import. */
    fun newWorkDir(prefix: String, id: String): File = File(root, "$prefix$id").also { it.deleteRecursively(); it.mkdirs() }

    /** Deletes leftovers of imports and removals that were interrupted (by a crash or the process being stopped). */
    fun cleanLeftovers() {
        root.listFiles { f -> f.isDirectory && (f.name.startsWith(STAGING) || f.name.startsWith(INCOMING) || f.name.startsWith(TRASH)) }.orEmpty().forEach {
            VLog.w(TAG, "Removing leftover ${it.name}")
            it.deleteRecursively()
        }
        root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().forEach { AtomicFileWriter.cleanTempFiles(it) }
    }

    private fun readDir(dir: File): AiModelManifest? {
        val file = File(dir, MANIFEST)
        if (!file.isFile) return null
        return try {
            val m = json.decodeFromString(AiModelManifest.serializer(), file.readText())
            if (m.schemaVersion > AiModelManifest.SCHEMA_VERSION) {
                VLog.w(TAG, "Model ${dir.name} was written by a newer version (schema ${m.schemaVersion}); not listed")
                null
            } else if (m.id != dir.name) {
                m.copy(id = dir.name)
            } else m
        } catch (e: Exception) {
            VLog.w(TAG, "Model manifest ${dir.name} can't be read: ${e.message}")
            null
        }
    }

    companion object {
        const val MANIFEST = "model.json"
        const val STAGING = ".staging-"
        const val INCOMING = ".incoming-"
        const val TRASH = ".trash-"
        const val BLOCK = 1 shl 20
        private const val TAG = "ModelStore"
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

        fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}

/** A model job was cancelled by the owner; its partial output has been removed. */
class ModelJobCancelled : Exception("Cancelled")
