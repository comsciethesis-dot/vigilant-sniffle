package com.vedit.feature.editor

import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.FrameMath
import com.vedit.core.model.TimeFormat
import com.vedit.engine.export.ExportState
import com.vedit.core.ui.EmptyState
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.ErrorState
import com.vedit.core.ui.InfoBanner
import com.vedit.core.ui.LoadingState
import com.vedit.core.ui.ProgressDialog
import com.vedit.core.ui.TextInputDialog
import com.vedit.feature.editor.timeline.TimelinePanel
import com.vedit.feature.media.PickAudioFiles
import com.vedit.feature.media.PickVideosAndPhotos
import com.vedit.feature.media.ImportReportDialog
import com.vedit.feature.media.MediaFilter
import com.vedit.feature.media.RelinkHost
import kotlinx.coroutines.delay

/**
 * The editor workspace (UI-05), portrait, top to bottom: a slim top bar with Export, the live preview
 * (about half the height, the largest element), the control row (also the divider that resizes the
 * preview), the timeline with its fixed centre playhead, and the contextual bottom toolbar. Opened from a project, or from the Editor tab,
 * which resumes the last project (UI-06).
 */
@Composable
fun EditorScreen(
    onBack: () -> Unit,
    onOpenProjectWorkspace: (projectId: String) -> Unit,
    onGoToProjects: () -> Unit,
    viewModel: EditorViewModel = hiltViewModel(),
) {
    val load by viewModel.load.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onStop() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val l = load) {
            EditorLoad.Loading -> LoadingState("Opening project…")
            EditorLoad.NoProject -> EmptyState(
                Icons.Outlined.Movie, "No project to edit",
                "The editor resumes the project you opened last. Create or open a project first.",
                actionLabel = "Go to Projects", onAction = onGoToProjects,
            )
            is EditorLoad.Failed -> ErrorState("This project could not be opened.\n\n${l.message}", onRetry = viewModel::retry)
            is EditorLoad.Ready -> Editor(viewModel, l.session, onBack, onOpenProjectWorkspace)
        }
    }
}

/** Which full-screen sheet is open: the media picker (all media or audio only) or export. */
private enum class Sheet { NONE, MEDIA, AUDIO, EXPORT }

