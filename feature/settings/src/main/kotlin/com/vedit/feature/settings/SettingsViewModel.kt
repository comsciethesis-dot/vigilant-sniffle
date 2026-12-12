package com.vedit.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.core.data.AppInfo
import com.vedit.core.data.BackupMirror
import com.vedit.core.data.MirrorStatus
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.StorageRepository
import com.vedit.core.data.StorageUsage
import com.vedit.core.data.log.FileLogSink
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.data.settings.ThemeMode
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.Formatting
import com.vedit.core.model.ExportLocation
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.FrameRate
import com.vedit.core.model.VLog
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.proxy.ProxyMode
import com.vedit.core.model.proxy.ProxyQuality
import com.vedit.engine.media.proxy.ProxyStore
import com.vedit.core.ui.ThumbnailMemoryCache
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val storage: StorageRepository,
    private val projects: ProjectRepository,
    private val sessions: ProjectSessionManager,
    private val mirror: BackupMirror,
    private val logs: FileLogSink,
    val appInfo: AppInfo,
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val mirrorStatus: StateFlow<MirrorStatus> = mirror.status
    private val _usage = MutableStateFlow<StorageUsage?>(null)
    val usage: StateFlow<StorageUsage?> = _usage.asStateFlow()
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    // Declared before init: init starts a job that reads them, and it can run before the rest of the
    // class is initialised (found by SettingsAccessibilityTest: a NullPointerException on proxyStore).
    private val proxyStore = ProxyStore(context)
    private val _proxyBytes = MutableStateFlow<Long?>(null)
    /** Space used by proxy files (PRV-08), or null while measuring. */
    val proxyBytes: StateFlow<Long?> = _proxyBytes.asStateFlow()

    init {
        refreshUsage()
        refreshProxyBytes()
    }

    fun refreshUsage() = viewModelScope.launch { _usage.value = runCatching { storage.usage() }.getOrNull() }
    fun dismissMessage() { _message.value = null }

    fun setAspect(a: AspectRatio) = viewModelScope.launch { settingsRepository.setDefaultAspect(a) }
    fun setOriginal() = viewModelScope.launch { settingsRepository.setDefaultOriginal() }
    fun setExportResolution(r: ExportResolution?) = viewModelScope.launch { settingsRepository.setExportResolution(r) }
    fun setExportFrameRate(f: FrameRate?) = viewModelScope.launch { settingsRepository.setExportFrameRate(f) }
    fun setExportQuality(q: ExportQuality) = viewModelScope.launch { settingsRepository.setExportQuality(q) }
    fun setExportLocation(l: ExportLocation) = viewModelScope.launch { settingsRepository.setExportLocation(l) }
    fun setExportCodec(c: VideoCodec) = viewModelScope.launch { settingsRepository.setExportCodec(c) }
    fun setAutosave(sec: Int) = viewModelScope.launch { settingsRepository.setAutosaveInterval(sec) }
    fun setTheme(t: ThemeMode) = viewModelScope.launch { settingsRepository.setTheme(t) }
    fun setAiThreads(n: Int) = viewModelScope.launch { settingsRepository.setAiThreads(n) }
    fun setAiPrecision(p: com.vedit.core.model.ai.ModelPrecision) = viewModelScope.launch { settingsRepository.setAiPrecision(p) }
    fun setShowPreviewSpeed(on: Boolean) { viewModelScope.launch { settingsRepository.setShowPreviewSpeed(on) } }
    fun setPreviewResolution(r: PreviewResolution) { viewModelScope.launch { settingsRepository.setPreviewResolution(r) } }
    fun setProxyMode(m: ProxyMode) { viewModelScope.launch { settingsRepository.setProxyMode(m) } }
    fun setProxyQuality(q: ProxyQuality) { viewModelScope.launch { settingsRepository.setProxyQuality(q) } }
    fun setHardwareAcceleration(on: Boolean) { viewModelScope.launch { settingsRepository.setHardwareAcceleration(on) } }


    fun refreshProxyBytes() = viewModelScope.launch { _proxyBytes.value = withContext(Dispatchers.IO) { proxyStore.totalBytes() } }

    /** Deletes every proxy file; the preview then decodes the originals until proxies are made again. */
    fun clearProxies() = work("Deleting proxy files…") {
        val freed = withContext(Dispatchers.IO) { proxyStore.clear() }
        _message.value = "Freed ${Formatting.bytes(freed)}. Proxies are made again when a project needs them (Automatic) or when you ask."
        refreshProxyBytes()
        refreshUsage()
    }

    /** Stores the backup count and trims every project's backups to it right away (SET-02, PRJ-14). */
    fun setBackupCount(n: Int) = work("Applying backup count…") {
        settingsRepository.setBackupCount(n)
        projects.applyBackupCount(n)
        refreshUsage()
    }

    fun chooseMirrorFolder(uri: Uri) = work("Mirroring backups…") {
        val n = mirror.setFolder(uri)
        _message.value = "Backup folder set. $n project(s) mirrored."
    }

    fun mirrorNow() = work("Mirroring backups…") {
        sessions.current.value?.flush()
        val n = mirror.mirrorAll()
        _message.value = "$n project(s) mirrored."
    }

    fun stopMirroring() = work("Updating…") {
        mirror.clearFolder()
        _message.value = "Backups are no longer mirrored. Files already in the folder were left there."
    }

    fun clearCache() = work("Clearing cache…") {
        val freed = storage.clearCacheAndTemp()
        _message.value = "Freed ${Formatting.bytes(freed)}."
        refreshUsage()
    }

    fun clearThumbnails() = work("Clearing thumbnails…") {
        val freed = storage.clearThumbnails()
        ThumbnailMemoryCache.clear()
        _message.value = "Freed ${Formatting.bytes(freed)}. Thumbnails are recreated when each project's media is shown."
        refreshUsage()
    }

    fun rebuildIndex() = work("Rebuilding project list…") {
        sessions.close()
        val n = projects.rebuildIndex()
        _message.value = "Project list rebuilt from $n project file(s)."
    }

    fun exportLogs(target: Uri) = work("Exporting log…") {
        withContext(Dispatchers.IO) {
            VLog.i(TAG, "Log exported by the owner")
            val out = context.contentResolver.openOutputStream(target, "wt") ?: error("The chosen location cannot be written.")
            out.use { o ->
                o.write("VEDIT Studio ${appInfo.versionName} (${appInfo.versionCode}) log\n\n".toByteArray())
                logs.files().forEach { f -> f.inputStream().use { it.copyTo(o) } }
            }
        }
        _message.value = "Log exported. It stays wherever you saved it; nothing is uploaded."
    }

    fun clearLogs() = work("Clearing log…") {
        withContext(Dispatchers.IO) { logs.clear() }
        _message.value = "Log cleared."
        refreshUsage()
    }

    private fun work(label: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = label
            try {
                block()
            } catch (e: Exception) {
                VLog.e(TAG, "$label failed", e)
                _message.value = "$label failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    private companion object {
        const val TAG = "SettingsVM"
    }
}
