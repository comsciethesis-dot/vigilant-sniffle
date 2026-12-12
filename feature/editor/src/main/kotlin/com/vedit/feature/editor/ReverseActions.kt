package com.vedit.feature.editor

import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ReversedVideo
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ReverseEdits
import java.io.File

const val REVERSE_TOOL = "Reverse"

/** The single selected moving video clip that Reverse (VID-15) works on, or null. */
internal fun AiEditActions.reversibleVideo(): Clip? {
    val m = vm.session?.manifest?.value ?: return null
    val clip = vm.view.value.selection.mapNotNull { m.timeline.clip(it) }.filter { it.kind == ClipKind.VIDEO }.singleOrNull() ?: return null
    if (clip.frozen) return null
    return clip.takeIf { m.media.firstOrNull { it.id == clip.mediaId }?.metadata?.packedAlpha == null }
}

/**
 * Reverse (VID-15). A clip showing a reversed copy goes back to its original at once. Otherwise a copy in the project
 * that already covers what the clip shows is reused; if there is none, the engine writes one (picture and sound
 * backwards, with progress and Cancel), it is added to the project's media, and the clip and its linked sound switch to
 * it. One undo step either way; the original file is never changed.
 */
internal fun AiEditActions.reverse() = vm.launch {
    val m = vm.session?.manifest?.value ?: return@launch
    val clip = reversibleVideo() ?: return@launch vm.showMessage("Select one video clip to reverse.")
    val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return@launch
    item.metadata.reversedFrom?.let { from ->
        val original = m.media.firstOrNull { it.id == from.mediaId }
            ?: return@launch vm.showMessage("The original of this reversed clip is no longer in the project.")
        if (vm.edit { t, fm -> ReverseEdits.swap(t, fm, clip.id, original.id, from.fromUs, from.untilUs, original.metadata.durationUs, toOriginal = true) }) {
            vm.showInfo("The clip plays forwards again.")
        }
        return@launch
    }
    if (item.id in vm.missing.value) return@launch vm.showMessage("\"${item.displayName}\" is offline. Relink it first.")
    val need = clip.sourceInUs to clip.sourceInUs + clip.sourceNeedFor(clip.durationUs)
    val existing = m.media.firstOrNull { c ->
        val r = c.metadata.reversedFrom
        r != null && r.mediaId == item.id && r.fromUs <= need.first && r.untilUs >= need.second && c.id !in vm.missing.value
    }
    if (existing != null) {
        val r = existing.metadata.reversedFrom!!
        if (vm.edit { t, fm -> ReverseEdits.swap(t, fm, clip.id, existing.id, r.fromUs, r.untilUs, existing.metadata.durationUs) }) {
            vm.showInfo("Reversed with the copy made earlier. Reverse again to play it forwards.")
        }
        return@launch
    }
    val dir = vm.recordingsDir() ?: return@launch
    val stamp = stamp()
    val out = File(dir, "reversed-$stamp.mp4")
    val result = File(dir, ".reversed-$stamp.json")
    val (from, until) = ReverseEdits.sourceRange(clip)
    val end = run(AiJob.ReverseVideo(client.newId(), AiImageInput(item.uri, item.displayName), out.path, result.path, from, until))
    if (end == null) {
        result.delete()
        out.delete()
        return@launch
    }
    val rev = readAndDelete(result) { AiWire.json.decodeFromString(ReversedVideo.serializer(), it) }
    if (rev == null) {
        out.delete()
        return@launch vm.showMessage("The reversed copy's details could not be read; nothing was changed.")
    }
    val session = vm.session ?: return@launch
    val added = library.addGenerated(session, out) { meta -> meta.copy(reversedFrom = com.vedit.core.model.ReversedFrom(item.id, from, until)) }.getOrElse { e ->
        out.delete()
        return@launch vm.showMessage("The reversed copy could not be added: ${e.message}")
    }
    if (vm.edit { t, fm -> ReverseEdits.swap(t, fm, clip.id, added.id, from, until, added.metadata.durationUs ?: rev.durationUs, withSound = rev.hasSound) }) {
        vm.showInfo("${end.message ?: "Reversed."} The original file is unchanged; Reverse again plays it forwards.")
    }
}
