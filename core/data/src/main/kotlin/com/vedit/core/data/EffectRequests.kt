package com.vedit.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Effects Studio's "Add to project" (UI-07): the effect waits here until the editor, opened on the last project,
 * adds it at its playhead and takes it ([take]). Kept in memory only: it is a hand-over between two screens.
 */
@Singleton
class EffectRequests @Inject constructor() {
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun request(effectId: String) { _pending.value = effectId }

    /** The waiting effect id, once; null when none waits. */
    fun take(): String? = _pending.value.also { _pending.value = null }

    @Volatile private var lastPlayhead: Pair<String, Long>? = null

    /** The editor noting where its playhead was when it closed, so "Add to project" lands there. */
    fun notePlayhead(projectId: String, us: Long) { lastPlayhead = projectId to us }

    /** Where [projectId]'s playhead was when the editor last closed, or null. */
    fun playheadOf(projectId: String): Long? = lastPlayhead?.takeIf { it.first == projectId }?.second
}
