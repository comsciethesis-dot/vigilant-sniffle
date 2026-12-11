package com.vedit.engine.export

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.vedit.core.model.ExportFormat
import com.vedit.core.model.VLog
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Where a finished export goes (EXP-04, SET-06). */
sealed interface ExportDestination {
    /** A document the owner created in the system Create document picker. */
    data class Document(val uri: Uri) : ExportDestination
    /** The gallery: MediaStore, Movies/VEDIT Studio (sound alone: Music/VEDIT Studio), as [fileName]. No permission needed. */
    data class Gallery(val fileName: String) : ExportDestination
}

/**
 * Saves a finished export into the gallery through MediaStore: videos in Movies/VEDIT Studio, sound alone
 * (EXP-13) in Music/VEDIT Studio. The entry stays
 * pending (hidden from other apps) while it is written, and is published only once the copy is complete
 * and synced; any failure or cancel deletes it, so no partial video shows up in the gallery.
 */
object GallerySave {
    val RELATIVE_PATH: String = "${Environment.DIRECTORY_MOVIES}/VEDIT Studio"
    val AUDIO_RELATIVE_PATH: String = "${Environment.DIRECTORY_MUSIC}/VEDIT Studio"

    fun relativePath(format: ExportFormat): String = if (format.audioOnly) AUDIO_RELATIVE_PATH else RELATIVE_PATH

    fun save(resolver: ContentResolver, temp: File, fileName: String, format: ExportFormat = ExportFormat.MP4, isCancelled: () -> Boolean): Pair<Uri, Long> {
        var uri: Uri? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath(format))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = if (format.audioOnly) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val created = resolver.insert(collection, values)
                ?: throw IOException("Android's media store did not create the ${if (format.audioOnly) "audio" else "video"} entry.")
            uri = created
            val pfd = resolver.openFileDescriptor(created, "w") ?: throw IOException("The gallery entry could not be opened.")
            pfd.use {
                FileOutputStream(it.fileDescriptor).use { out ->
                    temp.inputStream().use { input ->
                        val buf = ByteArray(1 shl 20)
                        while (true) {
                            if (isCancelled()) throw kotlin.coroutines.cancellation.CancellationException("Export cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
            }
            resolver.update(created, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return created to temp.length()
        } catch (e: Throwable) {
            uri?.let { delete(resolver, it) }
            throw if (e is IOException || e is IllegalArgumentException || e is IllegalStateException || e is SecurityException) {
                ExportFailure("The ${if (format.audioOnly) "sound" else "video"} could not be saved to the gallery: ${e.message ?: e.javaClass.simpleName}", e)
            } else e
        } finally {
            temp.delete()
        }
    }

    fun delete(resolver: ContentResolver, uri: Uri) {
        try {
            resolver.delete(uri, null, null)
        } catch (e: Exception) {
            VLog.w(TAG, "Could not delete the gallery entry $uri: ${e.message}")
        }
    }

    private const val TAG = "GallerySave"
}
