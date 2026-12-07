package com.vedit.feature.media

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.MediaBin
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.ui.ChoiceDialog
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.EmptyState
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.MessageDialog
import com.vedit.core.ui.ProgressDialog
import com.vedit.core.ui.TextInputDialog

private sealed interface BinDialog {
    data object Create : BinDialog
    data class Rename(val bin: MediaBin) : BinDialog
    data class Delete(val bin: MediaBin) : BinDialog
    data class MoveItem(val item: MediaItem) : BinDialog
    data class CreateFor(val item: MediaItem) : BinDialog
}

/** The open project's media bin (MED-01, 06, 09–13). */
@Composable
fun MediaBinTab(onPreview: (mediaId: String) -> Unit, viewModel: MediaViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.importProgress.collectAsStateWithLifecycle()
    val report by viewModel.importReport.collectAsStateWithLifecycle()
    val relink by viewModel.relink.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var menuFor by remember { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<MediaItem?>(null) }
    var confirmRemove by remember { mutableStateOf<MediaItem?>(null) }
    var askRelink by remember { mutableStateOf<MediaItem?>(null) }
    var binDialog by remember { mutableStateOf<BinDialog?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        viewModel.import(uris)
    }
    val relinkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        viewModel.relinkPicked(uri)
    }
    LaunchedEffect(relink) {
        val r = relink
        if (r is RelinkUi.Picking) relinkLauncher.launch(arrayOf(mimeFor(r.item.type)))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            MediaToolbar(state, viewModel, onNewBin = { binDialog = BinDialog.Create }, onEditBin = { bin -> binDialog = BinDialog.Rename(bin) }, onDeleteBin = { binDialog = BinDialog.Delete(it) })
            if (state.checkingMissing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.missing.isNotEmpty()) {
                ErrorBanner(
                    "${state.missing.size} media file(s) can't be found. They are flagged \"Missing\"; tap one to relink it.",
                    onDismiss = { viewModel.setQuery { it.copy(filter = MediaFilter.MISSING) } },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    actionLabel = "Show",
                )
            }
            message?.let { ErrorBanner(it, onDismiss = viewModel::dismissMessage, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
            when {
                state.all.isEmpty() -> EmptyState(
                    Icons.Outlined.VideoLibrary, "No media yet",
                    "Import videos, photos and audio. Files stay where they are; the project keeps a reference to them and never changes them.",
                    actionLabel = "Import media", onAction = { importLauncher.launch(IMPORT_TYPES) },
                )
                state.visible.isEmpty() -> EmptyState(Icons.Outlined.Search, "Nothing matches", "No media match the current search, filter or bin.",
                    actionLabel = "Show all media", onAction = { viewModel.setQuery { MediaQuery(sort = it.sort) } })
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(112.dp),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 96.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.visible, key = { it.id }) { item ->
                        val missingReason = state.missing[item.id]
                        MediaTile(
                            item = item,
                            thumbnail = viewModel.thumbnailFile(item),
                            thumbVersion = state.thumbVersion,
                            missing = missingReason != null,
                            onClick = { if (missingReason != null) askRelink = item else onPreview(item.id) },
                            onMenu = { menuFor = item.id },
                        ) {
                            DropdownMenu(expanded = menuFor == item.id, onDismissRequest = { menuFor = null }) {
                                if (missingReason == null) DropdownMenuItem(text = { Text("Preview") }, onClick = { menuFor = null; onPreview(item.id) })
                                DropdownMenuItem(text = { Text("Details") }, onClick = { menuFor = null; details = item })
                                DropdownMenuItem(text = { Text(if (item.favorite) "Remove from favorites" else "Add to favorites") }, onClick = { menuFor = null; viewModel.toggleFavorite(item) })
                                DropdownMenuItem(text = { Text("Move to bin…") }, onClick = { menuFor = null; binDialog = BinDialog.MoveItem(item) })
                                DropdownMenuItem(text = { Text("Relink file…") }, onClick = { menuFor = null; viewModel.startRelink(item) })
                                DropdownMenuItem(text = { Text("Remove from project") }, onClick = { menuFor = null; confirmRemove = item })
                            }
                        }
                    }
                }
            }
        }
        if (state.all.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { importLauncher.launch(IMPORT_TYPES) },
                icon = { Icon(Icons.Outlined.FileUpload, null) },
                text = { Text("Import") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }

    progress?.let { ProgressDialog("Importing media", "Checking file ${minOf(it.done + 1, it.total)} of ${it.total}…", it.done.toFloat() / it.total) }
    report?.let { ImportReportDialog(it, viewModel::dismissReport) }
    details?.let { item -> MediaDetailsDialog(item, state.missing[item.id]) { details = null } }
    confirmRemove?.let { item ->
        ConfirmDialog(
            "Remove from project?",
            "\"${item.displayName}\" will be removed from this project. The file on your phone is not changed or deleted.",
            "Remove", onConfirm = { confirmRemove = null; viewModel.remove(item) }, onDismiss = { confirmRemove = null }, destructive = true,
        )
    }
    askRelink?.let { item ->
        ConfirmDialog(
            "File missing",
            "\"${item.displayName}\" can't be opened: ${state.missing[item.id] ?: "unknown reason"}\n\nChoose the file again to relink it. VEDIT Studio checks that it is the same file.",
            "Relink…", onConfirm = { askRelink = null; viewModel.startRelink(item) }, onDismiss = { askRelink = null },
        )
    }
    when (val r = relink) {
        is RelinkUi.Checking -> ProgressDialog("Checking file", "Comparing the chosen file with \"${r.item.displayName}\"…")
        is RelinkUi.ConfirmMismatch -> ConfirmDialog(
            "This looks like a different file",
            "The chosen file does not match \"${r.item.displayName}\":\n\n" + r.check.differences.joinToString("\n") { "• $it" } +
                "\n\nRelink anyway? The project will use the chosen file and its details.",
            "Relink anyway", onConfirm = viewModel::confirmMismatch, onDismiss = viewModel::dismissRelink, destructive = true,
        )
        is RelinkUi.Failed -> MessageDialog("Relink failed", r.message, viewModel::dismissRelink)
        else -> Unit
    }
    when (val d = binDialog) {
        BinDialog.Create -> TextInputDialog("New bin", "Bin name", "", "Create", { binDialog = null; viewModel.createBin(it, moveItem = null) }, { binDialog = null })
        is BinDialog.CreateFor -> TextInputDialog("New bin", "Bin name", "", "Create and move", { name ->
            binDialog = null
            viewModel.createBin(name, moveItem = d.item)
        }, { binDialog = null })
        is BinDialog.Rename -> TextInputDialog("Rename bin", "Bin name", d.bin.name, "Rename", { binDialog = null; viewModel.renameBin(d.bin, it) }, { binDialog = null })
        is BinDialog.Delete -> ConfirmDialog("Delete bin?", "The bin \"${d.bin.name}\" is deleted. Its media stay in the project.", "Delete bin",
            onConfirm = { binDialog = null; viewModel.deleteBin(d.bin) }, onDismiss = { binDialog = null }, destructive = true)
        is BinDialog.MoveItem -> ChoiceDialog<MediaBin?>(
            "Move \"${d.item.displayName}\" to", listOf<MediaBin?>(null) + state.bins, { it?.name ?: "No bin" },
            onChoose = { binDialog = null; viewModel.moveToBin(d.item, it?.id) }, onDismiss = { binDialog = null },
            extraActionLabel = "New bin…", onExtraAction = { binDialog = BinDialog.CreateFor(d.item) },
        )
        null -> Unit
    }
}

