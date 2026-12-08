package com.vedit.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vedit.core.model.Formatting
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.ui.FileImage
import com.vedit.feature.media.MediaFilter
import com.vedit.feature.media.MediaItemPreview
import com.vedit.feature.media.MediaQuery

private val SHEET_FILTERS = listOf(MediaFilter.ALL, MediaFilter.VIDEO, MediaFilter.AUDIO, MediaFilter.IMAGE)

/**
 * Add media (TL-08, UI-05): the project's media as a 3-column grid of thumbnails with durations,
 * type filters and search. A tap adds the item at the playhead; a long-press previews it. "From
 * gallery" opens the system photo picker and "From files" (Add audio) the audio picker; what is picked
 * is placed at the playhead in the order picked.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaSheet(
    vm: EditorViewModel,
    media: List<MediaItem>,
    missing: Map<String, String>,
    initialFilter: MediaFilter,
    onImport: () -> Unit,
    onClose: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    val audio = initialFilter == MediaFilter.AUDIO
    var search by rememberSaveable { mutableStateOf("") }
    var previewing by remember { mutableStateOf<MediaItem?>(null) }
    val shown = remember(media, missing, filter, search) { MediaQuery(filter = filter, search = search).apply(media, missing.keys) }
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close media") }
                Text(if (audio) "Add audio" else "Add media", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onImport, Modifier.height(48.dp)) {
                    Icon(if (audio) Icons.Outlined.LibraryMusic else Icons.Outlined.AddPhotoAlternate, contentDescription = null)
                    Text(if (audio) "From files" else "From gallery", Modifier.padding(start = 6.dp))
                }
            }
            OutlinedTextField(
                search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                placeholder = { Text("Search media") }, leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) }, singleLine = true,
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in SHEET_FILTERS) FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }, modifier = Modifier.height(48.dp))
            }
            when {
                media.isEmpty() -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text(
                        if (audio) "No audio in this project yet. Pick music or sound files; they go on the timeline at the playhead."
                        else "No media in this project yet. Pick videos and photos from the gallery; they go on the timeline at the playhead, in the order you pick them.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = onImport, Modifier.padding(top = 12.dp)) { Text(if (audio) "Pick audio files" else "Pick from gallery") }
                }
                shown.isEmpty() -> Text("Nothing matches.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
                else -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().padding(4.dp)) {
                    items(shown, key = { it.id }) { item ->
                        Tile(item, vm, missing[item.id], onAdd = { onClose(); vm.actions.addMedia(item) }, onPreview = { previewing = item })
                    }
                }
            }
        }
    }
    previewing?.let { item -> PreviewOverlay(item) { previewing = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(item: MediaItem, vm: EditorViewModel, missingReason: String?, onAdd: () -> Unit, onPreview: () -> Unit) {
    val icon = when (item.type) {
        MediaType.VIDEO -> Icons.Outlined.Movie
        MediaType.AUDIO -> Icons.Outlined.Audiotrack
        MediaType.IMAGE -> Icons.Outlined.Image
    }
    val detail = when {
        missingReason != null -> "Missing"
        item.type == MediaType.IMAGE -> "Photo"
        else -> item.metadata.durationUs?.let { Formatting.durationUs(it) } ?: ""
    }
    Column(
        Modifier.padding(4.dp)
            .combinedClickable(onClickLabel = "Add at the playhead", onLongClickLabel = "Preview", onLongClick = { if (missingReason == null) onPreview() }, onClick = onAdd)
            .semantics(mergeDescendants = true) { contentDescription = "Add ${item.displayName} at the playhead" },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            FileImage(vm.thumbnailFile(item.id), contentDescription = null, modifier = Modifier.fillMaxSize()) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                detail, Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = if (missingReason != null) MaterialTheme.colorScheme.error else Color.White,
            )
        }
        Text(item.displayName, Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PreviewOverlay(item: MediaItem, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close preview", tint = Color.White) }
                Text(item.displayName, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { MediaItemPreview(item) }
        }
    }
}
