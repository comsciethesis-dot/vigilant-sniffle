package com.vedit.core.data

import com.vedit.core.data.db.ProjectDao
import com.vedit.core.data.db.ProjectEntity
import com.vedit.core.data.di.IoDispatcher
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.VLog
import com.vedit.core.project.BackupInfo
import com.vedit.core.project.BackupManager
import com.vedit.core.project.LoadResult
import com.vedit.core.project.ProjectManifest
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.VeditArchive
import com.vedit.core.project.VeditImportResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Project operations for the UI. Every change goes to the manifest first (atomic save), then the
 * Room index is updated from what was written. All file work runs on the IO dispatcher.
 */
@Singleton
class ProjectRepository @Inject constructor(
    private val store: ProjectStore,
    private val backups: BackupManager,
    private val archive: VeditArchive,
    private val dao: ProjectDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val writeLock = Mutex()

    fun search(query: String): Flow<List<ProjectEntity>> = dao.search(query.trim())
    fun folders(): Flow<List<String>> = dao.folders()

    suspend fun create(name: String, settings: ProjectSettings, folder: String?): ProjectManifest = write {
        store.create(name, settings, folder).also { index(it) }
    }

    suspend fun rename(id: String, name: String): ProjectManifest = write { store.rename(id, name).also { index(it) } }

    suspend fun setFolder(id: String, folder: String?): ProjectManifest = write { store.setFolder(id, folder).also { index(it) } }

    suspend fun duplicate(id: String, name: String): ProjectManifest = write { store.duplicate(id, name).also { index(it) } }

    /** Deletes the project's own files and index row. Media files are never touched. */
    suspend fun delete(id: String) = write {
        store.delete(id)
        dao.delete(id)
    }

    suspend fun exportVedit(id: String, out: OutputStream) = withContext(io) { archive.export(id, out) }

    suspend fun importVedit(input: InputStream): VeditImportResult = write {
        archive.import(input).also { index(it.manifest) }
    }

    suspend fun load(id: String): LoadResult = withContext(io) { store.load(id) }

    /** The most recently opened project that can be opened, for the Editor tab (UI-06); null if none. */
    suspend fun lastOpenedId(): String? = withContext(io) {
        dao.search("").first().filter { it.loadError == null }.maxByOrNull { it.lastOpenedAtMs ?: it.modifiedAtMs }?.id
    }

    /** Saves a manifest edited elsewhere (the open-project session) and indexes it. */
    suspend fun save(manifest: ProjectManifest): ProjectManifest = write { store.save(manifest).also { index(it) } }

    suspend fun listBackups(id: String): List<BackupInfo> = withContext(io) { backups.list(id) }

    suspend fun backupNow(id: String, keep: Int): String? = write { backups.backupNow(id, keep, force = true) }

    suspend fun backupIfDue(id: String, keep: Int, minIntervalMs: Long): String? = write { backups.backupIfDue(id, keep, minIntervalMs) }

    suspend fun restoreBackup(id: String, fileName: String, keep: Int): ProjectManifest = write {
        backups.restore(id, fileName, keep).also { index(it) }
    }

    /** Re-applies the backup count to every project, after the owner changes it in Settings. */
    suspend fun applyBackupCount(keep: Int) = write { store.listIds().forEach { backups.rotate(it, keep) } }

    /** Rebuilds the whole Room index from the manifests on disk (PRJ-17). Returns the number of projects. */
    suspend fun rebuildIndex(): Int = write {
        val rows = store.listIds().map { id ->
            when (val r = store.load(id)) {
                is LoadResult.Loaded -> ProjectIndexing.toEntity(r.manifest)
                is LoadResult.Failed -> ProjectIndexing.failedEntity(id, r.message, store.projectDir(id).lastModified())
            }
        }
        dao.replaceAll(rows)
        VLog.i(TAG, "Index rebuilt with ${rows.size} projects")
        rows.size
    }

    fun thumbnailFile(projectId: String, mediaId: String): File = File(store.thumbsDir(projectId), "$mediaId.jpg")
    fun thumbsDir(projectId: String): File = store.thumbsDir(projectId)
    /** Where the project's voiceovers are recorded (AUD-07). */
    fun recordingsDir(projectId: String): File = store.recordingsDir(projectId)
    /** Where media copied into the project goes (MED-16). */
    fun mediaDir(projectId: String): File = store.mediaDir(projectId)

    private suspend fun index(m: ProjectManifest) = dao.upsert(ProjectIndexing.toEntity(m))

    private suspend fun <T> write(block: suspend () -> T): T = withContext(io) { writeLock.withLock { block() } }

    private companion object {
        const val TAG = "ProjectRepository"
    }
}
