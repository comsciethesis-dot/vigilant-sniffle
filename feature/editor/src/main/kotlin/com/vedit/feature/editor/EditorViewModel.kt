package com.vedit.feature.editor

import com.vedit.engine.export.ExportState
import com.vedit.engine.export.ExportJobs
import com.vedit.core.model.audio.LoudnessTarget
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.ai.runtime.AiClient
import com.vedit.core.data.EffectRequests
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
    internal val settingsRepository: SettingsRepository,
    internal val effectRequests: EffectRequests,
    aiClient: AiClient,
) : ViewModel() {
    /** Export sheet defaults from Settings (SET-06). */
    val exportDefaults: StateFlow<ExportDefaults> = settingsRepository.settings.map { it.exportDefaults }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ExportDefaults())
    /** Settings › Show preview speed: frames per second in a corner of the preview, never in exports. */
    val showPreviewSpeed: StateFlow<Boolean> = settingsRepository.settings.map { it.showPreviewSpeed }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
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
    internal val layers = PreviewLayers(this)
    /** Text clips and subtitles (TXT-01..TXT-11). */
    internal val text = TextActions(this)
    internal val keyframes = KeyframeActions(this)
    /** Volume, fades, channels, extract, solo and the main track's sound (M4 Part A). */
    internal val audio = AudioActions(this)
    /** Voice effects and audio effects of clip sound (M4 Part B). */
    internal val soundFx = AudioEffectActions(this)
    /** Voiceover recording (AUD-07). */
    internal val voiceover = VoiceoverActions(this)
    /** Text animations (TXT-07). */
    internal val animations = AnimationActions(this)
    /** Video effects (FX-01..FX-07, KF-05). */
    internal val effects = EffectActions(this)
    internal val style = StyleActions(this)
    /** Transitions and effect/transition presets (FX-08..FX-11). */
    internal val transitions = TransitionActions(this)
    /** Colour: Adjust, filters, LUTs, chroma key and before/after (COL-01..COL-07, PRV-09, VID-11). */
    internal val color = ColorActions(this)
    /** Auto captions, Cut pauses, Read aloud and Reduce noise, run by the AI engine (Milestone 7 Part B). */
    internal val ai = AiEditActions(this, aiClient, library)
    /** A text style while a slider is still moving; one undoable edit when released. */
    internal val liveStyle = MutableStateFlow<LiveStyle?>(null)
    /** Words being typed in the text panel (clip id → text): shown live, one undoable edit when done. */
    internal val liveText = MutableStateFlow<Pair<String, String>?>(null)
    /**
     * A clip's look while a gesture or slider is still moving (clip id → look). The preview draws it
     * straight away; it becomes one undoable edit when the finger lifts ([VisualActions.commitLive]).
     */
    internal val live = MutableStateFlow<LiveVisual?>(null)
    internal val playback = PlaybackController(context, viewModelScope)
    /** MP4 export of this project (EXP-01..EXP-05). */
    val export = ExportController(context, viewModelScope, playback) { _view.value.selection }
    val playing: StateFlow<Boolean> = playback.playing
    /** What the live preview shows (PRV-01): its errors and the "can't keep up" flag. */
    val previewStatus: StateFlow<PreviewStatus> = playback.status

    val session: ProjectSession? get() = (_load.value as? EditorLoad.Ready)?.session
    /** Relinking an offline file from the preview (MED-10), with the fingerprint check. */
    val relink = RelinkFlow(library, viewModelScope, { session }) { _, message -> recheckMissing(); showInfo(message) }
    private val sessionFlow = _load.map { (it as? EditorLoad.Ready)?.session }.distinctUntilChanged()
    /** Preview resolution, proxies and heat (PRV-07, PRV-08, DEV-06). */
    internal val performance = PerformanceActions(this, sessionFlow.flatMapLatest { it?.manifest ?: emptyFlow() })
    /** Copying media into the project (MED-16). */
    internal val mediaCopy = MediaCopyActions(this, library)

    init {
        open()
        performance.start()
        viewModelScope.launch { ai.refresh() }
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
        // Export loudness (AUD-10): what an export measured becomes the preview's master gain too.
        viewModelScope.launch {
            ExportJobs.state.collect { s ->
                val measured = (s as? ExportState.Done)?.measuredLufs ?: return@collect
                val sess = session?.takeIf { it.id == s.projectId } ?: return@collect
                sess.update { m -> if (m.master.measuredLufs == measured) m else m.copy(master = m.master.copy(measuredLufs = measured)) }
            }
        }
    }

    /** The export sheet's Loudness choice (AUD-10), kept with the project; the preview uses it once measured. */
    fun setExportLoudness(target: LoudnessTarget) {
        session?.update { m -> m.copy(master = m.master.copy(loudness = target)) }
    }

    /** Wires the project into the live preview and playback (PRV-01..PRV-05, DEV-04). */
    private fun startPlayback() {
        val stored = sessionFlow.flatMapLatest { it?.manifest ?: emptyFlow() }
        // The preview shows a gesture's look before it is committed, and the whole picture while cropping.
        val typing = combine(liveStyle, liveText, effects.live) { style, words, fx -> Triple(style, words, fx) }
        val manifests = combine(stored, live, _view.map { v -> v.selection.singleOrNull().takeIf { v.clipLevel == ClipLevel.CROP } }.distinctUntilChanged(), typing) { m, l, cropping, (style, words, fx) ->
            EffectActions.applyLive(LiveLook.apply(m, l, cropping, style, words), fx)
        }
        // Codec checks for every media item, before anything of it is decoded (DEV-04).
        viewModelScope.launch {
            combine(manifests.map { it.media }.distinctUntilChanged(), _missing) { media, miss -> media to miss.keys }
                .collect { (media, miss) -> playback.check(media, miss) }
        }
        val lutDir = ColorActions.lutDir(context)
        val inputs = combine(manifests, _missing, playback.checks, color.comparing, performance.proxies) { m, miss, checks, before, proxies ->
            PlaybackInputs(m, miss, checks, lutDir, before, proxies)
        }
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
            // A voiceover cut off by a crash or force-stop is repaired and kept in the project's media (AUD-07).
            if (_load.value is EditorLoad.Ready) voiceover.recoverLeftovers()
            // Effects Studio's "Add to project" (UI-07) waits for the editor.
            effects.takeRequest()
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
        effects.takeRequest()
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
                selectedKeyframe = v.selectedKeyframe?.takeIf { k -> k.clipId in v.selection && t.clip(k.clipId)?.keyframes?.any { it.offsetUs == k.offsetUs } == true },
                curveEditor = v.curveEditor && v.selectedKeyframe != null,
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
                // PRJ-23: media added at a colour clip on the main track goes after it, never on top of it.
                var afterColour = false
                if (edit { t, fm ->
                        val playhead = fm.timeOf(fm.frameOf(at))
                        val start = com.vedit.core.model.timeline.ColorClips.startAfterColor(t, playhead)
                        afterColour = start != playhead
                        ClipPlacement.addSequence(t, fm, sources, start)
                    }) {
                    val where = if (afterColour) "after the colour clip" else "at the playhead"
                    showInfo(if (items.size == 1) "Added \"${items[0].displayName}\" $where." else "Added ${items.size} clips $where, in the order picked.")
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
    internal fun launchJob(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit): kotlinx.coroutines.Job = viewModelScope.launch(block = block)

    /** The open project's recordings folder (AUD-07). */
    internal fun recordingsDir(): File? = session?.let { repository.recordingsDir(it.id) }

    /** The project's thumbnail of a media item (photos use it on the timeline). */
    fun thumbnailFile(mediaId: String): File? = session?.let { repository.thumbnailFile(it.id, mediaId) }

    override fun onCleared() {
        // A voiceover still recording is kept: stopped and placed before the project closes (AUD-07).
        runCatching { voiceover.finishNow() }.onFailure { VLog.e(TAG, "Keeping the voiceover failed", it) }
        val id = savedState.get<String>(ARG_PROJECT_ID)
        // Effects Studio's "Add to project" adds at the playhead the owner left (UI-07).
        session?.let { effectRequests.notePlayhead(it.id, _view.value.playheadUs) }
        // Leaving the editor saves and closes its project, even though this ViewModel is gone.
        playback.shutdown()
        performance.close()
        appScope.launch {
            if (id != null && sessions.current.value?.id == id) sessions.close()
        }
    }

    companion object {
        const val ARG_PROJECT_ID = "projectId"
        private const val TAG = "EditorVM"
    }
}
