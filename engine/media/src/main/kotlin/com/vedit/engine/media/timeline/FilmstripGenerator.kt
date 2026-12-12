package com.vedit.engine.media.timeline

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException

/** A decoded thumbnail strip: one sprite image holding the tiles described by [layout]. */
class Filmstrip(val layout: FilmstripLayout, val sprite: Bitmap) {
    val byteCount: Int get() = sprite.allocationByteCount
}

/**
 * Builds a video's thumbnail strip (TL-24) with [MediaMetadataRetriever]: one frame per tile at the
 * nearest sync frame, which is fast and close enough for a timeline overview. Frames the device cannot
 * extract stay dark grey rather than being filled with a neighbour. Call from a background thread.
 */
class FilmstripGenerator(private val resolver: ContentResolver) {

    /** Returns the encoded strip ([FilmstripLayout.encode]); throws [IOException] with a readable reason. */
    fun generate(uri: Uri, durationUs: Long, isCancelled: () -> Boolean = { false }, pictureRect: DoubleArray? = null): ByteArray {
        val retriever = MediaMetadataRetriever()
        try {
            val pfd = resolver.openFileDescriptor(uri, "r") ?: throw IOException("The file could not be opened.")
            pfd.use { retriever.setDataSource(it.fileDescriptor) }
            // Packed-alpha videos (AI-06) show only their picture part.
            val first = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, PROBE_SIZE, PROBE_SIZE)?.let { com.vedit.engine.media.cropTo(it, pictureRect) }
                ?: throw IOException("This device could not extract frames from the video.")
            val layout = FilmstripLayout.forSource(durationUs, first.width, first.height)
            val sprite = Bitmap.createBitmap(layout.spriteWidth, layout.spriteHeight, Bitmap.Config.RGB_565)
            try {
                val canvas = Canvas(sprite)
                canvas.drawColor(Color.rgb(40, 40, 40))
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                for (tile in 0 until layout.count) {
                    if (isCancelled()) throw CancellationException("filmstrip cancelled")
                    val frame = if (tile == 0) first else retriever.getScaledFrameAtTime(
                        layout.sampleTimeUs(tile), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, layout.tileWidth * 2, layout.tileHeight * 2,
                    )?.let { com.vedit.engine.media.cropTo(it, pictureRect) }
                    frame ?: continue
                    val dst = Rect(layout.tileLeft(tile), layout.tileTop(tile), layout.tileLeft(tile) + layout.tileWidth, layout.tileTop(tile) + layout.tileHeight)
                    canvas.drawBitmap(frame, centreCrop(frame.width, frame.height, layout.tileWidth, layout.tileHeight), dst, paint)
                    frame.recycle()
                }
                val jpeg = ByteArrayOutputStream().also { sprite.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
                return FilmstripLayout.encode(layout, jpeg)
            } finally {
                sprite.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Thumbnails could not be made: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            retriever.release()
        }
    }

    private fun centreCrop(w: Int, h: Int, tw: Int, th: Int): Rect {
        val scale = maxOf(tw.toFloat() / w, th.toFloat() / h)
        val cw = (tw / scale).toInt().coerceIn(1, w)
        val ch = (th / scale).toInt().coerceIn(1, h)
        val left = (w - cw) / 2
        val top = (h - ch) / 2
        return Rect(left, top, left + cw, top + ch)
    }

    private companion object {
        const val PROBE_SIZE = 192
    }
}
