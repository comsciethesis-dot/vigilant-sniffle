package com.vedit.feature.editor

import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.Timeline
import com.vedit.feature.media.MediaLibrary

/**
 * An offline file on the timeline (MED-09): one whose file was renamed, moved or deleted, or whose
 * access was lost. The preview shows [MESSAGE] and tapping it opens the relink flow for [item].
 */
data class OfflineNotice(
    /** The file to relink: the one under the playhead if there is one, else the first on the timeline. */
    val item: MediaItem,
    val atPlayhead: Boolean,
    /** How many other offline files the timeline uses. */
    val others: Int,
) {
    companion object {
        const val MESSAGE = MediaLibrary.OFFLINE_MESSAGE

        /** The notice for [missing] media used on [timeline] at [playheadUs], or null when every file is readable. */
        fun of(timeline: Timeline, media: Map<String, MediaItem>, missing: Set<String>, playheadUs: Long): OfflineNotice? {
            if (missing.isEmpty()) return null
            val clips = timeline.allClips().map { it.second }.filter { it.mediaId in missing && it.mediaId in media }.toList()
            if (clips.isEmpty()) return null
            val ids = clips.map { it.mediaId }.distinct()
            val here = clips.firstOrNull { playheadUs >= it.startUs && playheadUs < it.endUs }
            val chosen = here ?: clips.minBy { it.startUs }
            return OfflineNotice(media.getValue(chosen.mediaId), here != null, ids.size - 1)
        }
    }
}
