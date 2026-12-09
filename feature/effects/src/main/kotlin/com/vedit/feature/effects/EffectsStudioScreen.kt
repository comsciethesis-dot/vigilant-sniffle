package com.vedit.feature.effects

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.VLog
import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectDocs
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.ui.CyclingFrames
import com.vedit.core.ui.InfoBanner
import com.vedit.engine.render.text.TileFrames
import kotlinx.coroutines.delay

const val STUDIO_SEARCH = "Search effects"
const val STUDIO_BOOKMARKS = "Bookmarked effects"
const val STUDIO_SEARCH_FIELD = "Effect name"
const val STUDIO_LIST = "Effects list"
const val STUDIO_DETAIL_TAG = "effect-detail"
const val TRY_ON_BUTTON = "Try on my video"
const val ADD_TO_PROJECT_BUTTON = "Add to project"
fun studioGroupTag(g: EffectGroup) = "studio-group-${g.label}"
fun studioRowDescription(def: EffectDef) = "Effect ${def.name}"

private enum class StudioMode { GROUP, SEARCH, BOOKMARKS }

/** Opens the photo picker for one video or photo; tests pass a stand-in that answers at once. */
typealias VideoPicker = @Composable (onPicked: (Uri?) -> Unit) -> () -> Unit

private val systemPicker: VideoPicker = { onPicked ->
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { onPicked(it) }
    ({ launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) })
}

/**
 * Effects Studio (UI-07, FX-03): every effect by group with a larger moving tile, its one-line description and its
 * settings; search; bookmarks shared with the editor's Effects panel. Tapping an effect opens it: "Try on my video"
 * previews it on a picked video (nothing is imported), "Add to project" adds it at the last project's playhead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EffectsStudioScreen(onOpenEditor: () -> Unit, viewModel: EffectsStudioViewModel = hiltViewModel(), picker: VideoPicker = systemPicker) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var groupIndex by rememberSaveable { mutableIntStateOf(0) }
    var modeIndex by rememberSaveable { mutableIntStateOf(StudioMode.GROUP.ordinal) }
    var query by rememberSaveable { mutableStateOf("") }
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val mode = StudioMode.entries[modeIndex]
    val group = EffectGroup.entries[groupIndex]
    val open = EffectRegistry.byId(openId)
    LaunchedEffect(message) { if (message != null) { delay(5_000); viewModel.dismissMessage() } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(open?.name ?: "Effects Studio") },
                actions = {
                    if (open == null) {
                        IconButton(onClick = { modeIndex = if (mode == StudioMode.SEARCH) StudioMode.GROUP.ordinal else StudioMode.SEARCH.ordinal },
                            modifier = Modifier.semantics { stateDescription = if (mode == StudioMode.SEARCH) "open" else "closed" }) {
                            Icon(Icons.Outlined.Search, contentDescription = STUDIO_SEARCH)
                        }
                        IconButton(onClick = { modeIndex = if (mode == StudioMode.BOOKMARKS) StudioMode.GROUP.ordinal else StudioMode.BOOKMARKS.ordinal },
                            modifier = Modifier.semantics { stateDescription = if (mode == StudioMode.BOOKMARKS) "open" else "closed" }) {
                            Icon(if (mode == StudioMode.BOOKMARKS) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, contentDescription = STUDIO_BOOKMARKS)
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (open != null) {
                BackHandler { openId = null; viewModel.clearTryOn() }
                EffectDetail(viewModel, open, open.id in bookmarks, picker, onOpenEditor)
            } else Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    for (g in EffectGroup.entries) {
                        val on = mode == StudioMode.GROUP && g == group
                        Box(
                            Modifier.heightIn(min = 48.dp).combinedClickableCompat { groupIndex = g.ordinal; modeIndex = StudioMode.GROUP.ordinal }
                                .testTag(studioGroupTag(g)).semantics { contentDescription = "${g.label} effects"; if (on) stateDescription = "selected" }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(g.label, fontSize = 14.sp, color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (on) Box(Modifier.align(Alignment.BottomCenter).size(24.dp, 2.dp).background(Color.White))
                        }
                    }
                }
                if (mode == StudioMode.SEARCH) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search all effects") },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).semantics { contentDescription = STUDIO_SEARCH_FIELD },
                    )
                }
                val entries = when (mode) {
                    StudioMode.GROUP -> EffectRegistry.inGroup(group)
                    StudioMode.SEARCH -> if (query.isBlank()) emptyList() else EffectRegistry.search(query)
                    StudioMode.BOOKMARKS -> bookmarks.mapNotNull { EffectRegistry.byId(it) }
                }
                if (entries.isEmpty()) {
                    val hint = when (mode) {
                        StudioMode.SEARCH -> if (query.isBlank()) "Type a name to search every effect." else "No effect is called \"$query\"."
                        else -> "No bookmarks yet. Press and hold an effect to bookmark it."
                    }
                    Text(hint, Modifier.fillMaxWidth().padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                } else {
                    LazyColumn(Modifier.fillMaxSize().semantics { contentDescription = STUDIO_LIST }) {
                        items(entries, key = { it.id }) { def ->
                            EffectRow(viewModel, def, def.id in bookmarks, onOpen = { openId = def.id })
                        }
                    }
                }
            }
            message?.let { InfoBanner(it, viewModel::dismissMessage, Modifier.align(Alignment.BottomCenter).padding(8.dp)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier = combinedClickable(onClick = onClick)

/** One effect: its large moving tile, name, description and settings. Tap opens it; long press bookmarks it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EffectRow(vm: EffectsStudioViewModel, def: EffectDef, bookmarked: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClickLabel = "Open", onLongClickLabel = if (bookmarked) "Remove bookmark" else "Bookmark", onLongClick = { vm.toggleBookmark(def) }, onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = studioRowDescription(def); if (bookmarked) stateDescription = "bookmarked" }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(LARGE_TILE_WIDTH).aspectRatio(1.5f).background(TILE_BG, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            MovingTile(vm, def)
            if (bookmarked) Icon(Icons.Outlined.Bookmark, null, Modifier.align(Alignment.TopEnd).padding(3.dp).size(16.dp), tint = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(def.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(def.description, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(EffectDocs.settingsLine(def), fontSize = 11.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
internal fun MovingTile(vm: EffectsStudioViewModel, def: EffectDef, modifier: Modifier = Modifier.fillMaxSize()) {
    val frames by produceState<TileFrames?>(null, def.id) {
        value = try {
            vm.tileSource().effectFrames(def.id, large = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            VLog.w("EffectsStudio", "Tile ${def.id} could not be drawn: ${e.message}")
            null
        }
    }
    val f = frames
    if (f == null || f.frames.isEmpty()) Text(def.name, fontSize = 11.sp, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
    else CyclingFrames(f.frames, f.frameMs, modifier)
}

internal val TILE_BG = Color(0xFF2C2C2C)
private val LARGE_TILE_WIDTH = 150.dp
