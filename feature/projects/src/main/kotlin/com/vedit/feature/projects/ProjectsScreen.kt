package com.vedit.feature.projects

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.data.ProjectSort
import com.vedit.core.data.db.ProjectEntity
import com.vedit.core.project.VeditArchive
import com.vedit.core.ui.ChoiceDialog
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.EmptyState
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.LoadingState
import com.vedit.core.ui.MessageDialog
import com.vedit.core.ui.ProgressDialog
import com.vedit.core.ui.SectionHeader
import com.vedit.core.ui.TextInputDialog
import com.vedit.core.ui.formatDateTime
import com.vedit.feature.media.PickVideosAndPhotos

private sealed interface ProjectDialog {
    data class Rename(val p: ProjectEntity) : ProjectDialog
    data class Duplicate(val p: ProjectEntity) : ProjectDialog
    data class Delete(val p: ProjectEntity) : ProjectDialog
    data class Folder(val p: ProjectEntity) : ProjectDialog
    data class NewFolder(val p: ProjectEntity) : ProjectDialog
}

/** Projects home (PRJ-01, 05–10, 16, 18): New project (photo picker), search, sort, folders, recents and project actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
    onOpenProject: (String) -> Unit,
    incomingVedit: Uri? = null,
    onIncomingHandled: () -> Unit = {},
    viewModel: ProjectsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val recovery by viewModel.recoveryOffers.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<ProjectDialog?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var sortOpen by remember { mutableStateOf(false) }
    var exportTarget by remember { mutableStateOf<ProjectEntity?>(null) }

    LaunchedEffect(Unit) { viewModel.openProject.collect { onOpenProject(it) } }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val p = exportTarget
        exportTarget = null
        if (uri != null && p != null) viewModel.exportVedit(p, uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) viewModel.importVedit(uri)
    }
    // New project (PRJ-01, PRJ-22): a sheet for the canvas shape and colour, then the system photo picker (Add creates
    // the project and opens the editor, cancel creates nothing) or an empty project on just the colour.
    var sheet by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<NewProjectChoice?>(null) }
    val folderName = (state.folderFilter as? FolderFilter.Named)?.name
    val newProject = rememberLauncherForActivityResult(PickVideosAndPhotos()) { uris: List<Uri> ->
        viewModel.createFromMedia(uris, folderName, choice = picked)
    }
    val startNewProject = { sheet = true }
    if (sheet) {
        NewProjectSheet(
            initial = NewProjectChoice.from(state.settings),
            onPickMedia = { c -> sheet = false; picked = c; newProject.launch(PickVideosAndPhotos.REQUEST) },
            onColourOnly = { c -> sheet = false; viewModel.createWithColour(c, folderName) },
            onDismiss = { sheet = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Projects") },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                        Icon(Icons.Outlined.FileOpen, "Import a .vedit project file")
                    }
                    Box {
                        IconButton(onClick = { sortOpen = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sort projects") }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            ProjectSort.entries.forEach { s ->
                                DropdownMenuItem(text = { Text((if (s == state.sort) "✓ " else "") + s.label) }, onClick = { sortOpen = false; viewModel.setSort(s) })
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            // The button's own name: the label inside is not always merged into it (UI-09).
            ExtendedFloatingActionButton(
                onClick = startNewProject, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("New project") },
                modifier = Modifier.semantics { contentDescription = "New project" },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) {
                LoadingState("Loading projects…")
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    item {
                        OutlinedTextField(
                            value = state.query, onValueChange = viewModel::setQuery, singleLine = true,
                            placeholder = { Text("Search projects") },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = if (state.query.isNotEmpty()) { { IconButton(onClick = { viewModel.setQuery("") }) { Icon(Icons.Outlined.Close, "Clear search") } } } else null,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    message?.let { m -> item { ErrorBanner(m, viewModel::dismissMessage, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) } }
                    if (state.folders.isNotEmpty()) {
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item { FilterChip(state.folderFilter == FolderFilter.All, { viewModel.setFolderFilter(FolderFilter.All) }, { Text("All") }) }
                                item { FilterChip(state.folderFilter == FolderFilter.None, { viewModel.setFolderFilter(FolderFilter.None) }, { Text("No folder") }) }
                                items(state.folders) { f ->
                                    FilterChip(state.folderFilter == FolderFilter.Named(f), { viewModel.setFolderFilter(FolderFilter.Named(f)) }, { Text(f) })
                                }
                            }
                        }
                    }
                    if (state.recent.isNotEmpty()) {
                        item { SectionHeader("Recent") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                                items(state.recent, key = { it.id }) { p -> RecentProjectCard(p, viewModel.thumbnail(p)) { onOpenProject(p.id) } }
                            }
                        }
                    }
                    if (state.projects.isNotEmpty()) item { SectionHeader("All projects (${state.projects.size})") }
                    items(state.projects, key = { it.id }) { p ->
                        ProjectCard(p, viewModel.thumbnail(p), onOpen = { if (p.loadError == null) onOpenProject(p.id) else menuFor = p.id }, onMenu = { menuFor = p.id }) {
                            DropdownMenu(expanded = menuFor == p.id, onDismissRequest = { menuFor = null }) {
                                if (p.loadError == null) {
                                    DropdownMenuItem(text = { Text("Open") }, onClick = { menuFor = null; onOpenProject(p.id) })
                                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; dialog = ProjectDialog.Rename(p) })
                                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuFor = null; dialog = ProjectDialog.Duplicate(p) })
                                    DropdownMenuItem(text = { Text("Move to folder…") }, onClick = { menuFor = null; dialog = ProjectDialog.Folder(p) })
                                    DropdownMenuItem(text = { Text("Export .vedit…") }, onClick = {
                                        menuFor = null
                                        exportTarget = p
                                        exportLauncher.launch("${p.name}.${VeditArchive.EXTENSION}")
                                    })
                                }
                                DropdownMenuItem(text = { Text("Delete") }, onClick = { menuFor = null; dialog = ProjectDialog.Delete(p) })
                            }
                        }
                    }
                    if (state.projects.isEmpty()) {
                        item {
                            if (state.query.isNotBlank() || state.folderFilter != FolderFilter.All) {
                                EmptyState(Icons.Outlined.Search, "No matching projects", "Nothing matches the search or folder filter.",
                                    actionLabel = "Clear filters", onAction = { viewModel.setQuery(""); viewModel.setFolderFilter(FolderFilter.All) })
                            } else {
                                EmptyState(Icons.Outlined.Movie, "No projects yet", "Tap New project and pick your videos and photos; they go on the timeline in the order you pick them. Everything stays on this phone.",
                                    actionLabel = "New project", onAction = startNewProject)
                            }
                        }
                    }
                }
            }
        }
    }

    busy?.let { ProgressDialog(it, "Please wait.") }
    incomingVedit?.let { uri -> IncomingVeditDialog(uri, viewModel, onIncomingHandled) }
    recovery.firstOrNull()?.let { offer ->
        if (offer.hasValidSave) {
            ConfirmDialog(
                "VEDIT Studio closed unexpectedly",
                "\"${offer.projectName}\" was open when the app stopped. The newest valid save is from ${offer.savedAtMs?.let(::formatDateTime) ?: "an unknown time"}" +
                    (offer.backupFileName?.let { " (backup $it, because the project file was damaged)" } ?: "") + ". Open it now?",
                "Open newest save", onConfirm = { viewModel.openRecovery(offer) }, onDismiss = { viewModel.dismissRecovery(offer) }, dismissLabel = "Not now",
            )
        } else {
            MessageDialog("VEDIT Studio closed unexpectedly", "A project was open when the app stopped, but no valid save of it could be found. It is listed as unreadable on the projects screen.") {
                viewModel.dismissRecovery(offer)
            }
        }
    }
    when (val d = dialog) {
        is ProjectDialog.Rename -> TextInputDialog("Rename project", "Name", d.p.name, "Rename", { dialog = null; viewModel.rename(d.p, it) }, { dialog = null })
        is ProjectDialog.Duplicate -> TextInputDialog("Duplicate project", "Name of the copy", "${d.p.name} (copy)", "Duplicate", { dialog = null; viewModel.duplicate(d.p, it) }, { dialog = null })
        is ProjectDialog.Delete -> ConfirmDialog(
            "Delete \"${d.p.name}\"?",
            "The project, its thumbnails and its backups are deleted from this phone. Your imported video, photo and audio files are not touched." +
                " Backups mirrored to a folder you chose are kept.",
            "Delete", onConfirm = { dialog = null; viewModel.delete(d.p) }, onDismiss = { dialog = null }, destructive = true,
        )
        is ProjectDialog.Folder -> ChoiceDialog<String?>(
            "Move \"${d.p.name}\" to", listOf<String?>(null) + state.folders, { it ?: "No folder" },
            onChoose = { dialog = null; viewModel.setFolder(d.p, it) }, onDismiss = { dialog = null },
            extraActionLabel = "New folder…", onExtraAction = { dialog = ProjectDialog.NewFolder(d.p) },
        )
        is ProjectDialog.NewFolder -> TextInputDialog("New folder", "Folder name", "", "Move", { dialog = null; viewModel.setFolder(d.p, it) }, { dialog = null })
        null -> Unit
    }
}

/** PRJ-21: a .vedit file opened from a file manager is imported only after the owner confirms. */
@Composable
private fun IncomingVeditDialog(uri: Uri, viewModel: ProjectsViewModel, onHandled: () -> Unit) {
    val name by produceState<String?>(null, uri) { value = viewModel.displayName(uri) }
    val n = name
    if (n != null && !n.endsWith(".vedit", ignoreCase = true)) {
        MessageDialog(
            "Not a VEDIT project",
            "\"$n\" is not a .vedit project file. VEDIT Studio opens .vedit files made with Export on the Projects screen.",
            onHandled,
        )
    } else {
        ConfirmDialog(
            "Import project?",
            "Import ${n?.let { "\"$it\"" } ?: "this file"} as a project? A .vedit file holds the project and its thumbnails, " +
                "not the media files; media that isn't on this phone is marked missing and can be relinked.",
            "Import",
            onConfirm = { onHandled(); viewModel.importVedit(uri) },
            onDismiss = onHandled,
        )
    }
}
