package com.vedit.core.data.settings

import com.vedit.core.data.ProjectSort
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.AutoFormat
import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.proxy.ProxyMode
import com.vedit.core.model.proxy.ProxyQuality

enum class ThemeMode(val label: String) { DARK("Dark"), TRUE_BLACK("True black") }

data class AppSettings(
    val defaultAspect: AspectRatio = AspectRatio.LANDSCAPE_16_9,
    /** New projects take the shape of their first video or photo (PRJ-01, SET-01); the default since 0.2.0-m2c. */
    val defaultOriginal: Boolean = true,
    /** The canvas colour the new-project sheet starts with (PRJ-22): the last one used; black at first. */
    val defaultBackground: Int = com.vedit.core.model.CanvasColor.BLACK,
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
    /** Preview resolution (SET-05, PRV-07). */
    val previewResolution: PreviewResolution = PreviewResolution.AUTO,
    /** When proxy files are made (SET-05, PRV-08). */
    val proxyMode: ProxyMode = ProxyMode.AUTOMATIC,
    /** Proxy size (SET-05). */
    val proxyQuality: ProxyQuality = ProxyQuality.STANDARD,
    /** Hardware video decoders and encoders (SET-05); off uses software codecs only. */
    val hardwareAcceleration: Boolean = true,
    /** AI defaults (SET-07): CPU threads a model may use. */
    val aiThreads: Int = 4,
    /** AI defaults (SET-07): which files to keep when a model archive has two precisions. */
    val aiPrecision: ModelPrecision = ModelPrecision.SMALLER,
    /** AI defaults (SET-07): the model chosen for each task, by id; tasks not listed use the newest model. */
    val aiDefaultModels: Map<AiTask, String> = emptyMap(),
    /** Auto captions (AI-03): the language last chosen for a multilingual Whisper, by Whisper code; "" is Auto. */
    val captionLanguage: String = "",
) {
    /**
     * Where a new project starts before its media decides its size class and frame rate ([AutoFormat]):
     * the default aspect (Original unless the owner chose another), 1080p, 30 fps. Since Part D there is
     * no resolution or frame-rate default for new projects.
     */
    val defaultProjectSettings: ProjectSettings
        get() = ProjectSettings.of(defaultAspect, AutoFormat.FALLBACK_SHORT_SIDE, AutoFormat.FALLBACK_RATE, defaultOriginal, defaultBackground)

    companion object {
        val AUTOSAVE_INTERVALS_SEC = listOf(15, 30, 60, 120, 300)
        val BACKUP_COUNT_RANGE = 1..20
        val AI_THREADS = listOf(2, 4, 6)
    }
}
