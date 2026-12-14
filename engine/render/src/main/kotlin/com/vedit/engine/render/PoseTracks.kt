package com.vedit.engine.render

import android.content.ContentResolver
import android.net.Uri
import com.vedit.core.model.ai.PoseTrack
import com.vedit.core.model.ai.PoseTrackCodec
import com.vedit.core.model.VLog
import java.io.IOException

/**
 * The tracked pose files (FX-16) the compositor has read, by uri: each is read once (they are small) and kept while
 * in use; a few are kept. A file that can't be read gives its reason, which the compositor reports for the layer.
 */
internal class PoseTracks(private val resolver: ContentResolver) {
    private val cache = object : LinkedHashMap<String, Result<PoseTrack>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result<PoseTrack>>?): Boolean = size > KEEP
    }

    fun of(uri: String): Result<PoseTrack> = cache.getOrPut(uri) {
        try {
            val bytes = resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } ?: throw IOException("it can't be opened")
            Result.success(PoseTrackCodec.decode(bytes))
        } catch (e: Exception) {
            VLog.w(TAG, "Pose track $uri can't be read: ${e.message}")
            Result.failure(IOException("The tracked body points can't be read (${e.message}). Choose the pose effect again to track the clip anew."))
        }
    }

    fun clear() = cache.clear()

    private companion object {
        const val TAG = "PoseTracks"
        const val KEEP = 6
    }
}
