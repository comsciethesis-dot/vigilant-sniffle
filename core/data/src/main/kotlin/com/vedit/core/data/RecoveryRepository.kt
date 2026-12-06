package com.vedit.core.data

import com.vedit.core.data.di.IoDispatcher
import com.vedit.core.model.VLog
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.SessionMarkers
import com.vedit.core.project.newestValidSave
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A project that was open when the app last stopped unexpectedly (PRJ-15). */
data class RecoveryOffer(
    val projectId: String,
    val projectName: String?,
    val savedAtMs: Long?,
    /** Backup file that holds the newest valid save, or null if it is the project file itself. */
    val backupFileName: String?,
) {
    val hasValidSave: Boolean get() = projectName != null
}

@Singleton
class RecoveryRepository @Inject constructor(
    private val markers: SessionMarkers,
    private val store: ProjectStore,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val _offers = MutableStateFlow<List<RecoveryOffer>>(emptyList())
    val offers: StateFlow<List<RecoveryOffer>> = _offers.asStateFlow()
    private var detected = false

    /** Call once per process, before any project is opened. */
    suspend fun detectAtLaunch() = withContext(io) {
        if (detected) return@withContext
        detected = true
        val ids = markers.takeUncleanProjects()
        _offers.value = ids.filter { runCatching { store.exists(it) }.getOrDefault(false) }.map { id ->
            val save = store.newestValidSave(id)
            RecoveryOffer(id, save?.manifest?.name, save?.savedAtMs, save?.backupFileName)
        }
        if (ids.isNotEmpty()) VLog.w(TAG, "Unclean shutdown detected for projects $ids")
    }

    fun dismiss(projectId: String) = _offers.update { list -> list.filterNot { it.projectId == projectId } }

    private companion object {
        const val TAG = "Recovery"
    }
}
