package com.vedit.feature.editor

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.core.data.OpenResult
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSession
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.di.ApplicationScope
import com.vedit.core.model.FrameMath
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.media.timeline.TimelineAssetCache
import com.vedit.feature.editor.timeline.ActiveDrag
import com.vedit.feature.editor.timeline.DragEdits
import com.vedit.feature.editor.timeline.Zoom
import com.vedit.feature.media.ImportFailure
import com.vedit.feature.media.ImportProgress
import com.vedit.feature.media.ImportReport
import com.vedit.feature.media.MediaLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** A message shown over the timeline: a refusal or failure ([error]), or a confirmation. */
data class EditorMessage(val text: String, val error: Boolean)

sealed interface EditorLoad {
    data object Loading : EditorLoad
    data object NoProject : EditorLoad
    data class Failed(val message: String) : EditorLoad
    data class Ready(val session: ProjectSession) : EditorLoad
}

/** Where the owner is looking and what is selected. Not part of the project file. */
data class EditorView(
    val playheadUs: Long = 0,
    val dpPerSecond: Double = Zoom.DEFAULT_DP_PER_SECOND,
    /** Explicitly selected clips; linked clips follow them in every edit (TL-25). */
    val selection: Set<String> = emptySet(),
    val selectedMarkerId: String? = null,
    val snapping: Boolean = true,
    val ripple: Boolean = false,
)

