package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.timeline.Clip
import kotlin.math.abs

/** The text sheet's tabs (M3 Part B2). */
enum class TextTab(val label: String) { FONTS("Fonts"), STYLES("Styles"), ANIMATIONS("Animations"), PRESETS("Presets") }

/** The Styles tab's sub-tabs, each with its controls stacked vertically. */
enum class StyleTab(val label: String) {
    TEXT("Text"), GRADIENT("Gradient"), STROKE("Stroke"), GLOW("Glow"), BACKGROUND("Background"), SHADOW("Shadow"),
    SPACING("Spacing"), BOLD_ITALIC("Bold italic"), CASE("Case"),
}

/** The sheet's three resting heights: just the field, half the editor, nearly all of it. */
enum class SheetStop(val label: String) { COLLAPSED("collapsed"), HALF("half"), FULL("full") }

const val TEXT_SHEET_HANDLE = "Text panel handle"
const val TEXT_SHEET_TAG = "text-sheet"
const val TEXT_FULL_SCREEN = "Full-screen text"
const val TEXT_FULL_SCREEN_EXIT = "Exit full-screen text"
const val TEXT_DONE = "Done"

/** The handle (a 48 dp touch target) and the field row: the sheet's collapsed height. */
private val HANDLE_HEIGHT = 48.dp
private val FIELD_ROW_HEIGHT = 72.dp
val TEXT_SHEET_COLLAPSED: Dp = HANDLE_HEIGHT + FIELD_ROW_HEIGHT

/** Heights for the sheet in an editor [total] high: the preview above keeps at least [minPreview]. */
class SheetHeights(total: Dp, topBar: Dp, minPreview: Dp) {
    val collapsed = TEXT_SHEET_COLLAPSED
    val full = (total - topBar - minPreview).coerceAtLeast(collapsed)
    val half = (total * 0.5f).coerceIn(collapsed, full)
    fun of(stop: SheetStop) = when (stop) { SheetStop.COLLAPSED -> collapsed; SheetStop.HALF -> half; SheetStop.FULL -> full }
    fun nearest(h: Dp): SheetStop = SheetStop.entries.minBy { abs((of(it) - h).value) }
}

/**
 * Editing text (M3 Part B2, CapCut-style): a sheet under the preview with the text field at the top, a
 * button that opens the field full screen and a check mark to finish, then the Fonts, Styles and
 * Presets tabs. The handle drags the sheet between just the field, half the editor (the default) and
 * nearly all of it; the preview above stays visible with the whole canvas, so the text stays in view.
 *
 * [height] is the sheet's current height, moved live by the handle; [stop] is where it rests.
 */
@Composable
internal fun TextSheet(
    vm: EditorViewModel, view: EditorView, clip: Clip, draft: MutableState<String>,
    heights: SheetHeights, height: Dp, onDrag: (Dp) -> Unit, onSettle: () -> Unit, onStop: (SheetStop) -> Unit,
    onFullScreen: () -> Unit, onImportFont: () -> Unit,
) {
    val density = LocalDensity.current
    val stop = heights.nearest(height)
    BackHandler { vm.text.closeSheet() }
    // Leaving the sheet any way (another clip selected, the clip deleted) keeps what was typed.
    DisposableEffect(clip.id) { onDispose { vm.text.commitText() } }
    Column(
        Modifier.fillMaxWidth().height(height).clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerLow)
            .semantics { contentDescription = TEXT_SHEET_TAG },
    ) {
        Box(
            Modifier.fillMaxWidth().height(HANDLE_HEIGHT)
                .draggable(
                    rememberDraggableState { dy -> onDrag(-with(density) { dy.toDp() }) },
                    Orientation.Vertical, onDragStopped = { onSettle() },
                )
                .semantics {
                    contentDescription = TEXT_SHEET_HANDLE
                    stateDescription = stop.label
                    customActions = listOf(
                        CustomAccessibilityAction("Expand") { onStop(if (stop == SheetStop.COLLAPSED) SheetStop.HALF else SheetStop.FULL); true },
                        CustomAccessibilityAction("Collapse") { onStop(if (stop == SheetStop.FULL) SheetStop.HALF else SheetStop.COLLAPSED); true },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(40.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(2.dp)))
        }
        TextFieldRow(vm, view, clip, draft, onFullScreen)
        if (height > heights.collapsed + 8.dp) {
            TabRow(selectedTabIndex = view.textTab.ordinal, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                for (tab in TextTab.entries) {
                    Tab(selected = view.textTab == tab, onClick = { vm.text.openTab(tab) }, modifier = Modifier.height(48.dp)) {
                        FitText(tab.label, fontSize = TAB_LABEL_SIZE)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                val style = vm.text.style()
                if (style != null) when (view.textTab) {
                    TextTab.FONTS -> FontsTab(vm, style, onImportFont)
                    TextTab.STYLES -> StylesTab(vm, view, style)
                    TextTab.ANIMATIONS -> AnimationsTab(vm)
                    TextTab.PRESETS -> PresetsTab(vm)
                }
            }
        }
    }
}

/** Tab labels in the sheet: about 14 sp (owner request, Part B2). */
internal val TAB_LABEL_SIZE = 14.sp

@Composable
private fun TextFieldRow(vm: EditorViewModel, view: EditorView, clip: Clip, draft: MutableState<String>, onFullScreen: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(clip.id, view.textKeyboard) { if (view.textKeyboard) runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxWidth().height(FIELD_ROW_HEIGHT).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = draft.value, onValueChange = { draft.value = it; vm.text.previewText(clip.id, it) }, maxLines = 2,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = TEXT_INPUT_DESCRIPTION },
        )
        IconButton(onClick = onFullScreen, modifier = Modifier.size(TOUCH)) { Icon(Icons.Outlined.OpenInFull, contentDescription = TEXT_FULL_SCREEN) }
        IconButton(onClick = vm.text::closeSheet, modifier = Modifier.size(TOUCH)) { Icon(Icons.Outlined.Check, contentDescription = TEXT_DONE, tint = MaterialTheme.colorScheme.primary) }
    }
}

/** The text field over the whole editor, for long text; the check mark returns to the sheet. */
@Composable
internal fun TextFullScreen(vm: EditorViewModel, clip: Clip, draft: MutableState<String>, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val focus = remember { FocusRequester() }
    LaunchedEffect(clip.id) { runCatching { focus.requestFocus() } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Edit text", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onClose, modifier = Modifier.size(TOUCH)) { Icon(Icons.Outlined.CloseFullscreen, contentDescription = TEXT_FULL_SCREEN_EXIT) }
            }
            HorizontalDivider()
            OutlinedTextField(
                value = draft.value, onValueChange = { draft.value = it; vm.text.previewText(clip.id, it) },
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp).focusRequester(focus)
                    .semantics { contentDescription = "$TEXT_INPUT_DESCRIPTION, full screen" },
            )
        }
    }
}

/** Width of a 48 dp square control. */
internal val TOUCH = 48.dp
