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
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.FrameMath
import com.vedit.core.model.VLog
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.PlayheadLimit
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.visual.ClipVisual
import com.vedit.engine.media.timeline.TimelineAssetCache
import com.vedit.engine.render.PreviewStatus
import com.vedit.engine.render.plan.FramePlanner
import com.vedit.feature.editor.timeline.ActiveDrag
import com.vedit.feature.editor.timeline.DragEdits
import com.vedit.feature.editor.timeline.Zoom
import com.vedit.feature.media.ImportFailure
import com.vedit.feature.media.ImportProgress
import com.vedit.feature.media.ImportReport
import com.vedit.feature.media.MediaLibrary
import com.vedit.feature.media.RelinkFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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
    /** Playback starts again from the in point (or the start) when it reaches the end (PRV-04). */
    val loop: Boolean = false,
    /** The bottom toolbar's level when nothing is selected (UI-05). */
    val toolLevel: ToolLevel = ToolLevel.MAIN,
    /** The last playhead move was a frame step, so the time display shows frames. */
    val stepping: Boolean = false,
    /** The open sub-level of the clip tools (Transform, Crop…), or null for the clip tools themselves. */
    val clipLevel: ClipLevel? = null,
    /** The crop shape chosen in the Crop level (Free or a ratio); drags keep it (VID-03). */
    val cropAspect: CropAspect = CropAspect.FREE,
    /** Safe-area guides over the preview (PRV-06). */
    val safeArea: Boolean = false,
)

