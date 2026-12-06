package com.vedit.core.project

import com.vedit.core.model.VLog
import java.io.File
import java.io.IOException

data class BackupInfo(
    val fileName: String,
    val createdAtMs: Long,
    val sizeBytes: Long,
    /** Name of the project inside the backup, or null if the backup cannot be read. */
    val projectName: String?,
    val mediaCount: Int?,
    val errorMessage: String?,
) {
    val isValid: Boolean get() = projectName != null
}

/**
 * Rolling backups of `project.json` (PRJ-14). Each backup is a byte-exact copy of the manifest at
 * that moment, so restoring reproduces it exactly. At most `keep` backups are retained.
 */
class BackupManager(
    private val store: ProjectStore,
    private val writer: AtomicFileWriter = AtomicFileWriter(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Called after each new backup file, for example to mirror it to a user folder (PRJ-19). */
    var onBackupCreated: ((projectId: String) -> Unit)? = null

    /**
     * Copies the current manifest to a new backup unless it is identical to the newest backup,
     * then trims old backups down to [keep]. Returns the new backup's file name, or null if skipped.
     */
    fun backupNow(id: String, keep: Int, force: Boolean = false): String? {
        val bytes = store.readManifestBytes(id)
        store.codec.decode(bytes) // never back up a manifest we cannot read
        val newest = store.backupFilesNewestFirst(id).firstOrNull()
        if (!force && newest != null && newest.readBytes().contentEquals(bytes)) {
            rotate(id, keep)
            return null
        }
        val name = nextName(id)
        writer.write(File(store.backupsDir(id), name), bytes)
        rotate(id, keep)
        VLog.i(TAG, "Backup $name for project $id (keep $keep)")
        onBackupCreated?.invoke(id)
        return name
    }

    /** Backs up only if the newest backup is older than [minIntervalMs] (or there is none). */
    fun backupIfDue(id: String, keep: Int, minIntervalMs: Long): String? {
        val newest = store.backupFilesNewestFirst(id).firstOrNull()
        val newestAt = newest?.let { timeOf(it.name) } ?: Long.MIN_VALUE
        return if (newest == null || clock() - newestAt >= minIntervalMs) backupNow(id, keep) else {
            rotate(id, keep)
            null
        }
    }

    /** Deletes the oldest backups so that at most [keep] remain. */
    fun rotate(id: String, keep: Int) {
        require(keep >= 1) { "Backup count must be at least 1" }
        store.backupFilesNewestFirst(id).drop(keep).forEach { it.delete() }
    }

    fun list(id: String): List<BackupInfo> = store.backupFilesNewestFirst(id).map { file ->
        try {
            val m = store.codec.decode(file.readBytes())
            BackupInfo(file.name, timeOf(file.name) ?: file.lastModified(), file.length(), m.name, m.media.size, null)
        } catch (e: ManifestException) {
            BackupInfo(file.name, timeOf(file.name) ?: file.lastModified(), file.length(), null, null, e.message)
        } catch (e: IOException) {
            BackupInfo(file.name, timeOf(file.name) ?: file.lastModified(), file.length(), null, null, e.message)
        }
    }

    /**
     * Replaces the project's manifest with the exact bytes of backup [fileName]. The current manifest
     * is backed up first, so a restore can itself be undone.
     */
    fun restore(id: String, fileName: String, keep: Int): ProjectManifest {
        val file = File(store.backupsDir(id), fileName)
        require(file.parentFile == store.backupsDir(id) && file.isFile) { "Backup $fileName not found" }
        val bytes = file.readBytes()
        val manifest = store.codec.decode(bytes)
        if (manifest.id != id) throw ManifestException.Corrupt("backup belongs to another project (${manifest.id})")
        if (store.manifestFile(id).isFile) {
            try {
                backupNow(id, keep)
            } catch (e: ManifestException) {
                VLog.w(TAG, "Current manifest unreadable; restoring without snapshot", e)
            }
        }
        store.writeManifestBytes(id, bytes)
        VLog.i(TAG, "Restored project $id from $fileName")
        return manifest
    }

    private fun nextName(id: String): String {
        var t = clock()
        val existing = store.backupFilesNewestFirst(id).firstOrNull()?.let { timeOf(it.name) }
        if (existing != null && t <= existing) t = existing + 1
        return "$PREFIX${t.toString().padStart(15, '0')}.json"
    }

    companion object {
        private const val TAG = "Backups"
        private const val PREFIX = "backup-"

        fun timeOf(fileName: String): Long? =
            fileName.removePrefix(PREFIX).removeSuffix(".json").toLongOrNull()
    }
}
