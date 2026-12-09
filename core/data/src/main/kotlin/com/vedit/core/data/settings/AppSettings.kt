package com.vedit.core.data.settings

import com.vedit.core.data.ProjectSort
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.AutoFormat
import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.ProjectSettings

enum class ThemeMode(val label: String) { DARK("Dark"), TRUE_BLACK("True black") }

data class AppSettings(
    val defaultAspect: AspectRatio = AspectRatio.LANDSCAPE_16_9,
    /** New projects take the shape of their first video or photo (PRJ-01, SET-01); the default since 0.2.0-m2c. */
    val defaultOriginal: Boolean = true,
    val autosaveIntervalSec: Int = 30,
    val backupCount: Int = 5,
    val theme: ThemeMode = ThemeMode.DARK,
    /** Storage Access Framework tree URI that backups are mirrored to (PRJ-19), or null. */
    val backupMirrorUri: String? = null,
    val projectSort: ProjectSort = ProjectSort.LAST_OPENED,
    /** Export sheet defaults (SET-06). */
    val exportDefaults: ExportDefaults = ExportDefaults(),
    /** Text animation presets the owner bookmarked (TXT-07), by id, in the order they were added. */
    val animationBookmarks: List<String> = emptyList(),
    /** Video effects the owner bookmarked (FX-03), by id, oldest first; shared by the editor and Effects Studio. */
    val effectBookmarks: List<String> = emptyList(),
    /** Shows the preview's frames per second in a corner of the preview (never in exports); off by default. */
    val showPreviewSpeed: Boolean = false,
) {
    /**
     * Where a new project starts before its media decides its size class and frame rate ([AutoFormat]):
     * the default aspect (Original unless the owner chose another), 1080p, 30 fps. Since Part D there is
     * no resolution or frame-rate default for new projects.
     */
    val defaultProjectSettings: ProjectSettings
        get() = ProjectSettings.of(defaultAspect, AutoFormat.FALLBACK_SHORT_SIDE, AutoFormat.FALLBACK_RATE, defaultOriginal)

    companion object {
        val AUTOSAVE_INTERVALS_SEC = listOf(15, 30, 60, 120, 300)
        val BACKUP_COUNT_RANGE = 1..20
    }
}
