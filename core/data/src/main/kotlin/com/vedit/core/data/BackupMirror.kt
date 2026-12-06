package com.vedit.core.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.vedit.core.data.di.ApplicationScope
import com.vedit.core.data.di.IoDispatcher
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.VLog
import com.vedit.core.project.BackupManager
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.VeditArchive
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class MirrorStatus(val lastSuccessAtMs: Long? = null, val lastError: String? = null)

/**
 * Mirrors backups to a folder the owner picked with the Storage Access Framework (PRJ-19). Each project
 * is kept there as one `.vedit` file, refreshed whenever a new backup is made. Unlike app storage,
 * that folder survives uninstalling the app.
 */
@Singleton
class BackupMirror @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ProjectStore,
    private val archive: VeditArchive,
    private val settings: SettingsRepository,
    @ApplicationScope private val appScope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val mutex = Mutex()
    private val _status = MutableStateFlow(MirrorStatus())
    val status: StateFlow<MirrorStatus> = _status.asStateFlow()

    fun install(backups: BackupManager) {
        backups.onBackupCreated = { id -> appScope.launch { mirror(id) } }
    }

    /** Persists access to [treeUri] and stores it as the mirror folder, then mirrors every project. */
    suspend fun setFolder(treeUri: Uri): Int {
        context.contentResolver.takePersistableUriPermission(
            treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        settings.setBackupMirrorUri(treeUri.toString())
        return mirrorAll()
    }

    suspend fun clearFolder() {
        val old = settings.current().backupMirrorUri
        settings.setBackupMirrorUri(null)
        old?.let {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        _status.value = MirrorStatus()
    }

    suspend fun mirrorAll(): Int {
        var count = 0
        for (id in withContext(io) { store.listIds() }) if (mirror(id)) count++
        return count
    }

    /** Writes project [id] to the mirror folder. Returns false if no folder is set or writing failed. */
    suspend fun mirror(id: String): Boolean = withContext(io) {
        val uri = settings.current().backupMirrorUri ?: return@withContext false
        mutex.withLock {
            try {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(uri))
                if (tree == null || !tree.canWrite()) {
                    throw IOException("The backup folder can no longer be written. Choose it again in Settings.")
                }
                val manifest = store.loadOrThrow(id)
                val finalName = "${safe(manifest.name)} [${id.take(8)}].${VeditArchive.EXTENSION}"
                val partialName = "$finalName.partial"
                tree.findFile(partialName)?.delete()
                val partial = tree.createFile("application/octet-stream", partialName)
                    ?: throw IOException("Could not create a file in the backup folder.")
                context.contentResolver.openOutputStream(partial.uri, "wt")?.use { archive.export(id, it) }
                    ?: throw IOException("Could not write to the backup folder.")
                // Remove older mirrors of this project (including ones under a previous name).
                tree.listFiles().filter { f ->
                    val n = f.name ?: return@filter false
                    n != partialName && n.endsWith("[${id.take(8)}].${VeditArchive.EXTENSION}")
                }.forEach { it.delete() }
                if (!partial.renameTo(finalName)) throw IOException("Could not rename the mirrored backup to $finalName.")
                _status.value = MirrorStatus(lastSuccessAtMs = System.currentTimeMillis())
                true
            } catch (e: Exception) {
                VLog.w(TAG, "Mirror failed for $id", e)
                _status.value = _status.value.copy(lastError = e.message ?: e.javaClass.simpleName)
                false
            }
        }
    }

    private fun safe(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(60)

    private companion object {
        const val TAG = "BackupMirror"
    }
}
