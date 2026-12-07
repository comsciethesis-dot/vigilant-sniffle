package com.vedit.feature.editor

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.media.timeline.PreviewFrameGrabber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.IOException

/** What the preview should show for one playhead position. */
sealed interface PreviewRequest {
    /** No visible video or photo clip under the playhead. */
    data object Nothing : PreviewRequest
    data class Missing(val name: String) : PreviewRequest
    data class Frame(val clipId: String, val uri: String, val type: MediaType, val sourceUs: Long, val name: String, val hdr: Boolean) : PreviewRequest

    companion object {
        /** The topmost visible video or photo clip at the playhead's frame (VID-01, TL-04 hidden tracks). */
        fun at(t: Timeline, fm: FrameMath, playheadUs: Long, media: Map<String, MediaItem>, missing: Set<String>): PreviewRequest {
            val frameStart = fm.timeOf(fm.frameOf(playheadUs))
            val clip = t.topVisualClipAt(frameStart) ?: return Nothing
            val item = media[clip.mediaId] ?: return Missing("Unknown media")
            if (item.id in missing) return Missing(item.displayName)
            return Frame(clip.id, item.uri, item.type, clip.sourceTimeAt(frameStart), item.displayName, item.metadata.isHdr)
        }
    }
}

sealed interface PreviewState {
    /** Before the first frame has been looked up: nothing is claimed about what is under the playhead. */
    data object Waiting : PreviewState
    data object Empty : PreviewState
    data class Shown(val bitmap: Bitmap, val note: String?) : PreviewState
    data class Unavailable(val message: String) : PreviewState
}

/**
 * Still frames for the preview (Milestone 2 Part A has no playback). One background thread decodes
 * frames, so requests never block the UI and the retriever is never used from two threads.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PreviewFrames(resolver: ContentResolver) {
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val grabber = PreviewFrameGrabber(resolver)

    suspend fun render(request: PreviewRequest): PreviewState = when (request) {
        PreviewRequest.Nothing -> PreviewState.Empty
        is PreviewRequest.Missing -> PreviewState.Unavailable("\"${request.name}\" is missing. Relink it in Project › Media.")
        is PreviewRequest.Frame -> withContext(dispatcher) {
            try {
                val bitmap = grabber.frame(Uri.parse(request.uri), request.type, request.sourceUs, MAX_SIZE, MAX_SIZE)
                val note = if (request.hdr) "HDR source: shown without tone mapping in this 8-bit SDR preview." else null
                PreviewState.Shown(bitmap, note)
            } catch (e: IOException) {
                VLog.w(TAG, "Preview frame failed for ${request.name} at ${request.sourceUs} µs: ${e.message}")
                PreviewState.Unavailable("Could not show \"${request.name}\": ${e.message}")
            }
        }
    }

    suspend fun close() = withContext(dispatcher) { grabber.close() }

    private companion object {
        const val TAG = "Preview"
        const val MAX_SIZE = 1280
    }
}
