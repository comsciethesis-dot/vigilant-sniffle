package com.vedit.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.preset.TransitionPreset
import com.vedit.core.model.transition.PlacedTransition
import com.vedit.core.model.transition.TransitionDef
import com.vedit.core.model.transition.TransitionGroup
import com.vedit.core.model.transition.TransitionRegistry
import com.vedit.core.model.transition.TransitionSetting
import com.vedit.core.model.transition.Transitions
import com.vedit.core.ui.CyclingFrames
import com.vedit.engine.render.text.TileFrames
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val TRANSITIONS_PANEL_TAG = "transitions-panel"
const val TRANSITIONS_GRID = "Transitions"
const val TRANSITIONS_DONE = "Close Transitions"
const val TRANSITION_TOOL = "Transition"
const val TRANSITION_NONE = "No transition"
const val TRANSITION_DURATION = "Transition length"
const val TRANSITION_SOUND = "Crossfade sound"
const val TRANSITION_APPLY_ALL = "Apply to all"
const val TRANSITION_SAVE = "Save preset"
const val TRANSITION_PLAY = "Play transition"
const val TRANSITION_HELD_TAG = "transition-held"
const val MY_TRANSITIONS = "Mine"

fun transitionGroupTag(label: String) = "transition-group-$label"

/**
 * The Transitions panel (FX-08..FX-11), in place of the timeline and the toolbar, like the Effects panel: the group
 * tabs and Mine (saved transitions), then 4 moving tiles per row with None first. Tapping a tile puts that transition
 * at the cut after the clip the panel was opened for and plays it once. Below, for the transition at that cut: its
 * length, easing, settings, sound crossfade, Apply to all, Save preset, Play, and what holds a frame when a clip has
 * no footage past the cut. The check mark closes the panel.
 */
@Composable
internal fun TransitionsPanel(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val tr = vm.transitions
    // Read as state, so the panel follows edits, undo and the selection.
    vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    vm.view.collectAsStateWithLifecycle().value
    val saved by tr.presets.presets.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val groups = TransitionGroup.entries
    val mine = tab == groups.size
    val current = tr.current()
    BackHandler { tr.close() }
    if (tr.panelClip() == null) return
    Column(modifier.testTag(TRANSITIONS_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().height(TOUCH), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                val labels = groups.map { it.label } + MY_TRANSITIONS
                labels.forEachIndexed { i, label ->
                    val on = i == tab
                    Box(
                        Modifier.height(TOUCH).clickable(onClickLabel = "$label transitions") { tab = i }
                            .testTag(transitionGroupTag(label)).semantics { contentDescription = "$label transitions"; if (on) stateDescription = "selected" }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = TAB_LABEL_SIZE, color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (on) Box(Modifier.align(Alignment.BottomCenter).size(20.dp, 2.dp).background(Color.White))
                    }
                }
            }
            IconButton(onClick = tr::close, modifier = Modifier.size(TOUCH)) {
                Icon(Icons.Outlined.Check, contentDescription = TRANSITIONS_DONE, tint = RULER_TEAL)
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (mine) {
                val usable = saved.transitions
                if (usable.isEmpty()) {
                    Text("No saved transitions yet. Set one up below and tap Save preset.", Modifier.align(Alignment.Center).padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().semantics { contentDescription = TRANSITIONS_GRID },
                        contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(usable, key = { it.name }) { p -> PresetTile(vm, p) }
                    }
                }
            } else {
                val defs = TransitionRegistry.inGroup(groups[tab])
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().semantics { contentDescription = TRANSITIONS_GRID },
                    contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(key = "none") { NoneTile(vm, selected = current == null) }
                    items(defs, key = { it.id }) { def -> TransitionTile(vm, def, selected = current?.transition?.typeId == def.id) }
                }
            }
        }
        if (current != null) {
            HorizontalDivider()
            TransitionSettings(vm, current)
        }
    }
}