@Composable
private fun Editor(vm: EditorViewModel, session: ProjectSession, onBack: () -> Unit, onOpenProjectWorkspace: (String) -> Unit) {
    val manifest by session.manifest.collectAsStateWithLifecycle()
    val history by session.history.collectAsStateWithLifecycle()
    val saveState by session.saveState.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val clipboard by vm.clipboard.items.collectAsStateWithLifecycle()
    val importProgress by vm.importProgress.collectAsStateWithLifecycle()
    val importReport by vm.importReport.collectAsStateWithLifecycle()
    val exportState by vm.export.state.collectAsStateWithLifecycle()
    val fm = remember(manifest.settings.frameRate) { FrameMath(manifest.settings.frameRate) }
    var photoDuration by rememberSaveable { mutableStateOf<String?>(null) }
    var markerName by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf(Sheet.NONE) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    var previewFraction by rememberSaveable { mutableFloatStateOf(DEFAULT_PREVIEW_FRACTION) }
    // Videos and photos come from the system photo picker, audio from the files app's Audio section (Part D).
    val pickVisual = rememberLauncherForActivityResult(PickVideosAndPhotos()) { uris: List<Uri> -> vm.import(uris) }
    val pickAudio = rememberLauncherForActivityResult(PickAudioFiles()) { uris: List<Uri> -> vm.import(uris) }
    // VID-07: overlays come from the photo picker too; TL-14: so does the media that replaces a clip.
    val pickOverlay = rememberLauncherForActivityResult(PickVideosAndPhotos()) { uris: List<Uri> -> vm.import(uris, ImportTarget.Overlay) }
    // TXT-02, TXT-10: fonts and SRT files through the Storage Access Framework (read-only), SRT export to a new document.
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let(vm.text::importFont) }
    val pickSrt = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let(vm.text::importSrt) }
    // COL-06: a .cube file through the Storage Access Framework; it is read once and copied into the app's LUT library.
    val pickLut = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let(vm.color::importLut) }
    var exportingSrt by rememberSaveable { mutableStateOf<String?>(null) }
    val saveSrt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri: Uri? ->
        val track = exportingSrt
        if (uri != null && track != null) vm.text.exportSrt(track, uri)
        exportingSrt = null
    }
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    val pickReplacement = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        replacing?.let { id -> if (uri != null) vm.import(listOf(uri), ImportTarget.Replace(id)) }
        replacing = null
    }
    // AUD-05: Audio › Extract picks one video in the photo picker and adds only its sound.
    val pickSoundOf = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) vm.import(listOf(uri), ImportTarget.SoundOnly)
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    var renaming by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current

    EditorWindowMode(fullScreen)
    if (fullScreen) {
        FullScreenPreview(vm, manifest.settings.resolution, playing, onExit = { fullScreen = false })
        return
    }
    LaunchedEffect(sheet) { if (sheet != Sheet.NONE) vm.pause() }
    // A finished or failed export of this project shows its result.
    LaunchedEffect(exportState) {
        val s = exportState
        if ((s is ExportState.Done && s.projectId == session.id) || (s is ExportState.Failed && s.projectId == session.id)) sheet = Sheet.EXPORT
    }

    // M3 Part B2: editing text opens the text sheet under the preview in place of the timeline and toolbar.
    val textClip = if (view.clipLevel == ClipLevel.TEXT_EDIT) vm.text.selected() else null
    val draft = remember(textClip?.id) { mutableStateOf(textClip?.text.orEmpty()) }
    var sheetStop by rememberSaveable { mutableStateOf(SheetStop.HALF) }
    var sheetDrag by remember { mutableStateOf<Dp?>(null) }
    var textFullScreen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(textClip?.id) { sheetStop = SheetStop.HALF; sheetDrag = null; if (textClip == null) textFullScreen = false }
    val handlers = ToolbarHandlers(
        onAddMedia = { sheet = Sheet.MEDIA }, onAddAudio = { sheet = Sheet.AUDIO },
        onPhotoDuration = { photoDuration = it }, onRenameMarker = { markerName = it },
        onOverlay = { vm.pause(); pickOverlay.launch(PickVideosAndPhotos.REQUEST) },
        onReplace = { id -> vm.pause(); replacing = id; pickReplacement.launch(PickVideosAndPhotos.REQUEST) },
        onImportFont = { vm.pause(); pickFont.launch(FONT_TYPES) },
        onImportSrt = { vm.pause(); pickSrt.launch(SRT_TYPES) },
        onExportSrt = { id, name -> vm.pause(); exportingSrt = id; saveSrt.launch("$name.srt") },
        onExtractSound = { vm.pause(); pickSoundOf.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
        onRecord = vm.voiceover::openPanel,
    )
    val recordPanel by vm.voiceover.panelOpen.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The preview gets about half of the screen's height at first (CapCut-style); the divider
            // moves it, always leaving the timeline room for at least three tracks.
            val total = maxHeight
            val maxPreview = (total - EDITOR_BARS_HEIGHT - (toolbarHeight() - BOTTOM_TOOLBAR_HEIGHT) - MIN_TIMELINE_HEIGHT).coerceAtLeast(MIN_PREVIEW_HEIGHT)
            val previewHeight = (total * previewFraction).coerceIn(MIN_PREVIEW_HEIGHT, maxPreview)
            val totalPx = with(density) { total.toPx() }
            Column(Modifier.fillMaxSize()) {
                val proxyItems = if (vm.performance.proxiesOn.collectAsStateWithLifecycle().value) listOf(MAKE_PROXIES to vm.performance::makeProxiesNow) else emptyList()
                // Copying media into the project (MED-16): offered while some readable media is still a picked file.
                val copying = vm.mediaCopy.progress.collectAsStateWithLifecycle().value != null
                val missingNow = vm.missing.collectAsStateWithLifecycle().value
                val copyItems = when {
                    copying -> listOf(STOP_COPYING to vm.mediaCopy::stop)
                    com.vedit.core.model.media.MediaCopies.toCopy(manifest.media, missingNow.keys).isNotEmpty() -> listOf(COPY_MEDIA to vm.mediaCopy::start)
                    else -> emptyList()
                }
                EditorTopBar(manifest.name, saveState, onBack, onExport = { sheet = Sheet.EXPORT }, onRename = { renaming = true }, moreItems = proxyItems + copyItems) {
                    vm.pause(); onOpenProjectWorkspace(session.id)
                }
                if (textClip != null) {
                    val heights = SheetHeights(total, TOP_BAR_HEIGHT, MIN_PREVIEW_HEIGHT)
                    val height = (sheetDrag ?: heights.of(sheetStop)).coerceIn(heights.collapsed, heights.full)
                    PreviewPane(vm, manifest.settings.resolution, Modifier.fillMaxWidth().weight(1f))
                    TextSheet(
                        vm, view, textClip, draft, heights, height,
                        onDrag = { d -> sheetDrag = (height + d).coerceIn(heights.collapsed, heights.full) },
                        onSettle = { sheetStop = heights.nearest(height); sheetDrag = null },
                        onStop = { sheetStop = it; sheetDrag = null },
                        onFullScreen = { textFullScreen = true }, onImportFont = handlers.onImportFont,
                    )
                } else {
                    PreviewPane(vm, manifest.settings.resolution, Modifier.fillMaxWidth().height(previewHeight))
                    ControlRow(
                        playing, view.playheadUs, manifest.timeline.durationUs, fm,
                        showFrames = TimeFormat.showFrames(view.stepping, view.dpPerSecond, fm),
                        canUndo = history.canUndo, canRedo = history.canRedo,
                        keyframe = vm.keyframes.animatableClip()?.let { KeyframeButton(vm.keyframes.onKeyframe(it)) },
                        onKeyframe = vm.keyframes::toggleAtPlayhead,
                        onPlay = vm::togglePlay, onUndo = vm::undo, onRedo = vm::redo,
                        onFullScreen = { fullScreen = true },
                        onDividerDrag = { dy ->
                            if (totalPx > 0) {
                                val maxFraction = maxPreview / total
                                previewFraction = (previewHeight / total + dy / totalPx).coerceIn(MIN_PREVIEW_HEIGHT / total, maxFraction)
                            }
                        },
                    )
                    val effectPanel = vm.effects.panelShown(view)
                    val transitionPanel = vm.transitions.panelClip(view) != null
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        // The Effects tiles (FX-01) and the Transitions panel (FX-08) open in place of the timeline and the toolbar.
                        if (effectPanel == EffectPanel.COLOR) ColorPanel(vm, onImportLut = { vm.pause(); pickLut.launch(LUT_TYPES) }, modifier = Modifier.fillMaxSize())
                        else if (transitionPanel) TransitionsPanel(vm, Modifier.fillMaxSize())
                        else if (effectPanel == EffectPanel.BROWSE) EffectsPanel(vm, Modifier.fillMaxSize())
                        else if (effectPanel == EffectPanel.STYLE) StylePanel(vm, Modifier.fillMaxSize())
                        else TimelinePanel(vm, session, Modifier.fillMaxSize())
                        Banners(vm, busy, message)
                    }
                    if (transitionPanel || effectPanel == EffectPanel.BROWSE || effectPanel == EffectPanel.COLOR || effectPanel == EffectPanel.STYLE) Unit
                    // Adjust and Apply to of an effect clip (FX-01, FX-02) open in place of the toolbar.
                    else if (effectPanel == EffectPanel.ADJUST) EffectAdjustPanel(vm)
                    else if (effectPanel == EffectPanel.APPLY_TO) EffectApplyPanel(vm)
                    // Audio › Record (AUD-07) stays open, in place of the toolbar, until its check mark.
                    else if (recordPanel) RecordPanel(vm)
                    // The curve editor (KF-07) opens in place of the toolbar, like every other tool.
                    else if (view.curveEditor && view.selectedKeyframe != null) CurveEditorPanel(vm)
                    // Transform › Advanced (M3 Part C2) opens in place of the toolbar; the control row stays above it.
                    else if (vm.visual.advancedOpen(view)) TransformPanel(vm, view)
                    // Volume and Fade (AUD-03) open in place of the toolbar too.
                    else if (vm.audio.panelShown(view) == SoundPanel.VOLUME) VolumePanel(vm)
                    else if (vm.audio.panelShown(view) == SoundPanel.FADE) FadePanel(vm)
                    else if (vm.audio.panelShown(view) == SoundPanel.VOICE) VoiceEffectsPanel(vm)
                    else if (vm.audio.panelShown(view) == SoundPanel.EFFECTS) AudioEffectsPanel(vm)
                    else BottomToolbar(vm, view, manifest.timeline, manifest.settings, clipboard.isNotEmpty(), handlers)
                }
            }
            if (textClip != null) Box(Modifier.fillMaxSize()) { Banners(vm, busy, message) }
        }
        if (textClip != null && textFullScreen) TextFullScreen(vm, textClip, draft, onClose = { textFullScreen = false })
        when (sheet) {
            Sheet.NONE -> Unit
            Sheet.EXPORT -> ExportSheet(vm, manifest, onClose = { sheet = Sheet.NONE })
            Sheet.MEDIA, Sheet.AUDIO -> MediaSheet(
                vm, manifest.media, missing, if (sheet == Sheet.AUDIO) MediaFilter.AUDIO else MediaFilter.ALL,
                onImport = {
                    if (sheet == Sheet.AUDIO) pickAudio.launch(PickAudioFiles.TYPES) else pickVisual.launch(PickVideosAndPhotos.REQUEST)
                    sheet = Sheet.NONE
                },
                onClose = { sheet = Sheet.NONE },
            )
        }
    }

    photoDuration?.let { id ->
        val clip = manifest.timeline.clip(id)
        if (clip == null) photoDuration = null else TextInputDialog(
            if (clip.isColor) "Colour clip duration" else "Photo duration", "Seconds", "%.2f".format(java.util.Locale.ROOT, clip.durationUs / 1_000_000.0), "Set",
            onConfirm = { text -> photoDuration = null; vm.actions.setPhotoDuration(id, (text.replace(',', '.').toDouble() * 1_000_000).toLong()) },
            onDismiss = { photoDuration = null },
            validate = { text ->
                val v = text.replace(',', '.').toDoubleOrNull()
                when {
                    v == null -> "Enter a number of seconds"
                    v <= 0.0 -> "Must be longer than 0"
                    v > MAX_PHOTO_SECONDS -> "At most $MAX_PHOTO_SECONDS seconds"
                    else -> null
                }
            },
        )
    }
    markerName?.let { id ->
        val marker = manifest.timeline.markers.firstOrNull { it.id == id }
        if (marker == null) markerName = null else TextInputDialog(
            "Marker name", "Name (optional)", marker.label, "Save",
            onConfirm = { markerName = null; vm.actions.renameMarker(id, it) }, onDismiss = { markerName = null }, validate = { null },
        )
    }
    if (renaming) {
        TextInputDialog(
            "Rename project", "Name", manifest.name, "Rename",
            onConfirm = { renaming = false; vm.rename(it) }, onDismiss = { renaming = false },
        )
    }
    importProgress?.let { ProgressDialog("Importing media…", "File ${it.done + 1} of ${it.total}", it.done.toFloat() / it.total) }
    importReport?.let { ImportReportDialog(it, vm::dismissImportReport) }
    RelinkHost(vm.relink)
}

