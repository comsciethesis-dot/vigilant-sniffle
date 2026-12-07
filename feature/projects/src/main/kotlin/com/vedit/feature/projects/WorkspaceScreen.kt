package com.vedit.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.data.ProjectSession
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.model.Formatting
import com.vedit.core.project.AutosaveState
import com.vedit.core.project.BackupInfo
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.ErrorState
import com.vedit.core.ui.LoadingState
import com.vedit.core.ui.ProgressDialog
import com.vedit.core.ui.SectionHeader
import com.vedit.core.ui.TextInputDialog
import com.vedit.core.ui.formatDateTime
import com.vedit.feature.media.MediaBinTab

private enum class WorkspaceTab(val label: String) { MEDIA("Media"), SETTINGS("Project settings"), BACKUPS("Backups") }

/** A project's workspace, opened from the editor: media bin, project settings and backups. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    onBack: () -> Unit,
    onPreview: (mediaId: String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: WorkspaceViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(WorkspaceTab.MEDIA) }
    val session = (state as? WorkspaceState.Ready)?.session
    val manifest = session?.manifest?.collectAsStateWithLifecycle()?.value
    val saveState = session?.saveState?.collectAsStateWithLifecycle()?.value

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(manifest?.name ?: "Project", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        saveState?.let { Text(saveLabel(it), style = MaterialTheme.typography.labelSmall, color = if (it is AutosaveState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to the editor") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                WorkspaceState.Loading -> LoadingState("Opening project…")
                is WorkspaceState.Failed -> ErrorState("This project could not be opened.\n\n${s.message}", onRetry = viewModel::open)
                is WorkspaceState.Ready -> {
                    PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                        WorkspaceTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t; if (t == WorkspaceTab.BACKUPS) viewModel.loadBackups() }, text = { Text(t.label) }) }
                    }
                    message?.let { ErrorBanner(it, viewModel::dismissMessage, Modifier.padding(12.dp)) }
                    when (tab) {
                        WorkspaceTab.MEDIA -> MediaBinTab(onPreview = onPreview)
                        WorkspaceTab.SETTINGS -> SettingsTab(s.session, viewModel)
                        WorkspaceTab.BACKUPS -> BackupsTab(viewModel, onOpenSettings)
                    }
                }
            }
        }
    }
    busy?.let { ProgressDialog(it, "Please wait.") }
}

private fun saveLabel(s: AutosaveState): String = when (s) {
    AutosaveState.Idle -> "All changes saved"
    AutosaveState.Dirty -> "Unsaved changes…"
    AutosaveState.Saving -> "Saving…"
    is AutosaveState.Saved -> "Saved"
    is AutosaveState.Failed -> "Save failed: ${s.message}"
}

@Composable
private fun SettingsTab(session: ProjectSession, viewModel: WorkspaceViewModel) {
    val m by session.manifest.collectAsStateWithLifecycle()
    var editName by rememberSaveable { mutableStateOf(false) }
    var editFolder by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        InfoRow("Name", m.name) { editName = true }
        InfoRow("Folder", m.folder ?: "None") { editFolder = true }
        ProjectSettingsFields(m.settings, viewModel::updateSettings)
        SectionHeader("About this project", Modifier.padding(top = 8.dp))
        Text("Created ${formatDateTime(m.createdAtMs)}", style = MaterialTheme.typography.bodySmall)
        Text("Last saved ${formatDateTime(m.modifiedAtMs)}", style = MaterialTheme.typography.bodySmall)
        Text("${m.media.size} media items · project format ${m.schemaVersion}", style = MaterialTheme.typography.bodySmall)
        Text("Changes are saved automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (editName) TextInputDialog("Rename project", "Name", m.name, "Rename", { editName = false; viewModel.rename(it) }, { editName = false })
    if (editFolder) TextInputDialog("Project folder", "Folder (leave empty for none)", m.folder.orEmpty(), "Save",
        { editFolder = false; viewModel.setFolder(it) }, { editFolder = false }, validate = { null })
}

@Composable
private fun InfoRow(label: String, value: String, onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, "Edit $label") }
    }
}

@Composable
private fun BackupsTab(viewModel: WorkspaceViewModel, onOpenSettings: () -> Unit) {
    val backups by viewModel.backups.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val mirror by viewModel.mirrorStatus.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                "The last ${settings.backupCount} backups of this project are kept. A backup is made when you open the project " +
                    "(at most every ${ProjectSessionManager.BACKUP_INTERVAL_MS / 60000} minutes) and while you edit. Restoring replaces the project with the backup; the current state is backed up first.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        item { Button(onClick = viewModel::backupNow) { Text("Back up now") } }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Column(Modifier.padding(12.dp)) {
                    if (settings.backupMirrorUri == null) {
                        Text("Backups are only stored inside the app. Uninstalling the app deletes them.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = onOpenSettings, Modifier.padding(top = 8.dp)) { Text("Choose a backup folder in Settings") }
                    } else {
                        Text("Backups are also mirrored to the folder chosen in Settings, which survives uninstalling.", style = MaterialTheme.typography.bodySmall)
                        mirror.lastSuccessAtMs?.let { Text("Last mirrored ${formatDateTime(it)}", style = MaterialTheme.typography.bodySmall) }
                        mirror.lastError?.let { Text("Last mirror attempt failed: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        if (backups.isEmpty()) item { Text("No backups yet.", style = MaterialTheme.typography.bodyMedium) }
        items(backups, key = { it.fileName }) { b -> BackupRow(b) { confirm = b.fileName } }
    }
    confirm?.let { name ->
        val b = backups.firstOrNull { it.fileName == name }
        if (b != null) {
            ConfirmDialog(
                "Restore this backup?",
                "The project will be replaced with the backup from ${formatDateTime(b.createdAtMs)} (\"${b.projectName}\", ${b.mediaCount} media). The current state is backed up first.",
                "Restore", onConfirm = { confirm = null; viewModel.restore(b) }, onDismiss = { confirm = null },
            )
        } else confirm = null
    }
}

@Composable
private fun BackupRow(b: BackupInfo, onRestore: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(formatDateTime(b.createdAtMs), style = MaterialTheme.typography.titleSmall)
                if (b.isValid) {
                    Text("\"${b.projectName}\" · ${b.mediaCount} media · ${Formatting.bytes(b.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Unreadable: ${b.errorMessage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (b.isValid) OutlinedButton(onClick = onRestore) { Text("Restore") }
        }
    }
}
