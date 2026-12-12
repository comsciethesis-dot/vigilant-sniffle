package com.vedit.feature.editor

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixNormal
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Stars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ColorSamples
import com.vedit.core.model.ai.HighlightMeasures
import com.vedit.core.model.ai.Highlights
import com.vedit.core.model.ai.Silences
import com.vedit.core.model.color.AutoEnhance
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ColorEdits
import com.vedit.core.model.timeline.HighlightEdits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

const val HIGHLIGHTS_TOOL = "Highlights"
const val AUTO_ENHANCE_TOOL = "Auto enhance"

/** Highlight lengths offered, in seconds; only those under 70% of the clip are shown. */
private val LENGTHS_S = listOf(15, 30, 60)
/** Shortest clip Highlights is offered on. */
private const val MIN_CLIP_US = 6_000_000L

/** What Highlights measured in clip [clipId] (AI-13); the Highlights level offers lengths to keep from it. */
data class HighlightChoice(val clipId: String, val measures: HighlightMeasures) {
    val lengthsS: List<Int> get() = LENGTHS_S.filter { it * 1_000_000L <= (measures.untilUs - measures.fromUs) * 7 / 10 }
        .ifEmpty { listOf(((measures.untilUs - measures.fromUs) / 2 / 1_000_000L).toInt().coerceAtLeast(2)) }
    fun parts(seconds: Int): List<Pair<Long, Long>> = Highlights.pick(measures, seconds * 1_000_000L).map { it.fromUs to it.untilUs }
}

/** The single selected video clip Highlights works on (long enough to pick from), or null. */
internal fun AiEditActions.highlightClip(): Clip? = sceneClip()?.takeIf { it.durationUs >= MIN_CLIP_US }

private fun AiEditActions.inputFor(clip: Clip): AiImageInput? {
    val m = vm.session?.manifest?.value ?: return null
    val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return null
    if (item.id in vm.missing.value) { vm.showMessage("\"${item.displayName}\" is offline. Relink it first."); return null }
    return AiImageInput(item.uri, item.displayName)
}

/** Highlights (AI-13), step one: the engine measures sound and motion through the clip (no model); the level opens. */
internal fun AiEditActions.findHighlights() = vm.launch {
    val clip = highlightClip() ?: return@launch vm.showMessage("Select one video clip of at least 6 seconds.")
    val input = inputFor(clip) ?: return@launch
    val out = File(vm.context.cacheDir, "ai-results/${client.newId()}.json")
    if (run(AiJob.FindHighlights(client.newId(), input, clip.sourceInUs, Silences.toSource(clip, clip.endUs), out.path)) == null) { out.delete(); return@launch }
    val m = readAndDelete(out) { AiWire.json.decodeFromString(HighlightMeasures.serializer(), it) }
        ?: return@launch vm.showMessage("The highlights could not be read back.")
    highlights.value = HighlightChoice(clip.id, m)
    vm.visual.open(ClipLevel.HIGHLIGHTS)
}

/** Highlights, step two: keep only the best [seconds] of the clip, back to back. One undoable edit. */
internal fun AiEditActions.keepHighlights(seconds: Int) {
    val h = highlights.value ?: return
    val parts = h.parts(seconds)
    if (vm.edit { t, fm -> HighlightEdits.keep(t, fm, h.clipId, parts) }) {
        vm.showInfo("Kept the best ${parts.size} part${if (parts.size == 1) "" else "s"}, about $seconds s.")
        closeHighlights()
    }
}

/** Highlights, or step two: a "Highlight" marker where each of the best parts starts. One undoable edit. */
internal fun AiEditActions.markHighlights() {
    val h = highlights.value ?: return
    if (vm.edit { t, fm -> HighlightEdits.mark(t, fm, h.clipId, h.parts(h.lengthsS.first())) }) {
        vm.showInfo("Marked the highlights.")
        closeHighlights()
    }
}

internal fun AiEditActions.closeHighlights() {
    highlights.value = null
    if (vm.view.value.clipLevel == ClipLevel.HIGHLIGHTS) vm.visual.open(null)
}

/** The Highlights level (AI-13): Keep N s for each length, and Mark. False when [level] isn't it. */
@Composable
internal fun HighlightLevelTools(vm: EditorViewModel, level: ClipLevel): Boolean {
    if (level != ClipLevel.HIGHLIGHTS) return false
    val h by vm.ai.highlights.collectAsState()
    val found = h ?: return true
    if (found.measures.motion.isEmpty()) {
        Text("Nothing to choose from", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
        return true
    }
    for (s in found.lengthsS) Tool(Icons.Outlined.Stars, "Keep $s s") { vm.ai.keepHighlights(s) }
    Tool(Icons.Outlined.BookmarkAdd, "Mark") { vm.ai.markHighlights() }
    return true
}

/** The single selected video (playing) or photo clip Auto enhance works on, or null. */
internal fun AiEditActions.enhanceClip(): Clip? {
    val m = vm.session?.manifest?.value ?: return null
    val clip = vm.view.value.selection.singleOrNull()?.let { m.timeline.clip(it) } ?: return null
    return when (clip.kind) {
        ClipKind.IMAGE -> clip
        ClipKind.VIDEO -> sceneClip()
        else -> null
    }
}

/**
 * Auto enhance (AI-14): the engine samples the clip's colours (a photo, or eight frames of a video; no model), and
 * `AutoEnhance` picks gentle Adjust settings, set on the clip's own Adjust clip (added if needed). One undoable edit;
 * the sliders show what was chosen and can be changed.
 */
internal fun AiEditActions.autoEnhance() = vm.launch {
    val clip = enhanceClip() ?: return@launch vm.showMessage("Select one video or photo clip.")
    val input = inputFor(clip) ?: return@launch
    val out = File(vm.context.cacheDir, "ai-results/${client.newId()}.json")
    val photo = clip.kind == ClipKind.IMAGE
    val until = if (photo) 0 else Silences.toSource(clip, clip.endUs)
    if (run(AiJob.SampleColors(client.newId(), input, photo, clip.sourceInUs, until, out.path)) == null) { out.delete(); return@launch }
    val samples = readAndDelete(out) { AiWire.json.decodeFromString(ColorSamples.serializer(), it) }
        ?: return@launch vm.showMessage("The colours could not be read back.")
    val r = withContext(Dispatchers.Default) { AutoEnhance.choose(samples.rgb.toIntArray()) }
        ?: return@launch vm.showMessage("Too little of the picture could be read to judge it.")
    if (!AutoEnhance.changes(r)) return@launch vm.showInfo("This clip already looks balanced; nothing was changed.")
    if (vm.edit { t, fm -> ColorEdits.autoEnhance(t, fm, clip.id, r.values) }) {
        val said = r.values.filterValues { it != 0.0 }.entries.joinToString { (k, v) -> "${k.replaceFirstChar { it.uppercase() }} ${String.format(Locale.ROOT, "%+.0f", v)}" }
        vm.showInfo("Enhanced: $said.")
    }
}

/** Highlights and Auto enhance in the clip's tools, each shown only when it can act. */
@Composable
internal fun AnalysisClipTools(vm: EditorViewModel) {
    if (vm.ai.highlightClip() != null) Tool(Icons.Outlined.Stars, HIGHLIGHTS_TOOL) { vm.ai.findHighlights() }
    if (vm.ai.enhanceClip() != null) Tool(Icons.Outlined.AutoFixNormal, AUTO_ENHANCE_TOOL) { vm.ai.autoEnhance() }
}
