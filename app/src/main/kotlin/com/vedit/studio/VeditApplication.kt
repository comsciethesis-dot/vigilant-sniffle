package com.vedit.studio

import android.app.Application
import android.content.ComponentCallbacks2
import com.vedit.core.data.BackupMirror
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.RecoveryRepository
import com.vedit.core.data.di.ApplicationScope
import com.vedit.core.data.log.FileLogSink
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.VLog
import com.vedit.core.model.perf.CodecPreference
import com.vedit.core.project.BackupManager
import com.vedit.core.ui.ThumbnailMemoryCache
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class VeditApplication : Application() {
    @Inject lateinit var logSink: FileLogSink
    @Inject lateinit var recovery: RecoveryRepository
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var backups: BackupManager
    @Inject lateinit var mirror: BackupMirror
    @Inject lateinit var settings: SettingsRepository
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val _startupDone = MutableStateFlow(false)
    /** True once crash detection and the index rebuild have run; the UI waits for this. */
    val startupDone: StateFlow<Boolean> = _startupDone.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        VLog.install(logSink)
        // The AI engine (Milestone 7) runs in its own process ":ai", which starts this class too. It only needs the
        // log there: no project, index, backup or settings work may run in a second process.
        if (getProcessName() != packageName) {
            installCrashLogger()
            VLog.i(TAG, "Process ${getProcessName()} start ${BuildConfig.VERSION_NAME}")
            return
        }
        installCrashLogger()
        VLog.i(TAG, "Start ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        mirror.install(backups)
        appScope.launch {
            try {
                // Order matters: read the unclean-shutdown markers before anything can open a project.
                recovery.detectAtLaunch()
                // The Room index is derived data; keep it in step with the manifests on disk (PRJ-17).
                projects.rebuildIndex()
            } catch (e: Exception) {
                VLog.e(TAG, "Startup tasks failed", e)
            } finally {
                _startupDone.value = true
            }
        }
        appScope.launch {
            // Settings › Preview › Hardware acceleration (SET-05): read by every video decoder and encoder choice.
            settings.settings.map { it.hardwareAcceleration }.distinctUntilChanged().collect { CodecPreference.hardware = it }
        }
        appScope.launch {
            // When the owner changes the backup count, trim existing backups to it.
            settings.settings.map { it.backupCount }.distinctUntilChanged().drop(1).collect { projects.applyBackupCount(it) }
        }
    }

    /** Thumbnail bitmaps are only a cache of files on disk; let them go when Android needs memory. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (getProcessName() != packageName) return
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) ThumbnailMemoryCache.clear()
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            VLog.e(TAG, "Uncaught exception on ${thread.name}", error)
            previous?.uncaughtException(thread, error)
        }
    }

    private companion object {
        const val TAG = "App"
    }
}
