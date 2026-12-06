package com.vedit.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vedit.core.data.db.ProjectEntity
import com.vedit.core.model.FrameRate
import com.vedit.core.ui.FileImage
import com.vedit.core.ui.formatDateTime
import java.io.File

/** Neutral tile used when a project has no media yet (PRJ-10). */
@Composable
fun ProjectThumbnail(file: File?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        FileImage(file, contentDescription = null, modifier = Modifier.fillMaxSize()) {
            Icon(Icons.Outlined.Movie, null, Modifier.align(Alignment.Center).size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ProjectCard(
    project: ProjectEntity,
    thumbnail: File?,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    menu: @Composable () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.clickable(onClick = onOpen).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val loadError = project.loadError
            if (loadError != null) {
                Box(Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.errorContainer)) {
                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.onErrorContainer)
                }
            } else {
                ProjectThumbnail(thumbnail, Modifier.size(96.dp, 54.dp))
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (loadError != null) {
                    Text(loadError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 3, overflow = TextOverflow.Ellipsis)
                } else {
                    val fps = FrameRate(project.fpsNumerator, project.fpsDenominator).label
                    Text("${project.width}×${project.height} · $fps fps · ${project.aspectWidth}:${project.aspectHeight}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${project.mediaCount} media · Edited ${formatDateTime(project.modifiedAtMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    project.folder?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Folder, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(it, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = onMenu) { Icon(Icons.Outlined.MoreVert, "Options for ${project.name}") }
                menu()
            }
        }
    }
}

/** Compact card for the "Recent" row (PRJ-08). */
@Composable
fun RecentProjectCard(project: ProjectEntity, thumbnail: File?, onOpen: () -> Unit) {
    Column(Modifier.width(136.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).padding(4.dp)) {
        ProjectThumbnail(thumbnail, Modifier.fillMaxWidth().size(128.dp, 72.dp))
        Text(project.name, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
