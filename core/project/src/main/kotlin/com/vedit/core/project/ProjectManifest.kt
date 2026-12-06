package com.vedit.core.project

import com.vedit.core.model.MediaBin
import com.vedit.core.model.MediaItem
import com.vedit.core.model.ProjectSettings
import kotlinx.serialization.Serializable

/**
 * Schema v1 of `project.json`, the single source of truth for a project.
 * v1 holds project settings and media references only; the timeline arrives in v2 (PRJ-13).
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
) {
    /** The media item whose thumbnail represents the project (PRJ-10): the first one imported. */
    val thumbnailMedia: MediaItem? get() = media.minByOrNull { it.importedAtMs }
}
