package com.vedit.core.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Index row for the projects list and search. Derived entirely from `project.json` and rebuildable
 * from the manifests (PRJ-17); never the source of truth.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val folder: String?,
    val createdAtMs: Long,
    val modifiedAtMs: Long,
    val lastOpenedAtMs: Long?,
    val aspectWidth: Int,
    val aspectHeight: Int,
    val width: Int,
    val height: Int,
    val fpsNumerator: Int,
    val fpsDenominator: Int,
    val mediaCount: Int,
    val thumbnailMediaId: String?,
    /** Set when the manifest cannot be opened; the reason is shown on the project card. */
    val loadError: String?,
)