@Composable
private fun TileFrame(selected: Boolean, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(1.5f).background(TRANSITION_TILE_BG, shape)
            .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, shape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun TileName(name: String, selected: Boolean) {
    Text(name, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
}

@Composable
private fun NoneTile(vm: EditorViewModel, selected: Boolean) {
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Remove the transition") { vm.transitions.remove() }
            .semantics(mergeDescendants = true) { contentDescription = TRANSITION_NONE; if (selected) stateDescription = "selected" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TileFrame(selected) { Icon(Icons.Outlined.Close, contentDescription = null, tint = Color.White) }
        TileName("None", selected)
    }
}

@Composable
private fun TransitionTile(vm: EditorViewModel, def: TransitionDef, selected: Boolean) {
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Use") { vm.transitions.choose(def) }
            .semantics(mergeDescendants = true) { contentDescription = "Transition ${def.name}"; if (selected) stateDescription = "selected" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TileFrame(selected) { MovingTile(vm, def) }
        TileName(def.name, selected)
    }
}

@Composable
private fun PresetTile(vm: EditorViewModel, p: TransitionPreset) {
    val def = p.transition.def
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Use") { vm.transitions.applyPreset(p) }
            .semantics(mergeDescendants = true) { contentDescription = "Saved transition ${p.name}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TileFrame(false) {
            if (def != null) MovingTile(vm, def) else Text("Unknown", fontSize = 10.sp, color = Color.White)
            IconButton(onClick = { vm.transitions.deletePreset(p) }, modifier = Modifier.align(Alignment.TopEnd).size(TOUCH)) {
                Icon(Icons.Outlined.Close, contentDescription = "Delete ${p.name}", Modifier.size(16.dp), tint = Color.White)
            }
        }
        TileName("${p.name} · ${TransitionActions.seconds(p.transition.durationUs)}", false)
    }
}

/** The sample scene changing into itself through Neon Edges, drawn by the compositor's transition shader. */
@Composable
private fun MovingTile(vm: EditorViewModel, def: TransitionDef) {
    val frames by produceState<TileFrames?>(null, def.id) {
        value = try {
            vm.transitions.tileSource().transitionFrames(def.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            VLog.w("TransitionTiles", "Tile ${def.id} could not be drawn: ${e.message}")
            null
        }
    }
    val f = frames
    if (f == null || f.frames.isEmpty()) {
        Text(def.name, fontSize = 10.sp, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
        return
    }
    CyclingFrames(f.frames, f.frameMs, Modifier.fillMaxSize())
}

/** Length, easing, the kind's settings, sound, Apply to all, Save preset, Play and the held-frame note. */
@Composable
private fun TransitionSettings(vm: EditorViewModel, p: PlacedTransition) {
    // p is a parameter so this recomposes after every edit (vm alone is stable and would skip it).
    val tr = vm.transitions
    val t = p.transition
    val def = t.def
    val max = Transitions.maxDurationUs(p.from, p.to)
    val values = t.settings()
    Column(Modifier.fillMaxWidth().heightIn(max = SETTINGS_MAX_HEIGHT).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        Text(def?.name ?: "Unknown transition", Modifier.padding(start = 16.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        val minS = TransitionRegistry.MIN_DURATION_US / 1_000_000f
        val maxS = max / 1_000_000f
        if (maxS > minS) {
            LiveSlider(TRANSITION_DURATION, t.durationUs / 1_000_000f, minS..maxS, steps = 0, format = { String.format(java.util.Locale.ROOT, "%.1fs", it) },
                onChange = {}, onDone = { tr.setDuration((it * 1_000_000).roundToLong()) })
        }
        Chips("Easing", EASINGS.map { it.label }, EASINGS.indexOf(t.easing)) { tr.setEasing(EASINGS[it]) }
        def?.settings?.forEach { s -> SettingControl(vm, s, values[s.key] ?: s.default) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Toggle(Icons.Outlined.GraphicEq, TRANSITION_SOUND, t.audioCrossfade) { tr.setAudioCrossfade(!t.audioCrossfade) }
            Tool(Icons.Outlined.DoneAll, TRANSITION_APPLY_ALL, onClick = tr::applyToAll)
            Tool(Icons.Outlined.BookmarkAdd, TRANSITION_SAVE, onClick = tr::savePreset)
            Tool(Icons.Outlined.PlayArrow, TRANSITION_PLAY, onClick = tr::playCurrent)
        }
        tr.heldNote()?.let { note ->
            Text(note, Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag(TRANSITION_HELD_TAG), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingControl(vm: EditorViewModel, s: TransitionSetting, value: Double) {
    if (s.isChoice) {
        Chips(s.label, s.options, value.roundToInt()) { vm.transitions.setValue(s.key, it.toDouble()) }
    } else {
        LiveSlider(s.label, value.toFloat(), s.min.toFloat()..s.max.toFloat(), steps = 0, format = { "${it.roundToInt()}${s.unit}" },
            onChange = {}, onDone = { vm.transitions.setValue(s.key, it.roundToInt().toDouble()) })
    }
}

@Composable
private fun Chips(label: String, options: List<String>, selected: Int, onClick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        options.forEachIndexed { i, o ->
            FilterChip(selected = i == selected, onClick = { onClick(i) }, label = { Text(o) },
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$label $o" })
        }
    }
}

private val EASINGS = listOf(Easing.LINEAR, Easing.EASE_IN, Easing.EASE_OUT, Easing.EASE_IN_OUT)
private val SETTINGS_MAX_HEIGHT = 230.dp
private val TRANSITION_TILE_BG = Color(0xFF2C2C2C)
