package com.vedit.core.data

import com.vedit.core.data.db.ProjectEntity
import com.vedit.core.project.ProjectManifest

/** Maps manifests to index rows. Pure, so the rebuild logic is unit-tested on the JVM. */
object ProjectIndexing {
    fun toEntity(m: ProjectManifest): ProjectEntity = ProjectEntity(
        id = m.id,
        name = m.name,
        folder = m.folder,
        createdAtMs = m.createdAtMs,
        modifiedAtMs = m.modifiedAtMs,
        lastOpenedAtMs = m.lastOpenedAtMs,
        aspectWidth = m.settings.aspectRatio.width,
        aspectHeight = m.settings.aspectRatio.height,
        width = m.settings.resolution.width,
        height = m.settings.resolution.height,
        fpsNumerator = m.settings.frameRate.numerator,
        fpsDenominator = m.settings.frameRate.denominator,
        mediaCount = m.media.size,
        thumbnailMediaId = m.thumbnailMedia?.id,
        loadError = null,
    )

    /** Row for a project whose manifest cannot be opened, so it still appears and can be deleted. */
    fun failedEntity(id: String, message: String, modifiedAtMs: Long): ProjectEntity = ProjectEntity(
        id = id, name = "Unreadable project", folder = null, createdAtMs = modifiedAtMs, modifiedAtMs = modifiedAtMs,
        lastOpenedAtMs = null, aspectWidth = 16, aspectHeight = 9, width = 0, height = 0, fpsNumerator = 1,
        fpsDenominator = 1, mediaCount = 0, thumbnailMediaId = null, loadError = message,
    )

    fun sort(list: List<ProjectEntity>, sort: ProjectSort): List<ProjectEntity> = when (sort) {
        ProjectSort.LAST_OPENED -> list.sortedWith(compareByDescending<ProjectEntity> { it.lastOpenedAtMs ?: it.modifiedAtMs }.thenBy { it.name.lowercase() })
        ProjectSort.MODIFIED -> list.sortedWith(compareByDescending<ProjectEntity> { it.modifiedAtMs }.thenBy { it.name.lowercase() })
        ProjectSort.CREATED -> list.sortedWith(compareByDescending<ProjectEntity> { it.createdAtMs }.thenBy { it.name.lowercase() })
        ProjectSort.NAME -> list.sortedWith(compareBy<ProjectEntity> { it.name.lowercase() }.thenBy { it.id })
    }

    /** Most recently opened projects (PRJ-08), newest first. */
    fun recent(list: List<ProjectEntity>, limit: Int = 5): List<ProjectEntity> =
        list.filter { it.lastOpenedAtMs != null && it.loadError == null }.sortedByDescending { it.lastOpenedAtMs }.take(limit)
}

enum class ProjectSort(val label: String) {
    LAST_OPENED("Last opened"),
    MODIFIED("Last modified"),
    CREATED("Date created"),
    NAME("Name"),
}
