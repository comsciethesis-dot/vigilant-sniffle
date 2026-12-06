package com.vedit.core.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Small in-memory cache over the on-disk thumbnails, keyed by path and modification time. */
object ThumbnailMemoryCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun key(file: File) = "${file.absolutePath}@${file.lastModified()}"
    fun get(file: File): Bitmap? = cache.get(key(file))
    fun put(file: File, bitmap: Bitmap) { cache.put(key(file), bitmap) }
    fun clear() = cache.evictAll()
}

/**
 * Shows a JPEG thumbnail from disk, decoded off the main thread. Shows [placeholder] while loading or
 * when the file does not exist. Change [version] to force a reload after the file is rewritten.
 */
@Composable
fun FileImage(
    file: File?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    version: Int = 0,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: @Composable () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(initialValue = file?.let { ThumbnailMemoryCache.get(it) }, file, version) {
        if (file == null) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            if (!file.isFile) return@withContext null
            ThumbnailMemoryCache.get(file) ?: BitmapFactory.decodeFile(file.absolutePath)?.also { ThumbnailMemoryCache.put(file, it) }
        }
    }
    val b = bitmap
    if (b == null) placeholder() else Image(b.asImageBitmap(), contentDescription, modifier, contentScale = contentScale)
}
