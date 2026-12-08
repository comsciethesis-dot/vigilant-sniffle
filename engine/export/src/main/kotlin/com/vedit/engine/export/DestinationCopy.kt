package com.vedit.engine.export

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.vedit.core.model.VLog
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Moves a finished export from app storage to the document the owner picked (EXP-03): truncate,
 * copy, sync. The temp file is deleted either way; if the copy fails the half-written document is
 * deleted too, so no partial file is left behind.
 */
object DestinationCopy {
    fun copy(resolver: ContentResolver, temp: File, destination: Uri, isCancelled: () -> Boolean): Long {
        try {
            val pfd = resolver.openFileDescriptor(destination, "wt") ?: throw IOException("The destination could not be opened.")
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
            return temp.length()
        } catch (e: Throwable) {
            deleteDocument(resolver, destination)
            throw if (e is IOException) ExportFailure("The video could not be saved to the chosen place: ${e.message ?: e.javaClass.simpleName}", e) else e
        } finally {
            temp.delete()
        }
    }

    /** Removes a destination document left empty or partial by a failed or cancelled export. */
    fun deleteDocument(resolver: ContentResolver, uri: Uri) {
        try {
            if (!DocumentsContract.deleteDocument(resolver, uri)) VLog.w(TAG, "Could not delete $uri")
        } catch (e: Exception) {
            VLog.w(TAG, "Could not delete $uri: ${e.message}")
        }
    }

    private const val TAG = "DestinationCopy"
}
