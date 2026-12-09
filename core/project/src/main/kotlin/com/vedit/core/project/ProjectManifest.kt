package com.vedit.core.project

import com.vedit.core.model.MediaBin
import com.vedit.core.model.MediaItem
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.audio.MasterSound
import com.vedit.core.model.text.ProjectFont
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.Timeline
import kotlinx.serialization.Serializable

/**
 * `project.json`, the single source of truth for a project.
 * v1 held project settings and media references; v2 (PRJ-13) adds the [timeline]; v3 (M3 Part A) adds
 * each clip's speed, freeze flag and look (transform, crop, opacity, fit, background, blend); v4 (M3 Part B)
 * adds text clips and subtitle tracks (each clip's text and text style, each track's style and subtitle
 * height) and the project's imported [fonts].
 */
@Serializable
data class ProjectManifest(
    val schemaVersion: Int = ManifestCodec.CURRENT_SCHEMA_VERSION,
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val modifiedAtMs: Long,
    val lastOpenedAtMs: Long? = null,
    /** Project folder on the projects screen (PRJ-18), or null. */
    val folder: String? = null,
    val settings: ProjectSettings,
    val media: List<MediaItem> = emptyList(),
    val bins: List<MediaBin> = emptyList(),
    val timeline: Timeline = Timeline(),
    /** Fonts imported for this project's text (TXT-02). Schema v4. */
    val fonts: List<ProjectFont> = emptyList(),
    /** Export loudness and the mix's measured loudness (AUD-10). Schema v9. */
    val master: MasterSound = MasterSound.DEFAULT,
) {
    /**
     * The media item whose thumbnail represents the project (PRJ-10): the media of the earliest video
     * or photo clip on the timeline, or else the first item imported.
     */
    val thumbnailMedia: MediaItem?
        get() {
            val firstClip = timeline.tracks.filter { it.kind == TrackKind.VIDEO }.flatMap { it.clips }.minByOrNull { it.startUs }
            return firstClip?.let { c -> media.firstOrNull { it.id == c.mediaId } } ?: media.minByOrNull { it.importedAtMs }
        }
}
