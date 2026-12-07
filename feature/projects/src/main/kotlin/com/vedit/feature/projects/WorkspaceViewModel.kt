package com.vedit.feature.projects

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.core.data.BackupMirror
import com.vedit.core.data.MirrorStatus
import com.vedit.core.data.OpenResult
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSession
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.di.ApplicationScope
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.project.BackupInfo
import com.vedit.core.project.ProjectStore
import com.vedit.core.ui.formatDateTime
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface WorkspaceState {
    data object Loading : WorkspaceState
    data class Failed(val message: String) : WorkspaceState
    data class Ready(val session: ProjectSession) : WorkspaceState
}

/** Opens a project (PRJ-02) and serves its settings (PRJ-11) and backups (PRJ-14) tabs. */
@HiltViewModel
class WorkspaceViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val sessions: ProjectSessionManager,
    private val repository: ProjectRepository,
    settingsRepository: SettingsRepository,
    mirror: BackupMirror,
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    val projectId: String = checkNotNull(savedState["projectId"])

    private val _state = MutableStateFlow<WorkspaceState>(WorkspaceState.Loading)
    val state: StateFlow<WorkspaceState> = _state.asStateFlow()
    private val _backups = MutableStateFlow<List<BackupInfo>>(emptyList())
    val backups: StateFlow<List<BackupInfo>> = _backups.asStateFlow()
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val mirrorStatus: StateFlow<MirrorStatus> = mirror.status

    init {
        open()
    }

    fun open() {
        _state.value = WorkspaceState.Loading
        viewModelScope.launch {
            _state.value = when (val r = sessions.open(projectId)) {
                is OpenResult.Opened -> {
                    r.session.recoveredFromBackup?.let {
                        _message.value = "The project file was damaged, so the newest valid backup ($it) was opened. The damaged file was kept beside it."
                    }
                    WorkspaceState.Ready(r.session)
                }
                is OpenResult.Failed -> WorkspaceState.Failed(r.message)
            }
            loadBackups()
        }
    }

    private fun session(): ProjectSession? = (_state.value as? WorkspaceState.Ready)?.session

    fun rename(name: String) = session()?.update { it.copy(name = ProjectStore.cleanName(name)) }
    fun setFolder(folder: String?) = session()?.update { it.copy(folder = folder?.trim()?.ifEmpty { null }) }
    fun updateSettings(settings: ProjectSettings) {
        val s = session() ?: return
        val before = s.manifest.value
        when (val r = s.changeSettings(settings)) {
            is EditResult.Rejected -> _message.value = r.reason
            is EditResult.Applied -> if (!before.settings.frameRate.isEquivalentTo(settings.frameRate) && !before.timeline.isEmpty) {
                _message.value = "Clips were moved to the nearest ${settings.frameRate.label} fps frames. Undo history was cleared."
            }
        }
    }
    fun dismissMessage() { _message.value = null }

    fun loadBackups() = viewModelScope.launch {
        _backups.value = runCatching { repository.listBackups(projectId) }.getOrElse { emptyList() }
    }

    fun backupNow() = viewModelScope.launch {
        _busy.value = "Backing up…"
        try {
            session()?.flush()
            repository.backupNow(projectId, settings.value.backupCount)
            _message.value = "Backup created."
        } catch (e: Exception) {
            VLog.e(TAG, "Backup failed", e)
            _message.value = "Backup failed: ${e.message}"
        } finally {
            _busy.value = null
            loadBackups()
        }
    }

    fun restore(backup: BackupInfo) = viewModelScope.launch {
        _busy.value = "Restoring backup…"
        try {
            sessions.close()
            repository.restoreBackup(projectId, backup.fileName, settings.value.backupCount)
            when (val r = sessions.open(projectId)) {
                is OpenResult.Opened -> {
                    _state.value = WorkspaceState.Ready(r.session)
                    _message.value = "Restored the backup from ${formatDateTime(backup.createdAtMs)}. The state before restoring was saved as a backup."
                }
                is OpenResult.Failed -> _state.value = WorkspaceState.Failed(r.message)
            }
        } catch (e: Exception) {
            VLog.e(TAG, "Restore failed", e)
            _message.value = "Restore failed: ${e.message}. The project was not changed."
            if (session() == null || sessions.current.value == null) open()
        } finally {
            _busy.value = null
            loadBackups()
        }
    }

    override fun onCleared() {
        // Leaving the workspace saves and closes the project, even though this ViewModel is gone.
        appScope.launch { sessions.close() }
    }

    private companion object {
        const val TAG = "WorkspaceVM"
    }
}
