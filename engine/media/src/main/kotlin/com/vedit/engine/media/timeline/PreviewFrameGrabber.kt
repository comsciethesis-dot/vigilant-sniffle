package com.vedit.engine.media.timeline

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.vedit.core.model.MediaType
import java.io.Closeable
import java.io.IOException

/**
 * Still frames for the editor's preview in Milestone 2 Part A (no playback yet). Videos use
 * [MediaMetadataRetriever] with [MediaMetadataRetriever.OPTION_CLOSEST], which decodes the exact frame
 * nearest the requested source time; photos are decoded at preview size. The retriever for the last
 * video stays open so scrubbing within one clip does not reopen the file. Not thread-safe: use it from
 * one background thread.
 */
class PreviewFrameGrabber(private val resolver: ContentResolver) : Closeable {
    private var openUri: Uri? = null
    private var retriever: MediaMetadataRetriever? = null
    private var pfd: ParcelFileDescriptor? = null

    /** Throws [IOException] with a readable reason if the frame cannot be produced. */
    fun frame(uri: Uri, type: MediaType, sourceUs: Long, maxWidth: Int, maxHeight: Int): Bitmap = try {
        when (type) {
            MediaType.VIDEO -> videoFrame(uri, sourceUs, maxWidth, maxHeight)
            MediaType.IMAGE -> image(uri, maxWidth, maxHeight)
            MediaType.AUDIO -> throw IOException("Audio clips have no picture.")
        }
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(e.message ?: e.javaClass.simpleName, e)
    }

    private fun videoFrame(uri: Uri, sourceUs: Long, maxWidth: Int, maxHeight: Int): Bitmap {
        val r = retrieverFor(uri)
        return r.getScaledFrameAtTime(sourceUs, MediaMetadataRetriever.OPTION_CLOSEST, maxWidth, maxHeight)
            ?: throw IOException("This device could not decode the frame at ${sourceUs / 1000} ms.")
    }

    private fun retrieverFor(uri: Uri): MediaMetadataRetriever {
        if (uri == openUri) retriever?.let { return it }
        close()
        val fd = resolver.openFileDescriptor(uri, "r") ?: throw IOException("The file could not be opened.")
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(fd.fileDescriptor)
        } catch (e: Exception) {
            r.release()
            fd.close()
            throw IOException("The video could not be read: ${e.message ?: e.javaClass.simpleName}", e)
        }
        retriever = r
        pfd = fd
        openUri = uri
        return r
    }

    private fun image(uri: Uri, maxWidth: Int, maxHeight: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val scale = minOf(1.0, minOf(maxWidth.toDouble() / info.size.width, maxHeight.toDouble() / info.size.height))
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    override fun close() {
        retriever?.release()
        try { pfd?.close() } catch (_: IOException) {}
        retriever = null
        pfd = null
        openUri = null
    }
}
