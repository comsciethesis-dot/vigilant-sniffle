package com.vedit.engine.export

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.vedit.core.model.VLog
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Where a finished export goes (EXP-04, SET-06). */
sealed interface ExportDestination {
    /** A document the owner created in the system Create document picker. */
    data class Document(val uri: Uri) : ExportDestination
    /** The gallery: MediaStore, Movies/VEDIT Studio, as [fileName]. No permission needed. */
    data class Gallery(val fileName: String) : ExportDestination
}

/**
 * Saves a finished export into the gallery through MediaStore (Movies/VEDIT Studio). The entry stays
 * pending (hidden from other apps) while it is written, and is published only once the copy is complete
 * and synced; any failure or cancel deletes it, so no partial video shows up in the gallery.
 */
object GallerySave {
    val RELATIVE_PATH: String = "${Environment.DIRECTORY_MOVIES}/VEDIT Studio"

    fun save(resolver: ContentResolver, temp: File, fileName: String, isCancelled: () -> Boolean): Pair<Uri, Long> {
        var uri: Uri? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val created = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IOException("Android's media store did not create the video entry.")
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
            resolver.update(created, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return created to temp.length()
        } catch (e: Throwable) {
            uri?.let { delete(resolver, it) }
            throw if (e is IOException || e is IllegalArgumentException || e is IllegalStateException || e is SecurityException) {
                ExportFailure("The video could not be saved to the gallery: ${e.message ?: e.javaClass.simpleName}", e)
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
