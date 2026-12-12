package com.vedit.engine.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Size
import com.vedit.core.model.MediaType
import com.vedit.core.model.VLog
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Creates small JPEG thumbnails for media items (MED-05) and stores them on disk, where they act as a
 * persistent cache inside the project folder. Audio files get their embedded cover art, if any.
 */
class ThumbnailGenerator(private val resolver: ContentResolver) {

    /** Writes a thumbnail for [uri] to [target]. Returns false if the source has no picture to show. */
    fun generate(uri: Uri, type: MediaType, durationUs: Long?, target: File, maxSize: Int = MAX_SIZE, pictureRect: DoubleArray? = null): Boolean {
        val bitmap = try {
            when (type) {
                MediaType.IMAGE -> decodeImage(uri, maxSize)
                MediaType.VIDEO -> videoFrame(uri, durationUs, maxSize)?.let { cropTo(it, pictureRect) }
                MediaType.AUDIO -> coverArt(uri, maxSize)
            }
        } catch (e: Exception) {
            VLog.w(TAG, "Thumbnail failed for $uri: ${e.message}")
            null
        } ?: return false
        try {
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "${target.name}.tmp-${System.nanoTime()}")
            FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            bitmap.recycle()
        }
        return true
    }

    private fun decodeImage(uri: Uri, maxSize: Int): Bitmap {
        val source = ImageDecoder.createSource(resolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val s = fit(info.size, maxSize)
            decoder.setTargetSize(s.width, s.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun videoFrame(uri: Uri, durationUs: Long?, maxSize: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                r.setDataSource(pfd.fileDescriptor)
                val at = minOf(1_000_000L, (durationUs ?: 0L) / 10)
                return r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxSize, maxSize)
                    ?: r.getFrameAtTime(0)?.let { scaled(it, maxSize) }
            }
            return null
        } finally {
            r.release()
        }
    }

    private fun coverArt(uri: Uri, maxSize: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                r.setDataSource(pfd.fileDescriptor)
                val art = r.embeddedPicture ?: return null
                val bmp = BitmapFactory.decodeByteArray(art, 0, art.size) ?: return null
                return scaled(bmp, maxSize)
            }
            return null
        } finally {
            r.release()
        }
    }

    private fun scaled(src: Bitmap, maxSize: Int): Bitmap {
        val s = fit(Size(src.width, src.height), maxSize)
        if (s.width == src.width && s.height == src.height) return src
        return Bitmap.createScaledBitmap(src, s.width, s.height, true).also { if (it !== src) src.recycle() }
    }

    private fun fit(size: Size, maxSize: Int): Size {
        val longest = maxOf(size.width, size.height)
        if (longest <= maxSize) return size
        val scale = maxSize.toDouble() / longest
        return Size((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
    }

    companion object {
        private const val TAG = "Thumbnails"
        const val MAX_SIZE = 384
    }
}

/**
 * The part [rect] (fractions: left, top, right, bottom) of [frame], for packed-alpha videos (AI-06) whose frames hold
 * the picture beside its alpha; [frame] itself when [rect] is null. Recycles [frame] when it makes a new bitmap.
 */
fun cropTo(frame: Bitmap, rect: DoubleArray?): Bitmap {
    if (rect == null) return frame
    val l = (rect[0] * frame.width).toInt().coerceIn(0, frame.width - 1)
    val t = (rect[1] * frame.height).toInt().coerceIn(0, frame.height - 1)
    val r = (rect[2] * frame.width).toInt().coerceIn(l + 1, frame.width)
    val b = (rect[3] * frame.height).toInt().coerceIn(t + 1, frame.height)
    return Bitmap.createBitmap(frame, l, t, r - l, b - t).also { if (it !== frame) frame.recycle() }
}
