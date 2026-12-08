package com.vedit.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vedit.core.data.ProjectSort
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.FrameRate
import com.vedit.core.model.Resolution
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** App settings in DataStore (SET-01, SET-02, SET-04, PRJ-19). Invalid stored values fall back to defaults. */
@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = store.data.map { p -> read(p) }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setDefaultAspect(a: AspectRatio) {
        store.edit { it[ASPECT_W] = a.width; it[ASPECT_H] = a.height; it[ORIGINAL] = 0 }
    }
    /** Original: new projects take the shape of their first video or photo. */
    suspend fun setDefaultOriginal() {
        store.edit { it[ORIGINAL] = 1 }
    }
    suspend fun setDefaultShortSide(s: Int) {
        store.edit { it[SHORT_SIDE] = s }
    }
    suspend fun setDefaultFrameRate(f: FrameRate) {
        store.edit { it[FPS_NUM] = f.numerator; it[FPS_DEN] = f.denominator }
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

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        val aspect = runCatching { AspectRatio(p[ASPECT_W]!!, p[ASPECT_H]!!) }.getOrNull()
            ?.takeIf { it in AspectRatio.PRESETS } ?: d.defaultAspect
        val fps = runCatching { FrameRate(p[FPS_NUM]!!, p[FPS_DEN]!!) }.getOrNull()
            ?.takeIf { it in FrameRate.PRESETS } ?: d.defaultFrameRate
        return AppSettings(
            defaultAspect = aspect,
            defaultOriginal = p[ORIGINAL]?.let { it != 0 } ?: d.defaultOriginal,
            defaultShortSide = p[SHORT_SIDE]?.takeIf { it in Resolution.SHORT_SIDE_PRESETS } ?: d.defaultShortSide,
            defaultFrameRate = fps,
            autosaveIntervalSec = p[AUTOSAVE]?.takeIf { it in AppSettings.AUTOSAVE_INTERVALS_SEC } ?: d.autosaveIntervalSec,
            backupCount = p[BACKUPS]?.takeIf { it in AppSettings.BACKUP_COUNT_RANGE } ?: d.backupCount,
            theme = p[THEME]?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: d.theme,
            backupMirrorUri = p[MIRROR],
            projectSort = p[SORT]?.let { n -> ProjectSort.entries.firstOrNull { it.name == n } } ?: d.projectSort,
        )
    }

    private companion object {
        val ASPECT_W = intPreferencesKey("default_aspect_w")
        val ASPECT_H = intPreferencesKey("default_aspect_h")
        val ORIGINAL = intPreferencesKey("default_aspect_original")
        val SHORT_SIDE = intPreferencesKey("default_short_side")
        val FPS_NUM = intPreferencesKey("default_fps_num")
        val FPS_DEN = intPreferencesKey("default_fps_den")
        val AUTOSAVE = intPreferencesKey("autosave_interval_sec")
        val BACKUPS = intPreferencesKey("backup_count")
        val THEME = stringPreferencesKey("theme")
        val MIRROR = stringPreferencesKey("backup_mirror_uri")
        val SORT = stringPreferencesKey("project_sort")
    }
}
