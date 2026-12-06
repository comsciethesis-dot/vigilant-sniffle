package com.vedit.feature.media

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vedit.core.model.Formatting
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.ui.FileImage
import java.io.File

fun MediaType.icon(): ImageVector = when (this) {
    MediaType.VIDEO -> Icons.Outlined.Movie
    MediaType.AUDIO -> Icons.Outlined.Audiotrack
    MediaType.IMAGE -> Icons.Outlined.Image
}

fun MediaType.label(): String = when (this) {
    MediaType.VIDEO -> "Video"
    MediaType.AUDIO -> "Audio"
    MediaType.IMAGE -> "Image"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaTile(
    item: MediaItem,
    thumbnail: File?,
    thumbVersion: Int,
    missing: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    menu: @Composable () -> Unit,
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onMenu)
            .semantics { contentDescription = "${item.type.label()} ${item.displayName}" + if (missing) ", missing" else "" }
            .padding(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            FileImage(thumbnail, contentDescription = null, modifier = Modifier.fillMaxSize(), version = thumbVersion) {
                Icon(item.type.icon(), null, Modifier.align(Alignment.Center).size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                Modifier.align(Alignment.BottomStart).padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(item.type.icon(), null, Modifier.size(14.dp), tint = Color.White)
                item.metadata.durationUs?.let {
                    Spacer(Modifier.width(4.dp))
                    Text(Formatting.durationUs(it), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            if (item.favorite) {
                Icon(Icons.Filled.Star, "Favorite", Modifier.align(Alignment.TopStart).padding(6.dp).size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
            }
            Box(Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = onMenu) {
                    Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.45f)) {
                        Icon(Icons.Outlined.MoreVert, "Options for ${item.displayName}", Modifier.padding(2.dp), tint = Color.White)
                    }
                }
                menu()
            }
            if (missing) {
                Column(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f)),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.error)
                    Text("Missing", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text(
            item.displayName,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
        )
    }
}
