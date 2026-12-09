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
}
