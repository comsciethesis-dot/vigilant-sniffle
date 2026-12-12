package com.vedit.feature.editor

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCut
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
import com.vedit.core.model.ai.ScenesFound
import com.vedit.core.model.ai.Silences
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.SceneEdits
import java.io.File

const val SCENES_TOOL = "Scenes"

/** Scene changes found in clip [clipId] (VID-13), in source microseconds, shown on the Scenes level. */
data class SceneSuggestions(val clipId: String, val cutsUs: List<Long>, val frames: Int, val inside: Int)

/** The single selected playing video clip Scenes works on, or null. */
internal fun AiEditActions.sceneClip(): Clip? {
    val m = vm.session?.manifest?.value ?: return null
    val clip = vm.view.value.selection.mapNotNull { m.timeline.clip(it) }.filter { it.kind == ClipKind.VIDEO }.singleOrNull() ?: return null
    if (!clip.isMoving) return null
    return clip.takeIf { m.media.firstOrNull { it.id == clip.mediaId }?.metadata?.packedAlpha == null }
}

/**
 * Scenes (VID-13), step one: the engine's media-job service looks at every frame the clip shows (no model) and the
 * scene changes appear as suggestions on the Scenes level, with how many there are.
 */
internal fun AiEditActions.findScenes() = vm.launch {
    val m = vm.session?.manifest?.value ?: return@launch
    val clip = sceneClip() ?: return@launch vm.showMessage("Select one video clip.")
    val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return@launch
    if (item.id in vm.missing.value) return@launch vm.showMessage("\"${item.displayName}\" is offline. Relink it first.")
    val out = File(vm.context.cacheDir, "ai-results/${client.newId()}.json")
    val job = AiJob.FindScenes(client.newId(), AiImageInput(item.uri, item.displayName), clip.sourceInUs, Silences.toSource(clip, clip.endUs), out.path)
    if (run(job) == null) { out.delete(); return@launch }
    val found = readAndDelete(out) { AiWire.json.decodeFromString(ScenesFound.serializer(), it) }
        ?: return@launch vm.showMessage("The scene changes could not be read back.")
    val session = vm.session ?: return@launch
    val inside = SceneEdits.splitPoints(session.manifest.value.timeline, session.frameMath, clip.id, found.cutsUs).size
    scenes.value = SceneSuggestions(clip.id, found.cutsUs, found.frames, inside)
    vm.visual.open(ClipLevel.SCENES)
}

/** Scenes, step two: split the clip at every scene change (with its linked sound), one undoable edit. */
internal fun AiEditActions.splitScenes() {
    val s = scenes.value ?: return
    val session = vm.session ?: return
    val n = SceneEdits.splitPoints(session.manifest.value.timeline, session.frameMath, s.clipId, s.cutsUs).size
    if (vm.edit { t, fm -> SceneEdits.split(t, fm, s.clipId, s.cutsUs) }) {
        vm.showInfo("Split into ${n + 1} clips at the scene changes.")
        closeScenes()
    }
}

/** Scenes, or step two: a "Scene" marker at each change, one undoable edit. */
internal fun AiEditActions.markScenes() {
    val s = scenes.value ?: return
    if (vm.edit { t, fm -> SceneEdits.mark(t, fm, s.clipId, s.cutsUs) }) {
        vm.showInfo("Marked the scene changes.")
        closeScenes()
    }
}

internal fun AiEditActions.closeScenes() {
    scenes.value = null
    if (vm.view.value.clipLevel == ClipLevel.SCENES) vm.visual.open(null)
}

/** The Scenes level (VID-13): Split at all and Mark all, or a note that there are none. False when [level] isn't it. */
@Composable
internal fun SceneLevelTools(vm: EditorViewModel, level: ClipLevel): Boolean {
    if (level != ClipLevel.SCENES) return false
    val s by vm.ai.scenes.collectAsState()
    val found = s ?: return true
    val n = found.inside
    if (n > 0) {
        Tool(Icons.Outlined.ContentCut, "Split at $n") { vm.ai.splitScenes() }
        Tool(Icons.Outlined.BookmarkAdd, "Mark $n") { vm.ai.markScenes() }
    } else {
        Text("No scene changes in ${found.frames} frames", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
    }
    return true
}
