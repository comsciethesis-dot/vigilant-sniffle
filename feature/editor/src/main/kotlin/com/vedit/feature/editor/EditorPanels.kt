package com.vedit.feature.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.Formatting
import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.project.ProjectManifest
import com.vedit.core.ui.FileImage

/**
 * The preview (UI-05): the real frame under the playhead from the topmost visible video or photo clip,
 * fitted into the project's frame. There is no playback in this milestone, so there are no transport
 * controls; the frame updates once scrubbing settles.
 */
@Composable
fun PreviewPane(vm: EditorViewModel, manifest: ProjectManifest, modifier: Modifier = Modifier) {
    val preview by vm.preview.collectAsStateWithLifecycle()
    val pending by vm.previewPending.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val fm = remember(manifest.settings.frameRate) { FrameMath(manifest.settings.frameRate) }
    val res = manifest.settings.resolution
    val timecode = fm.timecode(view.playheadUs)
    Box(modifier.background(Color(0xFF050505))) {
        Box(
            Modifier.align(Alignment.Center).padding(4.dp).aspectRatio(res.width.toFloat() / res.height, matchHeightConstraintsFirst = true)
                .background(Color.Black).border(1.dp, MaterialTheme.colorScheme.outlineVariant),
            contentAlignment = Alignment.Center,
        ) {
            when (val p = preview) {
                PreviewState.Waiting -> Unit
                PreviewState.Empty -> Text(
                    "No video or photo under the playhead", Modifier.padding(12.dp), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is PreviewState.Shown -> Image(p.bitmap.asImageBitmap(), contentDescription = "Frame at $timecode", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                is PreviewState.Unavailable -> Text(
                    p.message, Modifier.padding(12.dp), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Text(
            timecode, Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelLarge, color = Color.White,
        )
        (preview as? PreviewState.Shown)?.note?.let { note ->
            Text(
                note, Modifier.align(Alignment.TopStart).padding(8.dp).background(Color.Black.copy(alpha = 0.6f)).padding(4.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
            )
        }
        if (pending) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp), strokeWidth = 2.dp)
    }
}

/** The project's media, each with a button that adds it at the playhead (TL-08). */
@Composable
fun MediaPanel(vm: EditorViewModel, manifest: ProjectManifest, onImport: () -> Unit, modifier: Modifier = Modifier) {
    val missing by vm.missing.collectAsStateWithLifecycle()
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Media", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleSmall)
            IconButton(onClick = onImport) { Icon(Icons.Outlined.FileUpload, contentDescription = "Import media") }
        }
        if (manifest.media.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.Center) {
                Text("No media yet. Import video, photos or music, then add them to the timeline at the playhead.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onImport, Modifier.padding(top = 8.dp)) { Text("Import media") }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(manifest.media, key = { it.id }) { item ->
                    MediaRow(item, vm.thumbnailFile(item.id), missing[item.id]) { vm.actions.addMedia(item) }
                }
            }
        }
    }
}

@Composable
private fun MediaRow(item: MediaItem, thumb: java.io.File?, missingReason: String?, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = when (item.type) {
            MediaType.VIDEO -> Icons.Outlined.Movie
            MediaType.AUDIO -> Icons.Outlined.Audiotrack
            MediaType.IMAGE -> Icons.Outlined.Image
        }
        Box(Modifier.size(width = 56.dp, height = 40.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            FileImage(thumb, contentDescription = null, modifier = Modifier.fillMaxSize()) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            val detail = when {
                missingReason != null -> "Missing"
                item.type == MediaType.IMAGE -> "Photo"
                else -> item.metadata.durationUs?.let { Formatting.durationUs(it) } ?: ""
            }
            Text(detail, style = MaterialTheme.typography.labelSmall,
                color = if (missingReason != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onAdd) { Icon(Icons.Outlined.AddCircleOutline, contentDescription = "Add ${item.displayName} at the playhead") }
    }
}
