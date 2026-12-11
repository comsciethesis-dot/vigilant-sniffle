package com.vedit.core.data

import com.vedit.core.project.Recordings
import com.vedit.core.data.di.ApplicationScope
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.VLog
import com.vedit.core.project.LoadResult
import com.vedit.core.project.SessionMarkers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

sealed interface OpenResult {
    data class Opened(val session: ProjectSession) : OpenResult
    data class Failed(val message: String) : OpenResult
}

/** Owns the one open project (PRJ-02) and its autosave, backups and unclean-shutdown marker. */
@Singleton
class ProjectSessionManager @Inject constructor(
    private val repository: ProjectRepository,
    settingsRepository: SettingsRepository,
    private val markers: SessionMarkers,
    @ApplicationScope private val appScope: CoroutineScope,
) {
    private val settings: StateFlow<AppSettings> =
        settingsRepository.settings.stateIn(appScope, SharingStarted.Eagerly, AppSettings())
    private val mutex = Mutex()
    private val _current = MutableStateFlow<ProjectSession?>(null)
    val current: StateFlow<ProjectSession?> = _current.asStateFlow()

    suspend fun open(id: String): OpenResult = mutex.withLock {
        _current.value?.let { if (it.id == id) return OpenResult.Opened(it) }
        closeLocked()
        val loaded = when (val r = repository.load(id)) {
            is LoadResult.Failed -> return OpenResult.Failed(r.message)
            is LoadResult.Loaded -> r
        }
        val keep = settings.value.backupCount
        try {
            // Snapshot of the state as it was before this session, at most once per interval.
            repository.backupIfDue(id, keep, BACKUP_INTERVAL_MS)
        } catch (e: Exception) {
            VLog.w(TAG, "Backup on open failed for $id", e)
        }
        // Voiceovers point at this project's own recordings folder (AUD-07), wherever the project came from.
        val relocated = Recordings.relocateCopies(Recordings.relocate(loaded.manifest, repository.recordingsDir(id)), repository.mediaDir(id))
        val opened = repository.save(relocated.copy(lastOpenedAtMs = System.currentTimeMillis()))
        markers.markOpen(id)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = ProjectSession(
            initial = opened,
            recoveredFromBackup = loaded.recoveredFromBackup,
            scope = scope,
            intervalMs = { settings.value.autosaveIntervalSec * 1000L },
        ) { manifest ->
            val saved = repository.save(manifest)
            try {
                repository.backupIfDue(id, settings.value.backupCount, BACKUP_INTERVAL_MS)
            } catch (e: Exception) {
                VLog.w(TAG, "Periodic backup failed for $id", e)
            }
            saved
        }
        session.start()
        _current.value = session
        VLog.i(TAG, "Opened project $id")
        OpenResult.Opened(session)
    }

    /** Saves and closes the open project. */
    suspend fun close() = mutex.withLock { closeLocked() }

    /** Closes the session for [id] without saving, for example because the project was deleted. */
    suspend fun discard(id: String) = mutex.withLock {
        _current.value?.takeIf { it.id == id }?.let {
            it.dispose()
            markers.markClosed(id)
            _current.value = null
        }
    }

    /** App left the foreground (`onStop`): save now; once saved, the session no longer counts as at risk. */
    fun onAppStopped() {
        val session = _current.value ?: return
        appScope.launch {
            withContext(NonCancellable) {
                if (session.flush()) markers.markClosed(session.id)
            }
        }
    }

    /** App returned to the foreground: the open project is at risk again until the next clean stop. */
    fun onAppStarted() {
        _current.value?.let { markers.markOpen(it.id) }
    }

    private suspend fun closeLocked() {
        val session = _current.value ?: return
        withContext(NonCancellable) { session.flush() }
        session.dispose()
        markers.markClosed(session.id)
        _current.value = null
        VLog.i(TAG, "Closed project ${session.id}")
    }

    companion object {
        private const val TAG = "Session"
        /** Minimum time between automatic backups of one project. */
        const val BACKUP_INTERVAL_MS = 5 * 60 * 1000L
    }
}
