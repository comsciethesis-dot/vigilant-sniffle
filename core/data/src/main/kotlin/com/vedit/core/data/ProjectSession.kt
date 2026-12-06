package com.vedit.core.data

import com.vedit.core.project.AutosaveController
import com.vedit.core.project.AutosaveState
import com.vedit.core.project.ProjectManifest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * An open project. Edits are pure functions on the manifest; each one marks the session dirty and
 * autosave persists it (debounced, on an interval, and on [flush]).
 */
class ProjectSession internal constructor(
    initial: ProjectManifest,
    /** Name of the backup used to open the project, if its manifest was damaged. */
    val recoveredFromBackup: String?,
    private val scope: CoroutineScope,
    intervalMs: () -> Long,
    private val persist: suspend (ProjectManifest) -> ProjectManifest,
) {
    val id: String = initial.id
    private val _manifest = MutableStateFlow(initial)
    val manifest: StateFlow<ProjectManifest> = _manifest.asStateFlow()

    private val autosave = AutosaveController(scope, DEBOUNCE_MS, intervalMs) { save() }
    val saveState: StateFlow<AutosaveState> = autosave.state

    internal fun start() = autosave.start()

    /** Applies [transform] to the manifest and schedules an autosave if anything changed. */
    fun update(transform: (ProjectManifest) -> ProjectManifest) {
        var changed = false
        _manifest.update { old -> transform(old).also { changed = it != old } }
        if (changed) autosave.markDirty()
    }

    /** Saves pending edits now. Returns true if everything is on disk. */
    suspend fun flush(): Boolean = autosave.flush()

    internal fun dispose() {
        autosave.stop()
        scope.cancel()
    }

    private suspend fun save() {
        val snapshot = _manifest.value
        val saved = persist(snapshot)
        _manifest.update { current -> if (current == snapshot) saved else current.copy(modifiedAtMs = saved.modifiedAtMs) }
    }

    companion object {
        const val DEBOUNCE_MS = 1_500L
    }
}
