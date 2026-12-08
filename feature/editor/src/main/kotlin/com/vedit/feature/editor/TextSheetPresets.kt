package com.vedit.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.text.TextPresets
import com.vedit.core.model.text.TextStyle

/**
 * The Presets tab (M3 Part B2): "Save current style" first, then the built-in presets, then the owner's
 * saved styles (each with a delete button). Each tile shows the look drawn by the real text renderer.
 */
@Composable
internal fun PresetsTab(vm: EditorViewModel) {
    val saved by vm.text.presets.presets.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.text.loadPresets() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3), modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "save") {
            Tile("Save current style", selected = false, onClick = vm.text::saveCurrentStyle) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.AddCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Save current style", fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        items(TextPresets.ALL, key = { "built-in ${it.first}" }) { (name, style) -> PresetTile(vm, name, style, onDelete = null) }
        items(saved, key = { "saved ${it.name}" }) { p -> PresetTile(vm, p.name, p.style, onDelete = { vm.text.deletePreset(p.name) }) }
    }
}

@Composable
private fun PresetTile(vm: EditorViewModel, name: String, style: TextStyle, onDelete: (() -> Unit)?) {
    Box {
        Tile("Preset $name", selected = false, onClick = { vm.text.applyPreset(style) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StylePreview(vm, style, 34.dp)
                Text(name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.align(Alignment.TopEnd).size(TOUCH)) {
                Icon(Icons.Outlined.Close, contentDescription = "Delete preset $name", Modifier.size(16.dp))
            }
        }
    }
}