/** PRV-05: only the preview, filling the screen; the phone may rotate. Back returns to the editor. */
@Composable
private fun FullScreenPreview(vm: EditorViewModel, canvas: com.vedit.core.model.Resolution, playing: Boolean, onExit: () -> Unit) {
    BackHandler(onBack = onExit)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PreviewPane(vm, canvas, Modifier.fillMaxSize(), editable = false)
        Row(Modifier.align(Alignment.BottomCenter).padding(12.dp).background(Color.Black.copy(alpha = 0.5f), MaterialTheme.shapes.large)) {
            IconButton(onClick = vm::togglePlay) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (playing) "Pause" else "Play", tint = Color.White)
            }
            IconButton(onClick = onExit) { Icon(Icons.Outlined.FullscreenExit, contentDescription = "Exit full screen", tint = Color.White) }
        }
    }
}

/**
 * The editor is portrait (owner decision 2026-12-07). Only the full-screen preview may rotate, with the
 * system bars hidden; leaving it restores portrait.
 */
@Composable
private fun EditorWindowMode(fullScreen: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity, fullScreen) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (fullScreen) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
}

private const val MESSAGE_MS = 6_000L
private const val MAX_PHOTO_SECONDS = 3600
/** Share of the editor's height that the preview gets at first (owner request, Milestone 2 Part C). */
const val DEFAULT_PREVIEW_FRACTION = 0.5f
/** Font files: phones label TTF and OTF files inconsistently, so generic binary is offered too; the file is checked on import. */
private val FONT_TYPES = arrayOf("font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/vnd.ms-opentype", "application/octet-stream")
/** `.cube` has no registered MIME type, so most file managers offer it as plain text or binary. */
private val LUT_TYPES = arrayOf("application/octet-stream", "text/plain", "text/*", "application/x-cube", "*/*")

