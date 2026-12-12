package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.VLog
import com.vedit.core.model.text.anim.AnimPreset
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.TextAnimPresets
import com.vedit.engine.render.text.TileFrames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

const val ANIM_SEARCH = "Search animations"
const val ANIM_BOOKMARKS = "Bookmarked animations"
const val ANIM_SEARCH_FIELD = "Animation name"
const val ANIM_GRID = "Animation presets"

/** What the grid lists: one tab's presets, search results across all tabs, or the bookmarks. */
private enum class AnimMode { TAB, SEARCH, BOOKMARKS }

/**
 * The Animations tab (TXT-07, CapCut-style): a search button and a bookmark button, then the In, Out, Loop
 * and Captions tabs; a grid of 4 moving tiles per row with None first; the chosen tile has a white outline.
 * Tapping a tile applies it and plays it once on the real text in the preview. At the bottom, the duration
 * bar (In from the left in teal, Out from the right in red) or, on Loop, the speed slider; on Captions,
 * the highlight colour for the presets that use it.
 */
@Composable
internal fun AnimationsTab(vm: EditorViewModel) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var modeIndex by rememberSaveable { mutableIntStateOf(AnimMode.TAB.ordinal) }
    var query by rememberSaveable { mutableStateOf("") }
    val tab = AnimTab.entries[tabIndex]
    val mode = AnimMode.entries[modeIndex]
    val bookmarks by vm.animations.bookmarks.collectAsStateWithLifecycle()
    // Read the project and the selection as state, so edits, undo and redo show at once.
    val manifest = vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    val view by vm.view.collectAsStateWithLifecycle()
    val anim = remember(manifest, view.selection) { vm.animations.current() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(TOUCH), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { modeIndex = if (mode == AnimMode.SEARCH) AnimMode.TAB.ordinal else AnimMode.SEARCH.ordinal }, modifier = Modifier.size(TOUCH).semantics { stateDescription = if (mode == AnimMode.SEARCH) "open" else "closed" }) {
                Icon(Icons.Outlined.Search, contentDescription = ANIM_SEARCH, tint = if (mode == AnimMode.SEARCH) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { modeIndex = if (mode == AnimMode.BOOKMARKS) AnimMode.TAB.ordinal else AnimMode.BOOKMARKS.ordinal }, modifier = Modifier.size(TOUCH).semantics { stateDescription = if (mode == AnimMode.BOOKMARKS) "open" else "closed" }) {
                Icon(if (mode == AnimMode.BOOKMARKS) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, contentDescription = ANIM_BOOKMARKS,
                    tint = if (mode == AnimMode.BOOKMARKS) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for (t in AnimTab.entries) {
                val on = mode == AnimMode.TAB && t == tab
                Box(
                    Modifier.weight(1f).height(TOUCH).combinedClickable(onClickLabel = "${t.label} animations") { tabIndex = t.ordinal; modeIndex = AnimMode.TAB.ordinal }
                        .semantics { contentDescription = "${t.label} animations"; if (on) stateDescription = "selected" },
                    contentAlignment = Alignment.Center,
                ) {
                    FitText(t.label, fontSize = TAB_LABEL_SIZE, color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (on) Box(Modifier.align(Alignment.BottomCenter).size(20.dp, 2.dp).background(Color.White))
                }
            }
        }
        if (mode == AnimMode.SEARCH) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search all animations") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).semantics { contentDescription = ANIM_SEARCH_FIELD },
            )
        }
        // (tab, preset); a null preset is the tab's None.
        val entries: List<Pair<AnimTab, AnimPreset?>> = when (mode) {
            AnimMode.TAB -> listOf(tab to null) + TextAnimPresets.of(tab).map { tab to it }
            AnimMode.SEARCH -> TextAnimPresets.search(query).map { it.tab to it }
            AnimMode.BOOKMARKS -> bookmarks.mapNotNull { TextAnimPresets.byId(it) }.map { it.tab to it }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (entries.isEmpty()) {
                val hint = when (mode) {
                    AnimMode.SEARCH -> if (query.isBlank()) "Type a name to search In, Out, Loop and Captions." else "No animation is called \"$query\"."
                    else -> "No bookmarks yet. Press and hold an animation to bookmark it."
                }
                Text(hint, Modifier.align(Alignment.Center).padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().semantics { contentDescription = ANIM_GRID },
                    contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries, key = { (t, p) -> p?.id ?: "none.${t.name}" }) { (t, p) ->
                        AnimTile(vm, t, p, selected = anim.idOf(t) == p?.id, bookmarked = p != null && p.id in bookmarks, showTab = mode != AnimMode.TAB)
                    }
                }
            }
        }
        AnimationBottomBar(vm, if (mode == AnimMode.TAB) tab else null, anim)
    }
}

/** A tile: the moving preview, the name below; long press bookmarks it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AnimTile(vm: EditorViewModel, tab: AnimTab, preset: AnimPreset?, selected: Boolean, bookmarked: Boolean, showTab: Boolean) {
    val name = preset?.name ?: "None"
    val description = if (preset == null) "No ${tab.label} animation" else "${tab.label} animation ${preset.name}"
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(
                onClickLabel = "Apply", onLongClickLabel = if (bookmarked) "Remove bookmark" else "Bookmark",
                onLongClick = { if (preset != null) vm.animations.toggleBookmark(preset) },
                onClick = { vm.animations.choose(tab, preset) },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = listOfNotNull("selected".takeIf { selected }, "bookmarked".takeIf { bookmarked }).joinToString(", ")
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.5f).background(TILE_BG, shape)
                .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (preset == null) Icon(Icons.Outlined.Block, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            else MovingPreview(vm, tab, preset)
            if (bookmarked) Icon(Icons.Outlined.Bookmark, contentDescription = null, Modifier.align(Alignment.TopEnd).padding(2.dp).size(14.dp), tint = Color.White)
        }
        Text(
            if (showTab) "$name · ${tab.label}" else name, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * The tile's "ABC123" moving with the preset, drawn by the same engine as the preview. Frames are asked for
 * and cycled only while the tile is composed, which in a lazy grid means while it is on screen.
 */
@Composable
private fun MovingPreview(vm: EditorViewModel, tab: AnimTab, preset: AnimPreset) {
    val frames by produceState<TileFrames?>(null, preset.id) {
        value = try {
            vm.animations.tileSource().frames(preset.id, tab)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            VLog.w("AnimTiles", "Tile ${preset.id} could not be drawn: ${e.message}")
            null
        }
    }
    val f = frames
    if (f == null || f.frames.isEmpty()) {
        Text("ABC123", fontSize = 12.sp, color = Color.White)
        return
    }
    var index by rememberSaveable(preset.id) { mutableIntStateOf(0) }
    LaunchedEffect(f) {
        while (f.frames.size > 1) {
            // Wall-clock time, not the frame clock: the tiles keep moving without holding up anything that
            // waits for the screen to settle.
            withContext(Dispatchers.Default) { delay(f.frameMs) }
            index = (index + 1) % f.frames.size
        }
    }
    val bitmap = f.frames[index.coerceIn(0, f.frames.lastIndex)]
    Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().semantics { stateDescription = "frame $index" })
}

/** The tiles' background, the colour the previews are drawn on. */
private val TILE_BG = Color(0xFF2C2C2C)
