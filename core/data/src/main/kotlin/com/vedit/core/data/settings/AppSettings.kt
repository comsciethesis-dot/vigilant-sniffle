package com.vedit.core.data.settings

import com.vedit.core.data.ProjectSort
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.FrameRate
import com.vedit.core.model.ProjectSettings

enum class ThemeMode(val label: String) { DARK("Dark"), TRUE_BLACK("True black") }

data class AppSettings(
    val defaultAspect: AspectRatio = AspectRatio.LANDSCAPE_16_9,
    /** New projects take the shape of their first video or photo (PRJ-01, SET-01); the default since 0.2.0-m2c. */
    val defaultOriginal: Boolean = true,
    val defaultShortSide: Int = 1080,
    val defaultFrameRate: FrameRate = FrameRate.FPS_30,
    val autosaveIntervalSec: Int = 30,
    val backupCount: Int = 5,
    val theme: ThemeMode = ThemeMode.DARK,
    /** Storage Access Framework tree URI that backups are mirrored to (PRJ-19), or null. */
    val backupMirrorUri: String? = null,
    val projectSort: ProjectSort = ProjectSort.LAST_OPENED,
) {
    val defaultProjectSettings: ProjectSettings get() = ProjectSettings.of(defaultAspect, defaultShortSide, defaultFrameRate, defaultOriginal)

    companion object {
        val AUTOSAVE_INTERVALS_SEC = listOf(15, 30, 60, 120, 300)
        val BACKUP_COUNT_RANGE = 1..20
    }
}
