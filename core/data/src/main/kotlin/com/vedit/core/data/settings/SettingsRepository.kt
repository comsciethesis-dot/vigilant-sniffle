package com.vedit.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vedit.core.data.ProjectSort
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.ExportLocation
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.FrameRate
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.proxy.ProxyMode
import com.vedit.core.model.proxy.ProxyQuality
import com.vedit.core.model.text.anim.TextAnimPresets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** App settings in DataStore (SET-01, SET-02, SET-04, SET-06, PRJ-19). Invalid stored values fall back to defaults. */
@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = store.data.map { p -> read(p) }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setDefaultAspect(a: AspectRatio) {
        store.edit { it[ASPECT_W] = a.width; it[ASPECT_H] = a.height; it[ORIGINAL] = 0 }
    }
    /** The canvas colour the new-project sheet starts with (PRJ-22): the last one used. */
    suspend fun setDefaultBackground(argb: Int) {
        store.edit { it[BACKGROUND] = com.vedit.core.model.CanvasColor.opaque(argb) }
    }
    /** Original: new projects take the shape of their first video or photo. */
    suspend fun setDefaultOriginal() {
        store.edit { it[ORIGINAL] = 1 }
    }
    /** Export resolution default; null = same as the project. */
    suspend fun setExportResolution(r: ExportResolution?) {
        store.edit { if (r == null) it.remove(EXPORT_RES) else it[EXPORT_RES] = r.name }
    }
    /** Export frame-rate default; null = same as the project. */
    suspend fun setExportFrameRate(f: FrameRate?) {
        store.edit {
            if (f == null) { it.remove(EXPORT_FPS_NUM); it.remove(EXPORT_FPS_DEN) } else { it[EXPORT_FPS_NUM] = f.numerator; it[EXPORT_FPS_DEN] = f.denominator }
        }
    }
    suspend fun setExportQuality(q: ExportQuality) {
        store.edit { it[EXPORT_QUALITY] = q.name }
    }
    suspend fun setExportCodec(c: VideoCodec) {
        store.edit { it[EXPORT_CODEC] = c.name }
    }
    suspend fun setExportLocation(l: ExportLocation) {
        store.edit { it[EXPORT_LOCATION] = l.name }
    }
    suspend fun setAutosaveInterval(sec: Int) {
        store.edit { it[AUTOSAVE] = sec }
    }
    suspend fun setBackupCount(n: Int) {
        store.edit { it[BACKUPS] = n.coerceIn(AppSettings.BACKUP_COUNT_RANGE) }
    }
    suspend fun setTheme(t: ThemeMode) {
        store.edit { it[THEME] = t.name }
    }
    suspend fun setProjectSort(s: ProjectSort) {
        store.edit { it[SORT] = s.name }
    }
    suspend fun setBackupMirrorUri(uri: String?) {
        store.edit { if (uri == null) it.remove(MIRROR) else it[MIRROR] = uri }
    }

    /** Adds [presetId] to the bookmarked text animations, or removes it if it is there (TXT-07). */
    suspend fun toggleAnimationBookmark(presetId: String) {
        store.edit { p ->
            val now = p[BOOKMARKS]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            p[BOOKMARKS] = (if (presetId in now) now - presetId else now + presetId).joinToString("\n")
        }
    }

    /** Adds [effectId] to the bookmarked video effects, or removes it if it is there (FX-03). */
    suspend fun toggleEffectBookmark(effectId: String) {
        store.edit { p ->
            val now = p[EFFECT_BOOKMARKS]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            p[EFFECT_BOOKMARKS] = (if (effectId in now) now - effectId else now + effectId).joinToString("\n")
        }
    }

    suspend fun setShowPreviewSpeed(on: Boolean) {
        store.edit { it[PREVIEW_SPEED] = if (on) 1 else 0 }
    }

    suspend fun setPreviewResolution(r: PreviewResolution) {
        store.edit { it[PREVIEW_RES] = r.name }
    }
    suspend fun setProxyMode(m: ProxyMode) {
        store.edit { it[PROXY_MODE] = m.name }
    }
    suspend fun setProxyQuality(q: ProxyQuality) {
        store.edit { it[PROXY_QUALITY] = q.name }
    }
    suspend fun setHardwareAcceleration(on: Boolean) {
        store.edit { it[HARDWARE] = if (on) 1 else 0 }
    }

    suspend fun setAiThreads(n: Int) {
        store.edit { it[AI_THREADS] = n }
    }
    suspend fun setCaptionLanguage(code: String) {
        store.edit { it[CAPTION_LANGUAGE] = code }
    }
    suspend fun setAiPrecision(p: ModelPrecision) {
        store.edit { it[AI_PRECISION] = p.name }
    }
    /** Makes model [modelId] the default for [task] (SET-07); null goes back to the newest model. */
    suspend fun setAiDefaultModel(task: AiTask, modelId: String?) {
        store.edit { p ->
            val now = decodeAiDefaults(p[AI_DEFAULTS]).toMutableMap()
            if (modelId == null) now.remove(task) else now[task] = modelId
            p[AI_DEFAULTS] = now.entries.joinToString("\n") { "${it.key.name}=${it.value}" }
        }
    }

    private fun decodeAiDefaults(raw: String?): Map<AiTask, String> = raw?.split('\n').orEmpty().mapNotNull { line ->
        val task = AiTask.entries.firstOrNull { it.name == line.substringBefore('=') } ?: return@mapNotNull null
        val id = line.substringAfter('=', "").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        task to id
    }.toMap()

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        val aspect = runCatching { AspectRatio(p[ASPECT_W]!!, p[ASPECT_H]!!) }.getOrNull()
            ?.takeIf { it in AspectRatio.PRESETS } ?: d.defaultAspect
        val exportFps = runCatching { FrameRate(p[EXPORT_FPS_NUM]!!, p[EXPORT_FPS_DEN]!!) }.getOrNull()
            ?.takeIf { it in ExportDefaults.FRAME_RATES }
        return AppSettings(
            defaultAspect = aspect,
            defaultOriginal = p[ORIGINAL]?.let { it != 0 } ?: d.defaultOriginal,
            defaultBackground = p[BACKGROUND]?.let { com.vedit.core.model.CanvasColor.opaque(it) } ?: d.defaultBackground,
            autosaveIntervalSec = p[AUTOSAVE]?.takeIf { it in AppSettings.AUTOSAVE_INTERVALS_SEC } ?: d.autosaveIntervalSec,
            backupCount = p[BACKUPS]?.takeIf { it in AppSettings.BACKUP_COUNT_RANGE } ?: d.backupCount,
            theme = p[THEME]?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: d.theme,
            backupMirrorUri = p[MIRROR],
            projectSort = p[SORT]?.let { n -> ProjectSort.entries.firstOrNull { it.name == n } } ?: d.projectSort,
            exportDefaults = ExportDefaults(
                resolution = p[EXPORT_RES]?.let { n -> ExportResolution.entries.firstOrNull { it.name == n } },
                frameRate = exportFps,
                quality = p[EXPORT_QUALITY]?.let { n -> ExportQuality.entries.firstOrNull { it.name == n } } ?: d.exportDefaults.quality,
                location = p[EXPORT_LOCATION]?.let { n -> ExportLocation.entries.firstOrNull { it.name == n } } ?: d.exportDefaults.location,
                codec = p[EXPORT_CODEC]?.let { n -> VideoCodec.entries.firstOrNull { it.name == n } } ?: d.exportDefaults.codec,
            ),
            // Ids of presets this version doesn't have are kept in the file but not listed.
            animationBookmarks = p[BOOKMARKS]?.split('\n')?.filter { TextAnimPresets.byId(it) != null }.orEmpty(),
            effectBookmarks = p[EFFECT_BOOKMARKS]?.split('\n')?.filter { EffectRegistry.byId(it) != null }.orEmpty(),
            showPreviewSpeed = p[PREVIEW_SPEED] == 1,
            previewResolution = p[PREVIEW_RES]?.let { n -> PreviewResolution.entries.firstOrNull { it.name == n } } ?: d.previewResolution,
            proxyMode = p[PROXY_MODE]?.let { n -> ProxyMode.entries.firstOrNull { it.name == n } } ?: d.proxyMode,
            proxyQuality = p[PROXY_QUALITY]?.let { n -> ProxyQuality.entries.firstOrNull { it.name == n } } ?: d.proxyQuality,
            hardwareAcceleration = p[HARDWARE]?.let { it != 0 } ?: d.hardwareAcceleration,
            aiThreads = p[AI_THREADS]?.takeIf { it in AppSettings.AI_THREADS } ?: d.aiThreads,
            aiPrecision = p[AI_PRECISION]?.let { n -> ModelPrecision.entries.firstOrNull { it.name == n } } ?: d.aiPrecision,
            aiDefaultModels = decodeAiDefaults(p[AI_DEFAULTS]),
            captionLanguage = p[CAPTION_LANGUAGE] ?: d.captionLanguage,
        )
    }

    private companion object {
        val ASPECT_W = intPreferencesKey("default_aspect_w")
        val ASPECT_H = intPreferencesKey("default_aspect_h")
        val ORIGINAL = intPreferencesKey("default_aspect_original")
        val BACKGROUND = intPreferencesKey("default_background_argb")
        // "default_short_side" and "default_fps_*" (new-project defaults before Part D) are no longer read.
        val EXPORT_RES = stringPreferencesKey("export_resolution")
        val EXPORT_FPS_NUM = intPreferencesKey("export_fps_num")
        val EXPORT_FPS_DEN = intPreferencesKey("export_fps_den")
        val EXPORT_QUALITY = stringPreferencesKey("export_quality")
        val EXPORT_LOCATION = stringPreferencesKey("export_location")
        val EXPORT_CODEC = stringPreferencesKey("export_codec")
        val AUTOSAVE = intPreferencesKey("autosave_interval_sec")
        val BACKUPS = intPreferencesKey("backup_count")
        val THEME = stringPreferencesKey("theme")
        val MIRROR = stringPreferencesKey("backup_mirror_uri")
        val SORT = stringPreferencesKey("project_sort")
        val BOOKMARKS = stringPreferencesKey("text_animation_bookmarks")
        val EFFECT_BOOKMARKS = stringPreferencesKey("effect_bookmarks")
        val PREVIEW_SPEED = intPreferencesKey("show_preview_speed")
        val PREVIEW_RES = stringPreferencesKey("preview_resolution")
        val PROXY_MODE = stringPreferencesKey("proxy_mode")
        val PROXY_QUALITY = stringPreferencesKey("proxy_quality")
        val HARDWARE = intPreferencesKey("hardware_acceleration")
        val AI_THREADS = intPreferencesKey("ai_threads")
        val AI_PRECISION = stringPreferencesKey("ai_precision")
        val AI_DEFAULTS = stringPreferencesKey("ai_default_models")
        val CAPTION_LANGUAGE = stringPreferencesKey("caption_language")
    }
}
