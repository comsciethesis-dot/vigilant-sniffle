package com.vedit.core.data

import android.content.Context
import android.os.StatFs
import com.vedit.core.data.di.IoDispatcher
import com.vedit.core.data.log.FileLogSink
import com.vedit.core.model.VLog
import com.vedit.core.project.AtomicFileWriter
import com.vedit.core.project.ProjectStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class StorageUsage(
    val projectFilesBytes: Long,
    val backupsBytes: Long,
    val thumbnailsBytes: Long,
    val cacheBytes: Long,
    val logsBytes: Long,
    val freeBytes: Long,
    val totalBytes: Long,
)

/** Storage use and cleanup (SET-03). Never touches imported media, which lives outside app storage. */
@Singleton
class StorageRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ProjectStore,
    private val logs: FileLogSink,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun usage(): StorageUsage = withContext(io) {
        var manifests = 0L
        var backups = 0L
        var thumbs = 0L
        for (id in store.listIds()) {
            backups += size(store.backupsDir(id))
            thumbs += size(store.thumbsDir(id))
            manifests += store.projectDir(id).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0
        }
        val stat = StatFs(context.filesDir.absolutePath)
        StorageUsage(manifests, backups, thumbs, size(context.cacheDir), logs.sizeBytes(), stat.availableBytes, stat.totalBytes)
    }

    /** Deletes the app cache and leftover temp files. Returns bytes freed. */
    suspend fun clearCacheAndTemp(): Long = withContext(io) {
        var freed = 0L
        context.cacheDir.listFiles()?.forEach { freed += size(it); it.deleteRecursively() }
        for (id in store.listIds()) {
            for (dir in listOf(store.projectDir(id), store.thumbsDir(id), store.backupsDir(id))) {
                dir.listFiles()?.filter { it.isFile && AtomicFileWriter.isTempFile(it) }?.forEach { freed += it.length(); it.delete() }
            }
        }
        VLog.i(TAG, "Cleared cache and temp files: $freed bytes")
        freed
    }

    /** Deletes all thumbnails; they are recreated the next time each project's media is shown. */
    suspend fun clearThumbnails(): Long = withContext(io) {
        var freed = 0L
        for (id in store.listIds()) {
            val dir = store.thumbsDir(id)
            freed += size(dir)
            dir.deleteRecursively()
        }
        VLog.i(TAG, "Cleared thumbnails: $freed bytes")
        freed
    }

    private fun size(f: File): Long = if (f.isFile) f.length() else f.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private companion object {
        const val TAG = "Storage"
    }
}
