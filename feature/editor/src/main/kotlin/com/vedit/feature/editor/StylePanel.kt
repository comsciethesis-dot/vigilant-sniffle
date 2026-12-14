package com.vedit.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.ui.FitText
import kotlin.math.roundToInt

const val STYLE_PANEL_TAG = "style-panel"
const val STYLE_TOOL = "Style"
const val STYLE_DONE = "Close Style"
const val STYLE_NONE = "No style effect"
const val STYLE_GRID = "Style effects"
const val BODY_HINT = "Outline effects first find the person with the segmentation model from AI Studio; arm and leg effects (from Lightning Hands on) first track the body with the Pose Landmarker. Each runs once per clip and takes a moment; the original video is not changed."

fun styleTabTag(t: ClipStyleTab) = "style-tab-${t.name}"

/**
 * A clip's Style panel (FX-14, FX-15), in place of the timeline and the toolbar like the Effects panel: the tabs (Video
 * effects; Body effects on a moving video clip), the check mark, a None tile and the twenty moving tiles, and while the clip has a Style effect, a slider
 * for each of its numbers (one undo step when the finger lifts).
 */
@Composable
internal fun StylePanel(vm: EditorViewModel, modifier: Modifier = Modifier) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    // Read as state, so the chosen tile and the sliders follow edits, undo and the selection.
    val media = vm.session?.manifest?.collectAsStateWithLifecycle()?.value?.media.orEmpty()
    vm.view.collectAsStateWithLifecycle().value
    vm.effects.live.collectAsStateWithLifecycle().value
    val style = vm.style
    val tabs = style.tabs()
    val tab = tabs.getOrNull(tabIndex) ?: ClipStyleTab.VIDEO
    val current = style.currentId(tab)
    BackHandler { style.close() }
    Column(modifier.testTag(STYLE_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().height(TOUCH), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                for ((i, t) in tabs.withIndex()) {
                    val on = t == tab
                    Box(
                        Modifier.height(TOUCH).clickable(onClickLabel = t.label) { tabIndex = i; style.showTab(t) }
                            .testTag(styleTabTag(t)).semantics { contentDescription = t.label; if (on) stateDescription = "selected" }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(t.label, fontSize = TAB_LABEL_SIZE, color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (on) Box(Modifier.align(Alignment.BottomCenter).size(24.dp, 2.dp).background(Color.White))
                    }
                }
            }
            IconButton(onClick = style::close, modifier = Modifier.size(TOUCH)) {
                Icon(Icons.Outlined.Check, contentDescription = STYLE_DONE, tint = RULER_TEAL)
            }
        }
        val sliders = style.sliders().takeIf { style.selectedStyle()?.let(StyleActions::groupOf) == tab.group }.orEmpty()
        if (sliders.isNotEmpty()) {
            val values = style.values()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                for (s in sliders) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(s.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LiveSlider(
                            s.label, (values[s.id] ?: s.default).toFloat(), s.min.toFloat()..s.max.toFloat(), steps = 0,
                            format = { "${it.roundToInt()}" },
                            onChange = { style.drag(s.id, it.toDouble()) }, onDone = { style.set(s.id, it.toDouble()) },
                        )
                    }
                }
            }
        }
        if (tab == ClipStyleTab.BODY) {
            // FX-15: say before the first tap that the person is found first, and what that needs.
            val clip = style.picture()
            val found = clip?.let { c -> media.firstOrNull { it.id == c.mediaId }?.metadata?.packedAlpha != null } == true
            if (!found || clip?.pose == null) {
                Text(
                    BODY_HINT, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().semantics { contentDescription = STYLE_GRID },
                contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "none-${tab.name}") { StyleNoneTile(selected = current == null, onClick = { style.clear(tab) }) }
                items(StyleActions.effects(tab), key = { it.id }) { def ->
                    EffectTile(vm, def, selected = def.id == current, bookmarked = false, showGroup = false, onChoose = { style.choose(def) })
                }
            }
        }
    }
}

/** None: takes the Style effect off the clip. */
@Composable
private fun StyleNoneTile(selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Remove", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = STYLE_NONE; if (selected) stateDescription = "selected" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.5f).background(EFFECT_TILE_BG, shape)
                .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Block, contentDescription = null, tint = Color.White)
        }
        FitText("None", fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, textAlign = TextAlign.Center,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}
