package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.TextStyle

/** The Fonts tab's chips: All, Imported, then the bundled fonts' groups shown to the owner. */
enum class FontFilter(val label: String, val category: BundledFonts.Category? = null) {
    ALL("All"), IMPORTED("Imported"),
    SANS("Sans", BundledFonts.Category.SANS), SERIF("Serif", BundledFonts.Category.SERIF),
    HANDWRITING("Handwriting", BundledFonts.Category.HANDWRITING), DISPLAY("Display", BundledFonts.Category.DISPLAY),
}

/** A font offered in the Fonts tab. */
data class FontEntry(val id: String, val name: String, val category: BundledFonts.Category?, val imported: Boolean)

/** The fonts [filter] and [query] leave, in the order shown: bundled first, then imported. */
fun filterFonts(all: List<FontEntry>, filter: FontFilter, query: String): List<FontEntry> = all.filter { f ->
    val kept = when (filter) {
        FontFilter.ALL -> true
        FontFilter.IMPORTED -> f.imported
        else -> f.category == filter.category
    }
    kept && (query.isBlank() || f.name.contains(query.trim(), ignoreCase = true))
}

/**
 * The Fonts tab (M3 Part B2): search, category chips, then a three-column grid whose first tile imports a
 * font; every other tile shows the font's name drawn in that font.
 */
@Composable
internal fun FontsTab(vm: EditorViewModel, style: TextStyle, onImportFont: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FontFilter.ALL) }
    val all = vm.text.fontEntries()
    val shown = filterFonts(all, filter, query)
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search fonts", fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).semantics { contentDescription = "Search fonts" },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (f in FontFilter.entries) {
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label, fontSize = 14.sp) },
                    modifier = Modifier.semantics { contentDescription = "Fonts ${f.label}" })
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3), modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "import") { ImportFontTile(onImportFont) }
            items(shown, key = { it.id }) { f -> FontTile(vm, f, style.fontId == f.id) { vm.text.chooseFont(f.id) } }
        }
        if (shown.isEmpty()) {
            Text(
                if (filter == FontFilter.IMPORTED && query.isBlank()) "No imported fonts yet. Use Import font to add a TTF or OTF file." else "No font matches.",
                Modifier.padding(16.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ImportFontTile(onClick: () -> Unit) {
    Tile("Import font", selected = false, onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Import font", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun FontTile(vm: EditorViewModel, font: FontEntry, selected: Boolean, onClick: () -> Unit) {
    val family: FontFamily? = remember(font.id) { fontFamilyOf(vm, font.id) }
    Tile("Font ${font.name}", selected, onClick) {
        Text(
            font.name, fontFamily = family, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** A grid tile: 64 dp high, its description for TalkBack and tests. */
@Composable
internal fun Tile(description: String, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.fillMaxWidth().height(64.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description; if (selected) stateDescription = "selected" },
        contentAlignment = Alignment.Center,
    ) { content() }
}