/**
 * The editor (UI-05). Opens the requested project, or the last one (UI-06), and turns the owner's
 * actions into the model's pure timeline edits through [ProjectSession.edit], which records undo and
 * autosaves. Refusals are shown exactly as the model words them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EditorViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    @ApplicationContext internal val context: Context,
    private val sessions: ProjectSessionManager,
    private val repository: ProjectRepository,
    private val library: MediaLibrary,
    val assets: TimelineAssetCache,
    @ApplicationScope private val appScope: CoroutineScope,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    /** Export sheet defaults from Settings (SET-06). */
    val exportDefaults: StateFlow<ExportDefaults> = settingsRepository.settings.map { it.exportDefaults }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ExportDefaults())
    private val _load = MutableStateFlow<EditorLoad>(EditorLoad.Loading)
    val load: StateFlow<EditorLoad> = _load.asStateFlow()
    private val _view = MutableStateFlow(EditorView())
    val view: StateFlow<EditorView> = _view.asStateFlow()
    private val _missing = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Media ids that cannot be read, with the reason (MED-09). */
    val missing: StateFlow<Map<String, String>> = _missing.asStateFlow()
    private val _message = MutableStateFlow<EditorMessage?>(null)
    val message: StateFlow<EditorMessage?> = _message.asStateFlow()
    private val _notices = MutableStateFlow<List<String>>(emptyList())
    /**
     * Why something that should be seen or heard at the playhead isn't: missing media, formats this
     * device can't decode (DEV-04), decoders that failed, sound that failed. Shown over the preview.
     */
    val previewNotices: StateFlow<List<String>> = _notices.asStateFlow()
    private val _offline = MutableStateFlow<OfflineNotice?>(null)
    /** An offline file on the timeline, shown over the preview with a relink action (MED-09). */
    val offline: StateFlow<OfflineNotice?> = _offline.asStateFlow()
    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()
    /** A short job in progress (for example Auto-crop), shown with a progress indicator; null when idle. */
    internal val busy = MutableStateFlow<String?>(null)
    private val _importReport = MutableStateFlow<ImportReport?>(null)
    val importReport: StateFlow<ImportReport?> = _importReport.asStateFlow()

    internal val clipboard = ClipboardState()
    internal val actions = EditorActions(this)
    /** Transform, crop, flip, opacity, canvas, speed, freeze, blend, overlay and replace (M3 Part A). */
    internal val visual = VisualActions(this)
    /**
     * A clip's look while a gesture or slider is still moving (clip id → look). The preview draws it
     * straight away; it becomes one undoable edit when the finger lifts ([VisualActions.commitLive]).
     */
    internal val live = MutableStateFlow<Pair<String, ClipVisual>?>(null)
    private val playback = PlaybackController(context, viewModelScope)
    /** MP4 export of this project (EXP-01..EXP-05). */
    val export = ExportController(context, viewModelScope, playback)
    val playing: StateFlow<Boolean> = playback.playing
    /** What the live preview shows (PRV-01): its errors and the "can't keep up" flag. */
    val previewStatus: StateFlow<PreviewStatus> = playback.status

    val session: ProjectSession? get() = (_load.value as? EditorLoad.Ready)?.session
    /** Relinking an offline file from the preview (MED-10), with the fingerprint check. */
    val relink = RelinkFlow(library, viewModelScope, { session }) { _, message -> recheckMissing(); showInfo(message) }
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
                .collect { recheckMissingNow() }
        }
        // Waveforms and thumbnail strips for media on the timeline, made in the background (MED-15, TL-24).
        viewModelScope.launch {
            // The eviction count is part of the value so that dropped strips are requested again.
            combine(sessionFlow.flatMapLatest { it?.manifest ?: emptyFlow() }, _missing, assets.evictions) { m, miss, evictions ->
                val used = m.timeline.allClips().map { it.second.mediaId }.toSet()
                m.media.filter { it.id in used && it.id !in miss } to evictions
            }.distinctUntilChanged().collect { (items, _) -> assets.request(items) }
        }
        startPlayback()
    }

    /** Wires the project into the live preview and playback (PRV-01..PRV-05, DEV-04). */
    private fun startPlayback() {
        val stored = sessionFlow.flatMapLatest { it?.manifest ?: emptyFlow() }
        // The preview shows a gesture's look before it is committed, and the whole picture while cropping.
        val manifests = combine(stored, live, _view.map { v -> v.selection.singleOrNull().takeIf { v.clipLevel == ClipLevel.CROP } }.distinctUntilChanged()) { m, l, cropping ->
            LiveLook.apply(m, l, cropping)
        }
        // Codec checks for every media item, before anything of it is decoded (DEV-04).
        viewModelScope.launch {
            combine(manifests.map { it.media }.distinctUntilChanged(), _missing) { media, miss -> media to miss.keys }
                .collect { (media, miss) -> playback.check(media, miss) }
        }
        val inputs = combine(manifests, _missing, playback.checks) { m, miss, checks -> PlaybackInputs(m, miss, checks) }
        viewModelScope.launch { inputs.collect { playback.update(it, _view.value.playheadUs) } }
        // While paused, the frame under the playhead is drawn live as it moves (PRV-03).
        viewModelScope.launch { _view.map { it.playheadUs }.distinctUntilChanged().collect { playback.seek(it) } }
        viewModelScope.launch { _view.map { it.loop }.distinctUntilChanged().collect { playback.loop = it } }
        viewModelScope.launch {
            combine(inputs, _view.map { it.playheadUs }.distinctUntilChanged()) { i, p ->
                OfflineNotice.of(i.manifest.timeline, i.media, i.missing.keys, p)
            }.distinctUntilChanged().collect { _offline.value = it }
        }
        val planned = combine(inputs, _view.map { it.playheadUs }.distinctUntilChanged()) { i, p ->
            val fm = FrameMath(i.manifest.settings.frameRate)
            FramePlanner.plan(i.manifest.timeline, i.media, i.manifest.settings.resolution, fm.timeOf(fm.frameOf(p)), i.pictureUnavailable).problems
        }.distinctUntilChanged()
        viewModelScope.launch {
            combine(planned, playback.status, playback.soundProblems) { problems, status, sound ->
                // Offline files have their own notice with a relink action (MED-09), not a raw reason.
                val pictures = (problems + status.problems).filter { it.reason != PlaybackInputs.OFFLINE }.distinctBy { it.clipId }.map { "Can't show \"${it.mediaName}\": ${it.reason}" }
                listOfNotNull(status.error) + pictures.distinct() + sound.values
            }.distinctUntilChanged().collect { _notices.value = it }
        }
    }

    // ---- Playback ----------------------------------------------------------------------------

    fun togglePlay() = if (playing.value) pause() else play()

    /** Plays from the playhead (PRV-02); the playhead follows the master clock. */
    fun play() {
        if (session == null) return
        playback.play(_view.value.playheadUs) { us -> _view.update { it.copy(playheadUs = us, stepping = false) } }
    }

    fun pause() {
        if (!playing.value) return
        playback.pause()
        settlePlayhead()
    }

    fun attachPreview(surface: android.view.Surface, width: Int, height: Int) = playback.attach(surface, width, height)
    fun resizePreview(width: Int, height: Int) = playback.resize(width, height)
    fun detachPreview() = playback.detach()

    /** The editor left the screen (DEV-05): stop playing and free decoders, GL and the sound output. */
    fun onStop() = playback.onBackground()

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
                    // Files that couldn't be used when this project was created from picked media.
                    library.takeReport(id)?.let { _importReport.value = it }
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

    /**
     * The editor is visible again: if its project was closed elsewhere, reopen it, and check again that
     * every file can still be read (MED-09), since it may have been renamed or deleted meanwhile.
     */
    fun onResume() {
        val ready = _load.value as? EditorLoad.Ready ?: return
        recheckMissing()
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

    /**
     * Drops selected clips and markers that no longer exist, for example after undo, and keeps the
     * playhead within the timeline when it got shorter.
     */
    private fun prune() {
        val t = session?.manifest?.value?.timeline ?: return
        _view.update { v ->
            v.copy(
                selection = v.selection.filterTo(mutableSetOf()) { t.clip(it) != null },
                selectedMarkerId = v.selectedMarkerId?.takeIf { id -> t.markers.any { it.id == id } },
                playheadUs = PlayheadLimit.clamp(v.playheadUs, t),
            )
        }
    }

    // ---- View state --------------------------------------------------------------------------

    fun updateView(transform: (EditorView) -> EditorView) = _view.update(transform)

    /**
     * Moves the playhead by the owner's hand; this pauses playback. It stops at the end of the last clip
     * (CapCut-style, [PlayheadLimit]).
     */
    fun setPlayhead(us: Long, stepping: Boolean = false) {
        if (playing.value) playback.pause()
        val t = session?.manifest?.value?.timeline ?: return
        _view.update { it.copy(playheadUs = PlayheadLimit.clamp(us, t), stepping = stepping) }
    }

    /** Puts the playhead on the start of the frame it is in, so it always marks a whole frame (TL-18). */
    fun settlePlayhead() {
        val fm = session?.frameMath ?: return
        _view.update { it.copy(playheadUs = fm.timeOf(fm.frameOf(it.playheadUs))) }
    }

    fun stepFrames(n: Long) {
        val fm = session?.frameMath ?: return
        setPlayhead(fm.timeOf((fm.frameOf(_view.value.playheadUs) + n).coerceAtLeast(0)), stepping = true)
    }

    /** The Aspect ratio tool (UI-05): [aspect], or Original when null. Undoable. */
    fun changeAspect(aspect: AspectRatio?) {
        session?.changeCanvas(aspect)
    }

    fun setZoom(dpPerSecond: Double) {
        val fm = session?.frameMath ?: return
        _view.update { it.copy(dpPerSecond = Zoom.clamp(dpPerSecond, fm)) }
    }

    /** A refusal or failure, with its reason. */
    /** Checks again which files can't be read (MED-09). */
    fun recheckMissing() { viewModelScope.launch { recheckMissingNow() } }

    private suspend fun recheckMissingNow() {
        val media = session?.manifest?.value?.media ?: return
        val found = library.findMissing(media)
        if (found != _missing.value) {
            _missing.value = found
            assets.retryFailed()
        }
    }

    fun showMessage(text: String) { _message.value = EditorMessage(text, error = true) }
    /** A confirmation of something that worked. */
    fun showInfo(text: String) { _message.value = EditorMessage(text, error = false) }
    fun dismissMessage() { _message.value = null }

    // ---- Media -------------------------------------------------------------------------------

    /**
     * Add media / Add audio (TL-08, Part D): imports the files picked in the photo picker or the audio
     * picker and places them at the playhead one after another, in the order picked, as one undoable
     * edit. Files already in the project are reused. Files that can't be used are listed afterwards.
     */
    fun import(uris: List<Uri>, target: ImportTarget = ImportTarget.Timeline) {
        val s = session ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _importProgress.value = ImportProgress(0, uris.size)
            val report = try {
                library.import(s, uris, null) { done, total, _ -> _importProgress.value = ImportProgress(done, total) }
            } catch (e: Exception) {
                VLog.e(TAG, "Import failed", e)
                ImportReport(emptyList(), emptyList(), listOf(ImportFailure("Import", e.message ?: e.javaClass.simpleName)))
            } finally {
                _importProgress.value = null
            }
            val items = report.inOrder.filter { it.id !in _missing.value }
            if (items.isNotEmpty() && target != ImportTarget.Timeline) {
                visual.placePicked(items, target)
            } else if (items.isNotEmpty()) {
                val sources = items.map { MediaSource(it.id, it.type, it.metadata.durationUs, it.hasUsableAudio) }
                val at = _view.value.playheadUs
                if (edit { t, fm -> ClipPlacement.addSequence(t, fm, sources, fm.timeOf(fm.frameOf(at))) }) {
                    showInfo(if (items.size == 1) "Added \"${items[0].displayName}\" at the playhead." else "Added ${items.size} clips at the playhead, in the order picked.")
                }
            }
            if (report.failures.isNotEmpty()) _importReport.value = report.copy(duplicates = emptyList())
        }
    }

    /** Renames the project from the top bar (PRJ-05); a blank name is refused. */
    fun rename(name: String) {
        val s = session ?: return
        if (name.isBlank()) return showMessage("A project needs a name.")
        s.rename(name)
    }

    fun dismissImportReport() { _importReport.value = null }

    /** Runs [block] in this editor's scope (for the tool controllers). */
    internal fun launch(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) { viewModelScope.launch(block = block) }

    /** The project's thumbnail of a media item (photos use it on the timeline). */
    fun thumbnailFile(mediaId: String): File? = session?.let { repository.thumbnailFile(it.id, mediaId) }

    override fun onCleared() {
        val id = savedState.get<String>(ARG_PROJECT_ID)
        // Leaving the editor saves and closes its project, even though this ViewModel is gone.
        playback.shutdown()
        appScope.launch {
            if (id != null && sessions.current.value?.id == id) sessions.close()
        }
    }

    companion object {
        const val ARG_PROJECT_ID = "projectId"
        private const val TAG = "EditorVM"
    }
}
