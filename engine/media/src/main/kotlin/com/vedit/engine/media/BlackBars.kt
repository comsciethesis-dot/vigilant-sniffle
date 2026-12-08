package com.vedit.engine.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.visual.AutoCrop
import com.vedit.core.model.visual.CropRect
import com.vedit.core.model.visual.LumaFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Auto-crop of black bars (VID-19): samples [SAMPLES] frames spread over the part of the file a clip
 * shows, at [SAMPLE_WIDTH] pixels wide, turns them upright, and hands their luma to [AutoCrop]. Only
 * reads the file. A photo is one sample.
 */
object BlackBars {
    const val SAMPLES = 7
    const val SAMPLE_WIDTH = 360

    suspend fun detect(context: Context, item: MediaItem, clip: Clip): CropRect? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(item.uri)
        val frames = if (item.type == MediaType.IMAGE) listOf(photo(context, uri)) else video(context, uri, item, clip)
        if (frames.isEmpty()) throw IOException("No frame could be decoded.")
        AutoCrop.detect(frames)
    }

    private fun photo(context: Context, uri: Uri): LumaFrame {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val scale = minOf(1.0, SAMPLE_WIDTH.toDouble() / info.size.width)
            d.setTargetSize(maxOf(1, (info.size.width * scale).toInt()), maxOf(1, (info.size.height * scale).toInt()))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return luma(bitmap, 0)
    }

    private fun video(context: Context, uri: Uri, item: MediaItem, clip: Clip): List<LumaFrame> {
        val r = MediaMetadataRetriever()
        try {
            context.contentResolver.openFileDescriptor(uri, "r").use { pfd ->
                r.setDataSource(pfd?.fileDescriptor ?: throw IOException("The file could not be opened."))
                val from = clip.sourceTimeAt(clip.startUs)
                val to = clip.sourceTimeAt(clip.endUs - 1)
                val rotation = item.metadata.rotationDegrees
                val storedW = item.metadata.width ?: 0
                val storedH = item.metadata.height ?: 0
                val height = if (storedW > 0 && storedH > 0) SAMPLE_WIDTH * storedH / storedW else SAMPLE_WIDTH * 9 / 16
                return (0 until SAMPLES).mapNotNull { i ->
                    val t = from + (to - from) * (2 * i + 1) / (2 * SAMPLES)
                    val frame = r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SAMPLE_WIDTH, maxOf(1, height)) ?: return@mapNotNull null
                    // Detect, don't assume: a frame still in stored shape needs the file's rotation applied.
                    val sideways = rotation % 180 != 0
                    val stillStored = storedW != storedH && (frame.width > frame.height) == (storedW > storedH)
                    luma(frame, if (sideways && stillStored) rotation else 0)
                }
            }
        } finally {
            r.release()
        }
    }

    /** 8-bit BT.709 luma of [bitmap], rotated clockwise by [rotation] to stand upright. */
    private fun luma(bitmap: Bitmap, rotation: Int): LumaFrame {
        val b = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val w = b.width
        val h = b.height
        val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        val y = ByteArray(w * h) { i ->
            val c = px[i]
            (0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)).toInt().toByte()
        }
        return rotate(LumaFrame(w, h, y), rotation)
    }

    /** [f] turned clockwise by 90, 180 or 270 degrees. */
    fun rotate(f: LumaFrame, rotation: Int): LumaFrame {
        val r = ((rotation % 360) + 360) % 360
        if (r == 0) return f
        val w = f.width
        val h = f.height
        val (nw, nh) = if (r == 180) w to h else h to w
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val (nx, ny) = when (r) {
                90 -> (h - 1 - y) to x
                180 -> (w - 1 - x) to (h - 1 - y)
                else -> y to (w - 1 - x)
            }
            out[ny * nw + nx] = f.luma[y * w + x]
        }
        return LumaFrame(nw, nh, out)
    }
}
