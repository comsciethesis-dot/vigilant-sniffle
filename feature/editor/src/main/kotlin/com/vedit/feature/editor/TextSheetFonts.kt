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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.TextStyle

/**
 * The Fonts tab's chips (TXT-15): All, Favourites, Recent, My Fonts (imported), then the owner's ten groups.
 * The enum keeps the order the chips are shown in.
 */
enum class FontFilter(val label: String, val category: BundledFonts.Category? = null) {
    ALL("All"), FAVORITES("Favourites"), RECENT("Recent"), MY_FONTS("My Fonts"),
    MODERN_CLEAN("Modern & Clean", BundledFonts.Category.MODERN_CLEAN),
    BOLD_STRONG("Bold & Strong", BundledFonts.Category.BOLD_STRONG),
    CINEMATIC_ELEGANT("Cinematic & Elegant", BundledFonts.Category.CINEMATIC_ELEGANT),
    AESTHETIC_MINIMALIST("Aesthetic & Minimalist", BundledFonts.Category.AESTHETIC_MINIMALIST),
    HANDWRITTEN_SIGNATURE("Handwritten & Signature", BundledFonts.Category.HANDWRITTEN_SIGNATURE),
    GAMING_FUTURISTIC("Gaming & Futuristic", BundledFonts.Category.GAMING_FUTURISTIC),
    RETRO_VINTAGE("Retro & Vintage", BundledFonts.Category.RETRO_VINTAGE),
    SUBTITLE_READABILITY("Subtitle & Readability", BundledFonts.Category.SUBTITLE_READABILITY),
    SERIF_EDITORIAL("Serif & Editorial", BundledFonts.Category.SERIF_EDITORIAL),
    DECORATIVE_CREATIVE("Decorative & Creative", BundledFonts.Category.DECORATIVE_CREATIVE),
}

/** A font offered in the Fonts tab. */
data class FontEntry(val id: String, val name: String, val category: BundledFonts.Category?, val imported: Boolean)

/** The 150 bundled fonts as tab entries, built once. */
internal val BUNDLED_ENTRIES: List<FontEntry> = BundledFonts.ALL.map { FontEntry(it.id, it.name, it.category, imported = false) }

/**
 * The fonts [filter] and [query] leave, in the order shown: the owner's order (bundled first, then imported), recent
 * fonts newest first, or A to Z when [alphabetical]. Search matches anywhere in the name, ignoring case.
 */
fun filterFonts(
    all: List<FontEntry>, filter: FontFilter, query: String,
    favorites: Collection<String> = emptyList(), recent: List<String> = emptyList(), alphabetical: Boolean = false,
): List<FontEntry> {
    val q = query.trim()
    val kept = when (filter) {
        FontFilter.ALL -> all
        FontFilter.FAVORITES -> all.filter { it.id in favorites }
        FontFilter.RECENT -> { val byId = all.associateBy { it.id }; recent.mapNotNull { byId[it] } }
        FontFilter.MY_FONTS -> all.filter { it.imported }
        else -> all.filter { it.category == filter.category }
    }.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
    return if (alphabetical && filter != FontFilter.RECENT) kept.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) else kept
}

/**
 * The Fonts tab (M3 Part B2, TXT-15): search, A–Z, "my text" preview, chips, then a two-column grid whose first tile
 * imports a font; every tile shows the font's name (or the clip's own words) drawn in that font, with a favourite
 * star, and imported fonts have Rename and Delete. Only the tiles on screen load their fonts (lazy grid, LRU cache).
 */
@Composable
internal fun FontsTab(vm: EditorViewModel, style: TextStyle, onImportFont: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FontFilter.ALL) }
    var alphabetical by rememberSaveable { mutableStateOf(false) }
    var myText by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<FontEntry?>(null) }
    var deleting by remember { mutableStateOf<FontEntry?>(null) }
    LaunchedEffect(Unit) { vm.text.loadFontLibrary() }
    val library by vm.text.fontLibrary.state.collectAsStateWithLifecycle()
    val version by vm.text.fontsVersion.collectAsStateWithLifecycle()
    val all = remember(version) { vm.text.fontEntries() }
    val shown = remember(all, filter, query, library, alphabetical) { filterFonts(all, filter, query, library.favorites.toSet(), library.recent, alphabetical) }
    val sample = vm.text.selected()?.text?.lineSequence()?.firstOrNull()?.trim()?.take(24)?.ifBlank { null }
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search fonts", fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).semantics { contentDescription = "Search fonts" },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = alphabetical, onClick = { alphabetical = !alphabetical }, label = { Text("A–Z", fontSize = 14.sp) },
                modifier = Modifier.semantics { contentDescription = "Sort fonts A to Z"; stateDescription = if (alphabetical) "on" else "off" })
            if (sample != null) {
                FilterChip(selected = myText, onClick = { myText = !myText }, label = { Text("My text", fontSize = 14.sp) },
                    modifier = Modifier.semantics { contentDescription = "Preview fonts with my text"; stateDescription = if (myText) "on" else "off" })
            }
            for (f in FontFilter.entries) {
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label, fontSize = 14.sp) },
                    modifier = Modifier.semantics { contentDescription = "Fonts ${f.label}" })
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2), modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (filter == FontFilter.ALL || filter == FontFilter.MY_FONTS) item(key = "import") { ImportFontTile(onImportFont) }
            items(shown, key = { it.id }) { f ->
                FontTile(
                    vm, f, selected = style.fontId == f.id, favorite = f.id in library.favorites, text = if (myText && sample != null) sample else f.name,
                    onClick = { vm.text.chooseFont(f.id) }, onFavorite = { vm.text.toggleFavorite(f.id) },
                    onRename = { renaming = f }, onDelete = { deleting = f },
                )
            }
        }
        if (shown.isEmpty()) {
            Text(emptyMessage(filter, query), Modifier.padding(16.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    renaming?.let { f ->
        com.vedit.core.ui.TextInputDialog("Rename font", "Name shown in the font list (the font file is not changed)", f.name, "Rename",
            onConfirm = { renaming = null; vm.text.renameFont(f.id, it) }, onDismiss = { renaming = null })
    }
    deleting?.let { f ->
        com.vedit.core.ui.ConfirmDialog("Delete font", "Delete \"${f.name}\" from the app? Projects that use it will show it as missing until you import it again. The original file is not touched.",
            "Delete", onConfirm = { deleting = null; vm.text.deleteFont(f.id) }, onDismiss = { deleting = null }, destructive = true)
    }
}

private fun emptyMessage(filter: FontFilter, query: String): String = when {
    query.isNotBlank() -> "No font matches."
    filter == FontFilter.MY_FONTS -> "No imported fonts yet. Use Import font to add a TTF or OTF file."
    filter == FontFilter.FAVORITES -> "No favourite fonts yet. Tap a font's star to add it here."
    filter == FontFilter.RECENT -> "Fonts you use appear here."
    else -> "No font matches."
}

@Composable
private fun ImportFontTile(onClick: () -> Unit) {
    Tile("Import font", selected = false, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Import font", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
        }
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
