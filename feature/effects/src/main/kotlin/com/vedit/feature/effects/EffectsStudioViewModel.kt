package com.vedit.feature.effects

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.core.data.EffectRequests
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.MediaItem
import com.vedit.core.model.VLog
import com.vedit.core.model.effect.EffectDef
import com.vedit.engine.media.MediaProber
import com.vedit.engine.media.ProbeResult
import com.vedit.engine.render.RenderSnapshot
import com.vedit.engine.render.text.AnimTilePreviews
import com.vedit.engine.render.text.EffectTileSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The picked video or photo of "Try on my video": none, being read, ready, or why it can't be used. */
sealed interface TryOnState {
    data object None : TryOnState
    data object Reading : TryOnState
    data class Ready(val item: MediaItem) : TryOnState
    data class Failed(val message: String) : TryOnState
}

/**
 * Effects Studio (UI-07, FX-03): bookmarks shared with the editor's Effects panel, the large moving tiles, "Try on my
 * video" (an in-memory preview of a picked video; nothing is imported or added) and "Add to project" (hands the
 * effect to the editor, which adds it at the playhead of the last opened project).
 */
@HiltViewModel
class EffectsStudioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val requests: EffectRequests,
    private val projects: ProjectRepository,
) : ViewModel() {
    /** Where the tiles come from; tests put a stand-in here. */
    internal var tiles: EffectTileSource? = null
    fun tileSource(): EffectTileSource = tiles ?: AnimTilePreviews.get(context).also { tiles = it }

    /** Reads a picked file; tests put a stand-in here. */
    internal var prober: (Uri) -> ProbeResult = { MediaProber(context.contentResolver).probe(it) }

    val bookmarks: StateFlow<List<String>> = settings.settings.map { it.effectBookmarks }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _tryOn = MutableStateFlow<TryOnState>(TryOnState.None)
    val tryOn: StateFlow<TryOnState> = _tryOn.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var player: TryOnPlayer? = null
    /** The renderer of the try-on preview, made when first shown. */
    fun player(): TryOnPlayer = player ?: TryOnPlayer(context).also { player = it }

    fun toggleBookmark(def: EffectDef) {
        viewModelScope.launch {
            settings.toggleEffectBookmark(def.id)
            val on = def.id in settings.current().effectBookmarks
            _message.value = if (on) "Bookmarked \"${def.name}\"." else "Removed \"${def.name}\" from bookmarks."
        }
    }

    /** A video or photo picked for "Try on my video"; null when the picker was closed without one. */
    fun tryOn(uri: Uri?) {
        uri ?: return
        _tryOn.value = TryOnState.Reading
        viewModelScope.launch {
            val probe = withContext(Dispatchers.IO) {
                runCatching { prober(uri) }.getOrElse { ProbeResult.Unsupported("The file", it.message ?: it.javaClass.simpleName) }
            }
            _tryOn.value = TryOn.item(uri.toString(), probe).fold({ TryOnState.Ready(it) }, { TryOnState.Failed(it.message ?: "The file can't be used.") })
        }
    }

    fun clearTryOn() { _tryOn.value = TryOnState.None }

    /** The try-on timeline with [effectId], or the reason it can't be built (shown to the owner). */
    fun snapshot(item: MediaItem, effectId: String): Result<RenderSnapshot> = TryOn.snapshot(item, effectId)

    /**
     * "Add to project": hands [def] to the editor, which adds it at the last project's playhead, then [openEditor].
     * With no project yet, says so instead.
     */
    fun addToProject(def: EffectDef, openEditor: () -> Unit) {
        viewModelScope.launch {
            val last = runCatching { projects.lastOpenedId() }.getOrNull()
            if (last == null) {
                _message.value = "There is no project to add it to yet. Create a project on the Projects screen first."
                return@launch
            }
            VLog.i(TAG, "Add to project: ${def.id}")
            requests.request(def.id)
            openEditor()
        }
    }

    fun dismissMessage() { _message.value = null }

    override fun onCleared() {
        player?.shutdown()
        player = null
    }

    private companion object { const val TAG = "EffectsStudio" }
}
