package com.vedit.feature.editor

import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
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
import com.vedit.core.project.AutosaveState
import com.vedit.core.ui.EmptyState
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.InfoBanner
import com.vedit.core.ui.ErrorState
import com.vedit.core.ui.LoadingState
import com.vedit.core.ui.ProgressDialog
import com.vedit.core.ui.TextInputDialog
import com.vedit.feature.editor.timeline.TimelinePanel
import com.vedit.feature.media.IMPORT_TYPES
import com.vedit.feature.media.ImportReportDialog
import kotlinx.coroutines.delay

/**
 * The editor workspace (UI-05), landscape: media and preview on top, the selection toolbar, then the
 * timeline. Opened from a project, or from the Editor tab, which resumes the last project (UI-06).
 */
@Composable
fun EditorScreen(
    onBack: () -> Unit,
    onOpenProjectWorkspace: (projectId: String) -> Unit,
    onGoToProjects: () -> Unit,
    viewModel: EditorViewModel = hiltViewModel(),
) {
    EditorWindowMode()
    val load by viewModel.load.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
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

@Composable
private fun Editor(vm: EditorViewModel, session: ProjectSession, onBack: () -> Unit, onOpenProjectWorkspace: (String) -> Unit) {
    val manifest by session.manifest.collectAsStateWithLifecycle()
    val history by session.history.collectAsStateWithLifecycle()
    val saveState by session.saveState.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val clipboard by vm.clipboard.items.collectAsStateWithLifecycle()
    val importProgress by vm.importProgress.collectAsStateWithLifecycle()
    val importReport by vm.importReport.collectAsStateWithLifecycle()
    val fm = remember(manifest.settings.frameRate) { FrameMath(manifest.settings.frameRate) }
    var photoDuration by rememberSaveable { mutableStateOf<String?>(null) }
    var markerName by rememberSaveable { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> -> vm.import(uris) }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
        Row(Modifier.fillMaxWidth().weight(0.44f)) {
            Column(Modifier.width(260.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to projects") }
                    Column(Modifier.weight(1f)) {
                        Text(manifest.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(saveLabel(saveState), maxLines = 1, style = MaterialTheme.typography.labelSmall,
                            color = if (saveState is AutosaveState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onOpenProjectWorkspace(session.id) }) {
                        Icon(Icons.Outlined.Tune, contentDescription = "Project media, settings and backups")
                    }
                }
                MediaPanel(vm, manifest, onImport = { importLauncher.launch(IMPORT_TYPES) }, Modifier.weight(1f))
            }
            VerticalDivider()
            PreviewPane(vm, manifest, Modifier.weight(1f).fillMaxHeight())
            VerticalDivider()
            ControlGrid(vm, view, history, Modifier.width(176.dp).fillMaxHeight().padding(4.dp))
        }
        SelectionToolbar(vm, view, manifest.timeline, fm, clipboard.isNotEmpty(), onPhotoDuration = { photoDuration = it }, onRenameMarker = { markerName = it })
        Box(Modifier.fillMaxWidth().weight(0.56f)) {
            TimelinePanel(vm, session, Modifier.fillMaxSize())
            message?.let { m ->
                LaunchedEffect(m) { delay(MESSAGE_MS); vm.dismissMessage() }
                val placement = Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth(0.8f)
                if (m.error) ErrorBanner(m.text, vm::dismissMessage, placement, actionLabel = "OK")
                else InfoBanner(m.text, vm::dismissMessage, placement, actionLabel = "OK")
            }
        }
    }

    photoDuration?.let { id ->
        val clip = manifest.timeline.clip(id)
        if (clip == null) photoDuration = null else TextInputDialog(
            "Photo duration", "Seconds", "%.2f".format(java.util.Locale.ROOT, clip.durationUs / 1_000_000.0), "Set",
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
    importProgress?.let { ProgressDialog("Importing media…", "File ${it.done + 1} of ${it.total}", it.done.toFloat() / it.total) }
    importReport?.let { ImportReportDialog(it, vm::dismissImportReport) }
}

private const val MESSAGE_MS = 6_000L
private const val MAX_PHOTO_SECONDS = 3600

private fun saveLabel(s: AutosaveState): String = when (s) {
    AutosaveState.Idle -> "All changes saved"
    AutosaveState.Dirty -> "Unsaved changes…"
    AutosaveState.Saving -> "Saving…"
    is AutosaveState.Saved -> "Saved"
    is AutosaveState.Failed -> "Save failed: ${s.message}"
}

/** The editor is landscape with the system bars hidden (swipe to show them); leaving it restores portrait. */
@Composable
private fun EditorWindowMode() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
}
