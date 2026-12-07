package com.vedit.feature.editor

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import java.time.LocalDateTime

const val EXPORT_SHEET_TAG = "ExportSheet"

/**
 * The export sheet (EXP-01..EXP-05): the size and frame rate the file will have (the project's), the
 * estimated size, where it goes, and Export. While exporting it shows progress, the time left and
 * Cancel; afterwards "Saved to …" with Open and Share, or the reason it failed.
 */
@Composable
fun ExportSheet(vm: EditorViewModel, manifest: ProjectManifest, onClose: () -> Unit) {
    val ctl = vm.export
    val check by ctl.check.collectAsStateWithLifecycle()
    val state by ctl.state.collectAsStateWithLifecycle()
    var destination by rememberSaveable { mutableStateOf<Uri?>(null) }
    var destinationName by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val ownState = state.takeIf { it.projectId() == manifest.id }
    val close = {
        // A destination created in the picker but never exported to is removed again.
        if (ownState == null) destination?.let { ctl.discard(it) }
        if (ownState != null && ownState !is ExportState.Running) ctl.acknowledge()
        onClose()
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        if (uri != null) {
            destination?.let { if (it != uri) ctl.discard(it) }
            destination = uri
            destinationName = ctl.describe(uri)
        }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        // The export runs either way; without the permission there is just no notification.
        destination?.let { if (ctl.start(it, destinationName ?: it.toString())) destination = null }
    }
    LaunchedEffect(manifest.timeline, manifest.settings) { if (ownState == null) ctl.refresh() }
    BackHandler(onBack = close)

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(onClickLabel = "Close export", onClick = close)) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.semantics { contentDescription = EXPORT_SHEET_TAG },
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
                        Text("Saved to ${ctl.describe(s.uri)}", style = MaterialTheme.typography.bodyLarge)
                        Text("${Formatting.bytes(s.bytes)} · took ${ExportService.formatRemaining(s.elapsedMs)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { launch(context, Intent(Intent.ACTION_VIEW).setDataAndType(s.uri, "video/mp4"), vm) }) { Text("Open") }
                            OutlinedButton(onClick = {
                                val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, s.uri)
                                launch(context, Intent.createChooser(send, "Share video"), vm)
                            }) { Text("Share") }
                        }
                    }
                    is ExportState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                    is ExportState.Cancelled -> Text("Export cancelled. The partial file was deleted.")
                    else -> Setup(manifest, check, state is ExportState.Running, destinationName,
                        onChoose = { pick.launch(ExportController.defaultFileName(manifest.name, LocalDateTime.now())) },
                        onExport = {
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                            if (granted) destination?.let { if (ctl.start(it, destinationName ?: it.toString())) destination = null }
                            else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        })
                }
            }
        }
    }
}

@Composable
private fun Setup(
    manifest: ProjectManifest,
    check: ExportCheck,
    otherRunning: Boolean,
    destinationName: String?,
    onChoose: () -> Unit,
    onExport: () -> Unit,
) {
    val settings = manifest.settings
    Fact("Resolution", "${settings.resolution.width}×${settings.resolution.height} (the project's size)")
    Fact("Frame rate", "${settings.frameRate.label} fps, constant")
    Fact("Format", "MP4 · H.264 video · AAC 48 kHz stereo")
    val plan = (check as? ExportCheck.Ready)?.plan ?: (check as? ExportCheck.Refused)?.plan
    Fact("Estimated size", plan?.let { "about ${Formatting.bytes(it.estimatedBytes)} (${it.videoBitrate / 1_000_000} Mbps)" } ?: "—")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Destination", style = MaterialTheme.typography.labelLarge)
            Text(destinationName ?: "Not chosen yet", maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = onChoose) { Text(if (destinationName == null) "Choose" else "Change") }
    }
    when (check) {
        ExportCheck.Checking -> Text("Checking the project, the encoder and free space…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        is ExportCheck.Refused -> check.reasons.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        is ExportCheck.Ready -> Text(
            "Encoder: ${check.encoderName} (${if (check.hardware) "hardware" else "software"}) · ${Formatting.bytes(check.freeBytes)} free",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (otherRunning) Text("Another project is exporting. Wait for it to finish.", color = MaterialTheme.colorScheme.error)
    Button(onClick = onExport, Modifier.fillMaxWidth(), enabled = check is ExportCheck.Ready && destinationName != null && !otherRunning) { Text("Export") }
}

@Composable
private fun Running(s: ExportState.Running, onCancel: () -> Unit) {
    val p = s.progress
    Text("Exporting \"${s.displayName}\"", maxLines = 2, overflow = TextOverflow.Ellipsis)
    LinearProgressIndicator(progress = { p.fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
    val text = when {
        s.phase == ExportState.Phase.SAVING -> "Saving to the chosen place…"
        p.thermalPaused -> "Paused: the phone is too hot. It continues once it cools down."
        else -> "${(p.fraction * 100).toInt()}%" + (p.remainingMs?.let { " · about ${ExportService.formatRemaining(it)} left" } ?: "")
    }
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("You can turn the screen off or leave the app; the notification shows progress.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = onCancel) { Text("Cancel export") }
}

@Composable
private fun Fact(label: String, value: String) {
    Row {
        Text(label, Modifier.weight(0.4f), style = MaterialTheme.typography.labelLarge)
        Text(value, Modifier.weight(0.6f), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun ExportState.projectId(): String? = when (this) {
    is ExportState.Running -> projectId
    is ExportState.Done -> projectId
    is ExportState.Failed -> projectId
    is ExportState.Cancelled -> projectId
    ExportState.Idle -> null
}

private fun launch(context: android.content.Context, intent: Intent, vm: EditorViewModel) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        vm.showMessage("No app on this phone can open an MP4 video.")
    }
}
