package com.vedit.feature.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One font in the Fonts tab (TXT-15): its name, or the clip's own words, drawn in the font itself (loaded off the main
 * thread, so scrolling never waits for a font file), a favourite star, and for an imported font a menu with Rename
 * and Delete. A font that can't be loaded shows its name in the app's font with "can't load".
 */
@Composable
internal fun FontTile(
    vm: EditorViewModel, font: FontEntry, selected: Boolean, favorite: Boolean, text: String,
    onClick: () -> Unit, onFavorite: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
) {
    val family by produceState<FontLoad>(FontLoad.Loading, font.id) {
        value = withContext(Dispatchers.IO) { fontFamilyOf(vm, font.id)?.let { FontLoad.Ready(it) } ?: FontLoad.Failed }
    }
    Tile("Font ${font.name}", selected, onClick) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val f = family
            Text(
                if (f is FontLoad.Failed) "${font.name} (can't load)" else text,
                fontFamily = (f as? FontLoad.Ready)?.family, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onFavorite, modifier = Modifier.size(48.dp).semantics {
                contentDescription = if (favorite) "Remove ${font.name} from favourites" else "Add ${font.name} to favourites"
                stateDescription = if (favorite) "favourite" else "not favourite"
            }) {
                Icon(if (favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, contentDescription = null,
                    tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (font.imported) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = "More for ${font.name}" }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                    }
                }
            }
        }
    }
}

private sealed interface FontLoad {
    data object Loading : FontLoad
    data object Failed : FontLoad
    data class Ready(val family: FontFamily) : FontLoad
}
