package com.vedit.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.ThemeMode
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.Formatting
import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.ExportLocation
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.ProgressDialog
import com.vedit.core.ui.SectionHeader
import com.vedit.core.ui.formatDateTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Confirm { CLEAR_CACHE, CLEAR_THUMBS, CLEAR_LOGS, STOP_MIRROR, CLEAR_PROXIES }

/** Settings (SET-01 to SET-04, SET-06 export defaults, PRJ-17, PRJ-19, INF-08) and the entry to device capabilities (DEV-01). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
const val SHOW_PREVIEW_SPEED = "Show preview speed"

@Composable
fun SettingsScreen(onOpenDeviceCapabilities: () -> Unit, onOpenLicences: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val usage by viewModel.usage.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val mirror by viewModel.mirrorStatus.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) viewModel.chooseMirrorFolder(uri)
    }
    val logLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) viewModel.exportLogs(uri)
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            message?.let { ErrorBanner(it, viewModel::dismissMessage, Modifier.padding(horizontal = 12.dp)) }

            SectionHeader("New projects")
            Group("Aspect ratio") {
                FilterChip(s.defaultOriginal, { viewModel.setOriginal() }, { Text("Original") })
                AspectRatio.PRESETS.forEach { a -> FilterChip(!s.defaultOriginal && s.defaultAspect == a, { viewModel.setAspect(a) }, { Text(a.label) }) }
            }
            Note(
                if (s.defaultOriginal) "New projects take the shape of their first video or photo. Their resolution and frame rate come from the first video (photos only: 1080p, 30 fps)."
                else "New projects are ${s.defaultAspect.label}. Their resolution and frame rate come from the first video (photos only: 1080p, 30 fps).",
            )

            SectionHeader("Export defaults")
            Group("Resolution") {
                FilterChip(s.exportDefaults.resolution == null, { viewModel.setExportResolution(null) }, { Text("Same as project") })
                ExportResolution.entries.forEach { r -> FilterChip(s.exportDefaults.resolution == r, { viewModel.setExportResolution(r) }, { Text(r.label) }) }
            }
            Group("Frame rate") {
                FilterChip(s.exportDefaults.frameRate == null, { viewModel.setExportFrameRate(null) }, { Text("Same as project") })
                ExportDefaults.FRAME_RATES.forEach { f -> FilterChip(s.exportDefaults.frameRate == f, { viewModel.setExportFrameRate(f) }, { Text(f.label) }) }
            }
            Group("Quality") {
                ExportQuality.entries.forEach { q -> FilterChip(s.exportDefaults.quality == q, { viewModel.setExportQuality(q) }, { Text(q.label) }) }
            }
            Group("Codec") {
                VideoCodec.entries.forEach { c -> FilterChip(s.exportDefaults.codec == c, { viewModel.setExportCodec(c) }, { Text(c.label) }) }
            }
            Group("Save location") {
                ExportLocation.entries.forEach { l -> FilterChip(s.exportDefaults.location == l, { viewModel.setExportLocation(l) }, { Text(l.label) }) }
            }
            Note("Auto quality matches your clips' bitrate. HEVC makes smaller files; where this phone can't encode it at a size, the export sheet says why. Gallery saves videos to Movies/VEDIT Studio and sound to Music/VEDIT Studio. Each export can still change these.")

            SectionHeader("Saving and backups")
            Group("Autosave interval") {
                AppSettings.AUTOSAVE_INTERVALS_SEC.forEach { sec ->
                    FilterChip(s.autosaveIntervalSec == sec, { viewModel.setAutosave(sec) }, { Text(if (sec < 60) "${sec}s" else "${sec / 60} min") })
                }
            }
            Note("Edits are also saved about 1.5 s after each change and whenever the app goes to the background.")
            BackupCountSlider(s.backupCount, viewModel::setBackupCount)

            SectionHeader("Backup folder")
            Note(
                if (s.backupMirrorUri == null) "Off. Choose a folder (for example in Documents) to keep a .vedit copy of every project there. It survives uninstalling the app."
                else "On: every new backup is also written as a .vedit file to the chosen folder.",
            )
            mirror.lastSuccessAtMs?.let { Note("Last mirrored ${formatDateTime(it)}") }
            mirror.lastError?.let { Text("Last mirror attempt failed: $it", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { folderLauncher.launch(null) }) { Text(if (s.backupMirrorUri == null) "Choose folder" else "Change folder") }
                if (s.backupMirrorUri != null) {
                    OutlinedButton(onClick = viewModel::mirrorNow) { Text("Mirror now") }
                    OutlinedButton(onClick = { confirm = Confirm.STOP_MIRROR }) { Text("Stop") }
                }
            }

            SectionHeader("Preview")
            PreviewSpeedSwitch(s.showPreviewSpeed, viewModel::setShowPreviewSpeed)
            PreviewPerformanceSettings(s, viewModel.proxyBytes.collectAsStateWithLifecycle().value, viewModel, onDeleteProxies = { confirm = Confirm.CLEAR_PROXIES })

            SectionHeader("AI")
            Group("CPU threads per model") {
                AppSettings.AI_THREADS.forEach { n -> FilterChip(s.aiThreads == n, { viewModel.setAiThreads(n) }, { Text("$n") }) }
            }
            Group("When a model comes in two sizes") {
                ModelPrecision.entries.forEach { p -> FilterChip(s.aiPrecision == p, { viewModel.setAiPrecision(p) }, { Text(p.label) }) }
            }
            Note("More threads finish sooner but warm the phone more. Many model archives hold each file twice: small (int8) files use about a quarter of the memory and are a little less accurate; this applies to models imported from now on. Speech models run on the CPU: their library can't tell when a faster path falls back to the CPU, so no other choice is offered. Which model each tool uses is chosen in AI Studio.")

            SectionHeader("Appearance")
            ThemeMode.entries.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(s.theme == t, onClick = { viewModel.setTheme(t) }, role = Role.RadioButton).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.theme == t, onClick = null)
                    Text(t.label, Modifier.padding(start = 12.dp))
                }
            }

            SectionHeader("Storage")
            val u = usage
            if (u == null) Note("Measuring…") else {
                Note(
                    "Project files ${Formatting.bytes(u.projectFilesBytes)} · Backups ${Formatting.bytes(u.backupsBytes)} · " +
                        "Thumbnails ${Formatting.bytes(u.thumbnailsBytes)} · Cache ${Formatting.bytes(u.cacheBytes)} · Logs ${Formatting.bytes(u.logsBytes)}",
                )
                Note("Free space: ${Formatting.bytes(u.freeBytes)} of ${Formatting.bytes(u.totalBytes)}. Imported media stay in their own folders and are not counted here.")
            }
            FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirm = Confirm.CLEAR_CACHE }) { Text("Clear cache and temp files") }
                OutlinedButton(onClick = { confirm = Confirm.CLEAR_THUMBS }) { Text("Clear thumbnails") }
                OutlinedButton(onClick = viewModel::rebuildIndex) { Text("Rebuild project list") }
            }

            SectionHeader("Diagnostics")
            NavRow("Device capabilities", "RAM, chip, GPU, codecs, thermal state and storage", onOpenDeviceCapabilities)
            FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    logLauncher.launch("vedit-log-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.txt")
                }) { Text("Export log file") }
                OutlinedButton(onClick = { confirm = Confirm.CLEAR_LOGS }) { Text("Clear log") }
            }
            Note("The log is stored only on this phone. Export it to share it yourself; the app has no network access.")

            SectionHeader("About")
            Note("VEDIT Studio ${viewModel.appInfo.versionName} (build ${viewModel.appInfo.versionCode}, ${viewModel.appInfo.buildType})")
            Note("Works fully offline. The app has no internet permission and never uploads anything.")
            NavRow("Open-source licences", "The libraries and fonts in the app and their licences", onOpenLicences)
        }
    }

    busy?.let { ProgressDialog(it, "Please wait.") }
    when (confirm) {
        Confirm.CLEAR_CACHE -> ConfirmDialog("Clear cache and temp files?", "Removes temporary files. Projects, backups and media are not affected.", "Clear",
            { confirm = null; viewModel.clearCache() }, { confirm = null })
        Confirm.CLEAR_THUMBS -> ConfirmDialog("Clear thumbnails?", "Removes all media thumbnails. They are recreated the next time each project's media is shown.", "Clear",
            { confirm = null; viewModel.clearThumbnails() }, { confirm = null })
        Confirm.CLEAR_LOGS -> ConfirmDialog("Clear the log?", "The local log file is deleted.", "Clear", { confirm = null; viewModel.clearLogs() }, { confirm = null })
        Confirm.CLEAR_PROXIES -> ConfirmDialog("Delete proxy files?", "Proxies are smaller copies of large videos for a smooth preview. Your videos and projects are not affected; exports never use proxies.", "Delete",
            { confirm = null; viewModel.clearProxies() }, { confirm = null })
        Confirm.STOP_MIRROR -> ConfirmDialog("Stop mirroring backups?", "New backups will no longer be copied to the folder. Files already there are kept.", "Stop",
            { confirm = null; viewModel.stopMirroring() }, { confirm = null })
        null -> Unit
    }
}

@Composable
private fun BackupCountSlider(current: Int, onSet: (Int) -> Unit) {
    var value by remember(current) { mutableFloatStateOf(current.toFloat()) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text("Backups kept per project: ${value.toInt()}", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { if (value.toInt() != current) onSet(value.toInt()) },
            valueRange = AppSettings.BACKUP_COUNT_RANGE.first.toFloat()..AppSettings.BACKUP_COUNT_RANGE.last.toFloat(),
            steps = AppSettings.BACKUP_COUNT_RANGE.last - AppSettings.BACKUP_COUNT_RANGE.first - 1,
        )
        Text("Older backups beyond this number are deleted.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

/** Settings › Show preview speed (FX-01): frames per second in a corner of the editor's preview; off by default. */
@Composable
fun PreviewSpeedSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(SHOW_PREVIEW_SPEED, style = MaterialTheme.typography.bodyLarge)
            Text("Frames per second, the size frames are composed at, proxies in use and dropped frames, in a corner of the editor's preview. Never part of an export.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}
