package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.VLog
import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.preset.EffectPreset
import com.vedit.core.ui.CyclingFrames
import com.vedit.engine.render.text.TileFrames

const val EFFECTS_PANEL_TAG = "effects-panel"
const val EFFECTS_SEARCH = "Search effects"
const val EFFECTS_BOOKMARKS = "Bookmarked effects"
const val EFFECTS_SEARCH_FIELD = "Effect name"
const val EFFECTS_GRID = "Effects"
const val EFFECTS_DONE = "Close Effects"
const val EFFECTS_TOOL = "Effects"
const val EFFECTS_MINE = "My effects"

fun effectGroupTag(g: EffectGroup) = "effect-group-${g.label}"

/** What the grid lists: one group, search results across all groups, or the bookmarks. */
private enum class FxMode { GROUP, SEARCH, BOOKMARKS, MINE }

/**
 * The Effects panel (FX-01, FX-03), in place of the timeline and the toolbar, like the text Animations tab: search
 * and bookmark buttons, the group tabs, and 4 moving tiles per row with each effect's full name. Tapping a tile adds
 * an effect clip at the playhead (or replaces the selected effect clip's effect) and plays it; a long press
 * bookmarks it; the check mark closes the panel.
 */
@Composable
internal fun EffectsPanel(vm: EditorViewModel, modifier: Modifier = Modifier) {
    var groupIndex by rememberSaveable { mutableIntStateOf(0) }
    var modeIndex by rememberSaveable { mutableIntStateOf(FxMode.GROUP.ordinal) }
    var query by rememberSaveable { mutableStateOf("") }
    val group = EffectGroup.entries[groupIndex]
    val mode = FxMode.entries[modeIndex]
    val bookmarks by vm.effects.bookmarks.collectAsStateWithLifecycle()
    val saved by vm.transitions.presets.presets.collectAsStateWithLifecycle()
    // Read as state, so the chosen tile follows edits, undo and the selection.
    vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    vm.view.collectAsStateWithLifecycle().value
    val current = vm.effects.currentId()
    BackHandler { vm.effects.close() }
    Column(modifier.testTag(EFFECTS_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().height(TOUCH), verticalAlignment = Alignment.CenterVertically) {
            HeaderButton(Icons.Outlined.Search, EFFECTS_SEARCH, mode == FxMode.SEARCH) {
                modeIndex = if (mode == FxMode.SEARCH) FxMode.GROUP.ordinal else FxMode.SEARCH.ordinal
            }
            HeaderButton(if (mode == FxMode.BOOKMARKS) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, EFFECTS_BOOKMARKS, mode == FxMode.BOOKMARKS) {
                modeIndex = if (mode == FxMode.BOOKMARKS) FxMode.GROUP.ordinal else FxMode.BOOKMARKS.ordinal
            }
            // FX-11: the owner's saved effects.
            HeaderButton(Icons.Outlined.FolderSpecial, EFFECTS_MINE, mode == FxMode.MINE) {
                modeIndex = if (mode == FxMode.MINE) FxMode.GROUP.ordinal else FxMode.MINE.ordinal
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                for (g in EffectGroup.entries) {
                    val on = mode == FxMode.GROUP && g == group
                    Box(
                        Modifier.height(TOUCH).combinedClickable(onClickLabel = "${g.label} effects") { groupIndex = g.ordinal; modeIndex = FxMode.GROUP.ordinal }
                            .testTag(effectGroupTag(g)).semantics { contentDescription = "${g.label} effects"; if (on) stateDescription = "selected" }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(g.label, fontSize = TAB_LABEL_SIZE, color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (on) Box(Modifier.align(Alignment.BottomCenter).size(20.dp, 2.dp).background(Color.White))
                    }
                }
            }
            IconButton(onClick = vm.effects::close, modifier = Modifier.size(TOUCH)) {
                Icon(Icons.Outlined.Check, contentDescription = EFFECTS_DONE, tint = RULER_TEAL)
            }
        }
        if (mode == FxMode.SEARCH) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search all effects") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).semantics { contentDescription = EFFECTS_SEARCH_FIELD },
            )
        }
        val entries: List<EffectDef> = when (mode) {
            FxMode.GROUP -> EffectRegistry.inGroup(group)
            FxMode.SEARCH -> if (query.isBlank()) emptyList() else EffectRegistry.search(query)
            FxMode.BOOKMARKS -> bookmarks.mapNotNull { EffectRegistry.byId(it) }
            FxMode.MINE -> emptyList()
        }
        val mine = saved.effects.filter { it.usable && !com.vedit.core.model.color.ColorDefs.isColorTool(it.effectId) } // colour presets are under Filters › Mine
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (mode == FxMode.MINE && mine.isNotEmpty()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().semantics { contentDescription = EFFECTS_GRID },
                    contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(mine, key = { it.name }) { p -> EffectPresetTile(vm, p) }
                }
            } else if (entries.isEmpty()) {
                val hint = when (mode) {
                    FxMode.SEARCH -> if (query.isBlank()) "Type a name to search every effect." else "No effect is called \"$query\"."
                    FxMode.MINE -> "No saved effects yet. Adjust an effect clip and tap Save preset."
                    else -> "No bookmarks yet. Press and hold an effect to bookmark it."
                }
                Text(hint, Modifier.align(Alignment.Center).padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().semantics { contentDescription = EFFECTS_GRID },
                    contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries, key = { it.id }) { def ->
                        EffectTile(vm, def, selected = def.id == current, bookmarked = def.id in bookmarks, showGroup = mode != FxMode.GROUP)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(TOUCH).semantics { stateDescription = if (on) "open" else "closed" }) {
        Icon(icon, contentDescription = label, tint = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A tile: the moving preview and the effect's full name; long press bookmarks it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EffectTile(vm: EditorViewModel, def: EffectDef, selected: Boolean, bookmarked: Boolean, showGroup: Boolean, onChoose: () -> Unit = { vm.effects.choose(def) }) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(
                onClickLabel = if (vm.effects.selectedEffect() != null) "Replace" else "Add",
                onLongClickLabel = if (bookmarked) "Remove bookmark" else "Bookmark",
                onLongClick = { vm.effects.toggleBookmark(def) },
                onClick = onChoose,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "Effect ${def.name}"
                stateDescription = listOfNotNull("selected".takeIf { selected }, "bookmarked".takeIf { bookmarked }).joinToString(", ")
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.5f).background(EFFECT_TILE_BG, shape)
                .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, shape),
            contentAlignment = Alignment.Center,
        ) {
            EffectMovingTile(vm, def)
            if (bookmarked) Icon(Icons.Outlined.Bookmark, contentDescription = null, Modifier.align(Alignment.TopEnd).padding(2.dp).size(14.dp), tint = Color.White)
        }
        // Fits without breaking a word at any font size (UI-09; long single words such as "Letterbox").
        FitText(
            if (showGroup) "${def.name} · ${def.group.label}" else def.name, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2,
            textAlign = TextAlign.Center,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** A saved effect (FX-11): the effect's moving tile, the preset's name, and a delete button. */
@Composable
private fun EffectPresetTile(vm: EditorViewModel, p: EffectPreset) {
    val def = EffectRegistry.byId(p.effectId) ?: return
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().combinedClickable(onClickLabel = "Use") { vm.effects.applyPreset(p) }
            .semantics(mergeDescendants = true) { contentDescription = "Saved effect ${p.name}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.5f).background(EFFECT_TILE_BG, shape), contentAlignment = Alignment.Center) {
            EffectMovingTile(vm, def)
            IconButton(onClick = { vm.effects.deletePreset(p) }, modifier = Modifier.align(Alignment.TopEnd).size(TOUCH)) {
                Icon(Icons.Outlined.Close, contentDescription = "Delete ${p.name}", Modifier.size(16.dp), tint = Color.White)
            }
        }
        Text(p.name, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The sample scene moving with the effect, drawn by the same effect renderer as the preview and export. */
@Composable
private fun EffectMovingTile(vm: EditorViewModel, def: EffectDef) {
    val frames by produceState<TileFrames?>(null, def.id) {
        value = try {
            vm.effects.tileSource().effectFrames(def.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            VLog.w("EffectTiles", "Tile ${def.id} could not be drawn: ${e.message}")
            null
        }
    }
    val f = frames
    if (f == null || f.frames.isEmpty()) {
        // The name until the moving tile is ready; fits without breaking a word at any font size (UI-09).
        FitText(def.name, fontSize = 10.sp, color = Color.White, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
        return
    }
    CyclingFrames(f.frames, f.frameMs, Modifier.fillMaxSize())
}

internal val EFFECT_TILE_BG = Color(0xFF2C2C2C)