/**
 * The editor (UI-05). Opens the requested project, or the last one (UI-06), and turns the owner's
 * actions into the model's pure timeline edits through [ProjectSession.edit], which records undo and
 * autosaves. Refusals are shown exactly as the model words them.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class EditorViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    @ApplicationContext context: Context,
    private val sessions: ProjectSessionManager,
    private val repository: ProjectRepository,
    private val library: MediaLibrary,
    val assets: TimelineAssetCache,
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    private val _load = MutableStateFlow<EditorLoad>(EditorLoad.Loading)
    val load: StateFlow<EditorLoad> = _load.asStateFlow()
    private val _view = MutableStateFlow(EditorView())
    val view: StateFlow<EditorView> = _view.asStateFlow()
    private val _missing = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Media ids that cannot be read, with the reason (MED-09). */
    val missing: StateFlow<Map<String, String>> = _missing.asStateFlow()
    private val _message = MutableStateFlow<EditorMessage?>(null)
    val message: StateFlow<EditorMessage?> = _message.asStateFlow()
    private val _preview = MutableStateFlow<PreviewState>(PreviewState.Waiting)
    val preview: StateFlow<PreviewState> = _preview.asStateFlow()
    private val _previewPending = MutableStateFlow(false)
    /** True while the shown frame is not yet the one under the playhead. */
    val previewPending: StateFlow<Boolean> = _previewPending.asStateFlow()
    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()
    private val _importReport = MutableStateFlow<ImportReport?>(null)
    val importReport: StateFlow<ImportReport?> = _importReport.asStateFlow()

    internal val clipboard = ClipboardState()
    internal val actions = EditorActions(this)
    private val frames = PreviewFrames(context.contentResolver)

    val session: ProjectSession? get() = (_load.value as? EditorLoad.Ready)?.session
    private val sessionFlow = _load.map { (it as? EditorLoad.Ready)?.session }.distinctUntilChanged()

    init {
        open()
        // A backup restored in the project workspace replaces the session; follow it.
        viewModelScope.launch {
            sessions.current.collect { s ->
                val ready = _load.value as? EditorLoad.Ready ?: return@collect
                if (s != null && s.id == ready.session.id && s !== ready.session) _load.value = EditorLoad.Ready(s)
            }
        }
        // Missing-media check whenever the project's media list or links change (MED-09).
        viewModelScope.launch {
            sessionFlow.flatMapLatest { s -> s?.manifest?.map { m -> m.media.map { it.id to it.uri } } ?: emptyFlow() }
                .distinctUntilChanged()
                .collect {
                    val media = session?.manifest?.value?.media ?: return@collect
                    _missing.value = library.findMissing(media)
                    assets.retryFailed()
                }
        }
        // Waveforms and thumbnail strips for media on the timeline, made in the background (MED-15, TL-24).
        viewModelScope.launch {
            // The eviction count is part of the value so that dropped strips are requested again.
            combine(sessionFlow.flatMapLatest { it?.manifest ?: emptyFlow() }, _missing, assets.evictions) { m, miss, evictions ->
                val used = m.timeline.allClips().map { it.second.mediaId }.toSet()
                m.media.filter { it.id in used && it.id !in miss } to evictions
            }.distinctUntilChanged().collect { (items, _) -> assets.request(items) }
        }
        // The preview follows the playhead once scrubbing settles.
        viewModelScope.launch {
            combine(sessionFlow.flatMapLatest { it?.manifest ?: emptyFlow() }, _view.map { it.playheadUs }.distinctUntilChanged(), _missing) { m, p, miss ->
                PreviewRequest.at(m.timeline, FrameMath(m.settings.frameRate), p, m.media.associateBy { it.id }, miss.keys)
            }.distinctUntilChanged()
                .onEach { _previewPending.value = true }
                .debounce(PREVIEW_SETTLE_MS)
                .collectLatest { request ->
                    _preview.value = frames.render(request)
                    _previewPending.value = false
                }
        }
    }

    private fun open() {
        viewModelScope.launch {
            _load.value = EditorLoad.Loading
            val id = savedState.get<String>(ARG_PROJECT_ID) ?: sessions.current.value?.id ?: repository.lastOpenedId()
            if (id == null) {
                _load.value = EditorLoad.NoProject
                return@launch
            }
            savedState[ARG_PROJECT_ID] = id
            _load.value = when (val r = sessions.open(id)) {
                is OpenResult.Opened -> {
                    r.session.recoveredFromBackup?.let {
                        showMessage("The project file was damaged, so the newest valid backup ($it) was opened. The damaged file was kept beside it.")
                    }
                    EditorLoad.Ready(r.session)
                }
                is OpenResult.Failed -> EditorLoad.Failed(r.message)
            }
        }
    }

    fun retry() = open()

    /** The editor is visible again: if its project was closed elsewhere, reopen it. */
    fun onResume() {
        val ready = _load.value as? EditorLoad.Ready ?: return
        val current = sessions.current.value
        when {
            current === ready.session -> Unit
            current != null && current.id == ready.session.id -> _load.value = EditorLoad.Ready(current)
            else -> open()
        }
    }

    // ---- Edits -------------------------------------------------------------------------------

    /** Applies a pure timeline edit; a refusal is shown to the owner. Returns true if it was applied. */
    fun edit(op: (Timeline, FrameMath) -> EditResult): Boolean {
        val s = session ?: return false
        val fm = s.frameMath
        return when (val r = s.edit { op(it, fm) }) {
            is EditResult.Applied -> {
                r.selection?.let { sel -> _view.update { it.copy(selection = sel, selectedMarkerId = null) } }
                prune()
                true
            }
            is EditResult.Rejected -> {
                showMessage(r.reason)
                false
            }
        }
    }

    /** Applies a finished move or trim: the same pure edit that was previewed while dragging. */
    fun commitDrag(drag: ActiveDrag) = edit { t, fm ->
        when (drag) {
            is ActiveDrag.Move -> DragEdits.move(t, fm, drag.selection, drag.anchorId, drag.deltaUs, drag.targetTrackId, drag.snap).result
            is ActiveDrag.Trim -> DragEdits.trim(t, fm, drag.clipId, drag.edge, drag.deltaUs, drag.ripple, drag.snap).result
        }
    }

    fun undo() { if (session?.undo() == true) prune() }
    fun redo() { if (session?.redo() == true) prune() }

    /** Drops selected clips and markers that no longer exist, for example after undo. */
    private fun prune() {
        val t = session?.manifest?.value?.timeline ?: return
        _view.update { v ->
            v.copy(
                selection = v.selection.filterTo(mutableSetOf()) { t.clip(it) != null },
                selectedMarkerId = v.selectedMarkerId?.takeIf { id -> t.markers.any { it.id == id } },
            )
        }
    }

    // ---- View state --------------------------------------------------------------------------

    fun updateView(transform: (EditorView) -> EditorView) = _view.update(transform)

    fun setPlayhead(us: Long) {
        val t = session?.manifest?.value?.timeline ?: return
        val max = t.durationUs + PLAYHEAD_SLACK_US
        _view.update { it.copy(playheadUs = us.coerceIn(0, max)) }
    }

    /** Puts the playhead on the start of the frame it is in, so it always marks a whole frame (TL-18). */
    fun settlePlayhead() {
        val fm = session?.frameMath ?: return
        _view.update { it.copy(playheadUs = fm.timeOf(fm.frameOf(it.playheadUs))) }
    }

    fun stepFrames(n: Long) {
        val fm = session?.frameMath ?: return
        setPlayhead(fm.timeOf((fm.frameOf(_view.value.playheadUs) + n).coerceAtLeast(0)))
    }

    fun setZoom(dpPerSecond: Double) {
        val fm = session?.frameMath ?: return
        _view.update { it.copy(dpPerSecond = Zoom.clamp(dpPerSecond, fm)) }
    }

    /** A refusal or failure, with its reason. */
    fun showMessage(text: String) { _message.value = EditorMessage(text, error = true) }
    /** A confirmation of something that worked. */
    fun showInfo(text: String) { _message.value = EditorMessage(text, error = false) }
    fun dismissMessage() { _message.value = null }

    // ---- Media -------------------------------------------------------------------------------

    fun import(uris: List<Uri>) {
        val s = session ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _importProgress.value = ImportProgress(0, uris.size)
            _importReport.value = try {
                library.import(s, uris, null) { done, total, _ -> _importProgress.value = ImportProgress(done, total) }
            } catch (e: Exception) {
                VLog.e(TAG, "Import failed", e)
                ImportReport(emptyList(), emptyList(), listOf(ImportFailure("Import", e.message ?: e.javaClass.simpleName)))
            } finally {
                _importProgress.value = null
            }
        }
    }

    fun dismissImportReport() { _importReport.value = null }

    /** The project's thumbnail of a media item (photos use it on the timeline). */
    fun thumbnailFile(mediaId: String): File? = session?.let { repository.thumbnailFile(it.id, mediaId) }

    override fun onCleared() {
        val id = savedState.get<String>(ARG_PROJECT_ID)
        // Leaving the editor saves and closes its project, even though this ViewModel is gone.
        appScope.launch {
            frames.close()
            if (id != null && sessions.current.value?.id == id) sessions.close()
        }
    }

    companion object {
        const val ARG_PROJECT_ID = "projectId"
        private const val TAG = "EditorVM"
        /** How long the playhead must rest before the preview decodes a frame. */
        private const val PREVIEW_SETTLE_MS = 120L
        /** Room after the last clip, so media can be added past the end. */
        const val PLAYHEAD_SLACK_US = 60_000_000L
    }
}
