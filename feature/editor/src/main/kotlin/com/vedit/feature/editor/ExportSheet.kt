package com.vedit.feature.editor

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.Formatting
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.export.ExportService
import com.vedit.engine.export.ExportState

const val EXPORT_SHEET_TAG = "ExportSheet"

/**
 * The export sheet (EXP-01..EXP-09), CapCut-style: file name, resolution (720p to 4K at the project's
 * shape; sizes the encoder can't make are disabled with the reason), frame rate, quality (Auto by
 * default), the size estimate (live), and the save location (the gallery by default, or a document picked
 * with Change). While exporting it shows progress, the time left and Cancel; afterwards "Saved to …"
 * with Open and Share, or the reason it failed.
 */
@Composable
fun ExportSheet(vm: EditorViewModel, manifest: ProjectManifest, onClose: () -> Unit) {
    val ctl = vm.export
    val check by ctl.check.collectAsStateWithLifecycle()
    val state by ctl.state.collectAsStateWithLifecycle()
    val setup by ctl.setup.collectAsStateWithLifecycle()
    val choices by ctl.choices.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val ownState = state.takeIf { it.projectId() == manifest.id }
    val close = {
        if (ownState == null) ctl.close()
        if (ownState != null && ownState !is ExportState.Running) ctl.acknowledge()
        onClose()
    }
    val queue by ctl.queue.collectAsStateWithLifecycle()
    val history by ctl.history.collectAsStateWithLifecycle()
    // The picker creates a document of the chosen format's type (EXP-13).
    val mime = setup?.options?.format?.mimeType ?: "video/mp4"
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri -> if (uri != null) ctl.useDocument(uri) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        // The export runs either way; without the permission there is just no notification.
        ctl.start()
    }
    LaunchedEffect(Unit) { if (ownState !is ExportState.Running) ctl.open(vm.exportDefaults.value, manifest) }
    LaunchedEffect(manifest.timeline, manifest.settings) { if (ownState == null) ctl.refresh() }
    BackHandler(onBack = close)

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(onClickLabel = "Close export", onClick = close)) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.92f).pointerInput(Unit) { detectTapGestures { } }.semantics { contentDescription = EXPORT_SHEET_TAG },
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Export", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = close) { Icon(Icons.Outlined.Close, contentDescription = "Close export") }
                }
                when (val s = ownState) {
                    is ExportState.Running -> Running(s, onCancel = ctl::cancel)
                    is ExportState.Done -> {
                        Text("Saved to ${ctl.describe(s)}", style = MaterialTheme.typography.bodyLarge)
                        Text("${Formatting.bytes(s.bytes)} · took ${ExportService.formatRemaining(s.elapsedMs)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { openExport(context, s.uri, s.mimeType, vm) }) { Text("Open") }
                            OutlinedButton(onClick = { shareExport(context, s.uri, s.mimeType, vm) }) { Text("Share") }
                        }
                    }
                    is ExportState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                    is ExportState.Cancelled -> Text("Export cancelled. The partial file was deleted.")
                    else -> setup?.let { su ->
                        ExportSetupForm(
                            manifest, su, choices, check, otherRunning = state is ExportState.Running, ctl = ctl,
                            onLoudness = vm::setExportLoudness,
                            onChange = { pick.launch(ExportController.fileName(su.baseName, su.options.format)) },
                            onExport = {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                                if (granted) ctl.start() else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                        )
                    }
                }
                ExportQueueList(queue, onRemove = ctl::removeQueued)
                ExportHistoryList(
                    history.forProject(manifest.id),
                    onOpen = { r -> r.uri?.let { openExport(context, android.net.Uri.parse(it), r.mimeType, vm) } },
                    onShare = { r -> r.uri?.let { shareExport(context, android.net.Uri.parse(it), r.mimeType, vm) } },
                    onForget = { ctl.forget(it.id) },
                )
            }
        }
    }
}

internal fun openExport(context: android.content.Context, uri: android.net.Uri, mime: String, vm: EditorViewModel) =
    launch(context, Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime), vm, mime)

internal fun shareExport(context: android.content.Context, uri: android.net.Uri, mime: String, vm: EditorViewModel) {
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
    launch(context, Intent.createChooser(send, if (mime.startsWith("audio/")) "Share sound" else "Share video"), vm, mime)
}

@Composable
private fun Running(s: ExportState.Running, onCancel: () -> Unit) {
    val p = s.progress
    Text("Exporting \"${s.displayName}\"", maxLines = 2, overflow = TextOverflow.Ellipsis)
    LinearProgressIndicator(progress = { p.fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
    val text = when {
        s.phase == ExportState.Phase.SAVING -> "Saving to the chosen place…"
        p.thermalPaused -> "Paused: the phone is too hot. It continues once it cools down."
        s.phase == ExportState.Phase.MEASURING -> "Measuring the loudness of the whole mix… ${(p.fraction * 100).toInt()}%"
        else -> "${(p.fraction * 100).toInt()}%" + (p.remainingMs?.let { " · about ${ExportService.formatRemaining(it)} left" } ?: "") +
            (if (p.slowed) " · running slower: the phone is warm" else "")
    }
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("You can turn the screen off or leave the app; the notification shows progress.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = onCancel) { Text("Cancel export") }
}

private fun ExportState.projectId(): String? = when (this) {
    is ExportState.Running -> projectId
    is ExportState.Done -> projectId
    is ExportState.Failed -> projectId
    is ExportState.Cancelled -> projectId
    ExportState.Idle -> null
}

private fun launch(context: android.content.Context, intent: Intent, vm: EditorViewModel, mime: String) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        vm.showMessage("No app on this phone can open this file ($mime).")
    } catch (e: SecurityException) {
        vm.showMessage("The file can't be opened any more: ${e.message ?: "access was removed"}. It may have been moved or deleted.")
    }
}