private val SRT_TYPES = arrayOf("application/x-subrip", "text/plain", "text/*", "application/octet-stream")
private val MIN_PREVIEW_HEIGHT = 120.dp
private val TOP_BAR_HEIGHT = 48.dp
/** Top bar, control row and bottom toolbar together. */
private val EDITOR_BARS_HEIGHT = 48.dp + CONTROL_ROW_HEIGHT + BOTTOM_TOOLBAR_HEIGHT
/** The ruler and three 48 dp track rows stay visible however far the divider is dragged. */
val MIN_TIMELINE_HEIGHT = 24.dp + 48.dp * 3

/** The busy note at the top and the message at the bottom of [BoxScope]'s area. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.Banners(vm: EditorViewModel, busy: String?, message: EditorMessage?) {
    busy?.let { BusyBanner(it, Modifier.align(Alignment.TopCenter).padding(8.dp)) }
    val aiJob by vm.ai.running.collectAsStateWithLifecycle()
    aiJob?.let { AiJobBanner(it, vm.ai::cancel, Modifier.align(Alignment.TopCenter).padding(top = if (busy != null) 52.dp else 8.dp)) }
    message?.let { m ->
        LaunchedEffect(m) { delay(MESSAGE_MS); vm.dismissMessage() }
        val placement = Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth(0.94f)
        if (m.error) ErrorBanner(m.text, vm::dismissMessage, placement, actionLabel = "OK")
        else InfoBanner(m.text, vm::dismissMessage, placement, actionLabel = "OK")
    }
}

/** A long job in the editor (auto-crop): what it is doing, with a spinner. */
@Composable
private fun BusyBanner(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(text, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
}