@Composable
private fun MediaToolbar(
    state: MediaUiState,
    viewModel: MediaViewModel,
    onNewBin: () -> Unit,
    onEditBin: (MediaBin) -> Unit,
    onDeleteBin: (MediaBin) -> Unit,
) {
    var sortOpen by remember { mutableStateOf(false) }
    var binMenu by remember { mutableStateOf(false) }
    val q = state.query
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q.search,
                onValueChange = { v -> viewModel.setQuery { it.copy(search = v) } },
                placeholder = { Text("Search media") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (q.search.isNotEmpty()) { { IconButton(onClick = { viewModel.setQuery { it.copy(search = "") } }) { Icon(Icons.Outlined.Close, "Clear search") } } } else null,
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { sortOpen = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sort media") }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    MediaSort.entries.forEach { s ->
                        DropdownMenuItem(text = { Text((if (s == q.sort) "✓ " else "") + s.label) }, onClick = { sortOpen = false; viewModel.setQuery { it.copy(sort = s) } })
                    }
                }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(MediaFilter.entries.filter { it != MediaFilter.MISSING || state.missing.isNotEmpty() }) { f ->
                val label = if (f == MediaFilter.MISSING) "Missing (${state.missing.size})" else f.label
                FilterChip(selected = q.filter == f, onClick = { viewModel.setQuery { it.copy(filter = f) } }, label = { Text(label) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = q.bin == BinSelection.All, onClick = { viewModel.setQuery { it.copy(bin = BinSelection.All) } }, label = { Text("All bins") }) }
                if (state.bins.isNotEmpty()) {
                    item { FilterChip(selected = q.bin == BinSelection.Unsorted, onClick = { viewModel.setQuery { it.copy(bin = BinSelection.Unsorted) } }, label = { Text("No bin") }) }
                }
                items(state.bins, key = { it.id }) { bin ->
                    FilterChip(selected = q.bin == BinSelection.Bin(bin.id), onClick = { viewModel.setQuery { it.copy(bin = BinSelection.Bin(bin.id)) } }, label = { Text(bin.name) })
                }
                item { AssistChip(onClick = onNewBin, label = { Text("New bin") }, leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) }) }
            }
            val selected = (q.bin as? BinSelection.Bin)?.let { sel -> state.bins.firstOrNull { it.id == sel.id } }
            if (selected != null) {
                Box {
                    IconButton(onClick = { binMenu = true }) { Icon(Icons.Outlined.Edit, "Edit bin ${selected.name}") }
                    DropdownMenu(expanded = binMenu, onDismissRequest = { binMenu = false }) {
                        DropdownMenuItem(text = { Text("Rename bin") }, onClick = { binMenu = false; onEditBin(selected) })
                        DropdownMenuItem(text = { Text("Delete bin") }, onClick = { binMenu = false; onDeleteBin(selected) })
                    }
                }
            }
        }
    }
}

/** MIME types offered by the import picker. */
val IMPORT_TYPES: Array<String> = arrayOf("video/*", "audio/*", "image/*")

private fun mimeFor(type: MediaType) = when (type) {
    MediaType.VIDEO -> "video/*"
    MediaType.AUDIO -> "audio/*"
    MediaType.IMAGE -> "image/*"
}

