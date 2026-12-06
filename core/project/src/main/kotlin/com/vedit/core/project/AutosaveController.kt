package com.vedit.core.project

import com.vedit.core.model.VLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface AutosaveState {
    data object Idle : AutosaveState
    data object Dirty : AutosaveState
    data object Saving : AutosaveState
    data class Saved(val atMs: Long) : AutosaveState
    data class Failed(val message: String) : AutosaveState
}

/**
 * Autosave (PRJ-04): a save runs [debounceMs] after the last edit, every [intervalMs] while there are
 * unsaved edits, and whenever [flush] is called (for example from `onStop`). Saves never overlap.
 */
class AutosaveController(
    private val scope: CoroutineScope,
    private val debounceMs: Long,
    private val intervalMs: () -> Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val save: suspend () -> Unit,
) {
    private val mutex = Mutex()
    private var editVersion = 0L
    private var savedVersion = 0L
    private var debounceJob: Job? = null
    private var intervalJob: Job? = null
    private val _state = MutableStateFlow<AutosaveState>(AutosaveState.Idle)
    val state: StateFlow<AutosaveState> = _state.asStateFlow()

    val hasUnsavedChanges: Boolean get() = synchronized(this) { editVersion != savedVersion }

    fun start() {
        if (intervalJob?.isActive == true) return
        intervalJob = scope.launch {
            while (isActive) {
                delay(intervalMs().coerceAtLeast(MIN_INTERVAL_MS))
                saveIfDirty()
            }
        }
    }

    fun stop() {
        intervalJob?.cancel()
        debounceJob?.cancel()
    }

    fun markDirty() {
        synchronized(this) { editVersion++ }
        _state.value = AutosaveState.Dirty
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            saveIfDirty()
        }
    }

    /** Saves now if there are unsaved edits. Returns true if everything is saved afterwards. */
    suspend fun flush(): Boolean {
        saveIfDirty()
        return !hasUnsavedChanges
    }

    private suspend fun saveIfDirty() = mutex.withLock {
        val version = synchronized(this) { editVersion }
        if (version == savedVersion) return@withLock
        _state.value = AutosaveState.Saving
        try {
            save()
            synchronized(this) { savedVersion = version }
            _state.value = if (hasUnsavedChanges) AutosaveState.Dirty else AutosaveState.Saved(clock())
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            VLog.e(TAG, "Autosave failed", e)
            _state.value = AutosaveState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        private const val TAG = "Autosave"
        const val MIN_INTERVAL_MS = 5_000L
    }
}
