package com.vedit.feature.editor

import com.vedit.core.model.MediaItem
import com.vedit.core.model.ai.AiAudioInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.BeatsFound
import com.vedit.core.model.ai.Silences
import com.vedit.core.model.ai.SoundLineUp
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.SoundSyncEdits
import java.io.File
import java.util.Locale

const val BEATS_TOOL = "Beats"
const val LINE_UP_TOOL = "Line up"

/** How far around each clip's shown part [lineUp] listens, so recordings that only partly overlap on the timeline still match. */
private const val LINE_UP_MARGIN_US = 30_000_000L
/** The most of each recording [lineUp] listens to. */
private const val LINE_UP_MAX_US = 15 * 60_000_000L

private fun AiEditActions.fileOf(clip: Clip): MediaItem? {
    val m = vm.session?.manifest?.value ?: return null
    val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return null
    if (item.id in vm.missing.value) { vm.showMessage("\"${item.displayName}\" is offline. Relink it first."); return null }
    return item
}

private fun AiEditActions.resultPath(): File = File(vm.context.cacheDir, "ai-results/${client.newId()}.json")

/**
 * Beats (AUD-15): the selected clip's sound is analysed by the engine's media-job service (no model) and a marker is
 * put on every beat it plays, one undo step.
 */
internal fun AiEditActions.markBeats() = vm.launch {
    val m = vm.session?.manifest?.value ?: return@launch
    val clip = AudioEdits.soundClips(m.timeline, vm.view.value.selection).singleOrNull()
        ?: return@launch vm.showMessage("Select one clip with sound.")
    val item = fileOf(clip) ?: return@launch
    val out = resultPath()
    val input = AiAudioInput(item.uri, item.displayName, clip.sourceInUs, Silences.toSource(clip, clip.endUs))
    if (run(AiJob.FindBeats(client.newId(), input, out.path)) == null) { out.delete(); return@launch }
    val found = readAndDelete(out) { AiWire.json.decodeFromString(BeatsFound.serializer(), it) }
        ?: return@launch vm.showMessage("The beats could not be read; nothing was changed.")
    if (found.bpm == null || found.beatsUs.isEmpty()) return@launch vm.showMessage("No steady beat was found in \"${item.displayName}\".")
    val before = m.timeline.markers.size
    if (vm.edit { t, fm -> SoundSyncEdits.beatMarkers(t, fm, clip.id, found.beatsUs) }) {
        val added = (vm.session?.manifest?.value?.timeline?.markers?.size ?: before) - before
        vm.showInfo("Marked $added beats (about ${String.format(Locale.ROOT, "%.0f", found.bpm)} a minute).")
    }
}

/** The two selected sound clips Line up works on, or null. */
internal fun AiEditActions.lineUpPair(): Pair<Clip, Clip>? {
    val m = vm.session?.manifest?.value ?: return null
    val clips = AudioEdits.soundClips(m.timeline, vm.view.value.selection)
    if (clips.size != 2) return null
    return SoundSyncEdits.mover(clips[0], clips[1])
}

/**
 * Line up (AUD-16): the second recording moves (with its linked clips) so it plays in step with the first, found by
 * comparing when sounds start in both. One undo step; nothing moves without a clear match.
 */
internal fun AiEditActions.lineUp() = vm.launch {
    val (ref, other) = lineUpPair() ?: return@launch vm.showMessage("Select two clips with sound, such as a video and a separate recording.")
    val refItem = fileOf(ref) ?: return@launch
    val otherItem = fileOf(other) ?: return@launch
    fun around(c: Clip, item: MediaItem): AiAudioInput {
        val duration = item.metadata.durationUs ?: c.sourceDurationUs ?: Silences.toSource(c, c.endUs)
        val from = (c.sourceInUs - LINE_UP_MARGIN_US).coerceAtLeast(0)
        val until = minOf(duration, Silences.toSource(c, c.endUs) + LINE_UP_MARGIN_US, from + LINE_UP_MAX_US)
        return AiAudioInput(item.uri, item.displayName, from, until)
    }
    val out = resultPath()
    if (run(AiJob.AlignSound(client.newId(), around(ref, refItem), around(other, otherItem), out.path)) == null) { out.delete(); return@launch }
    val r = readAndDelete(out) { AiWire.json.decodeFromString(SoundLineUp.serializer(), it) }
        ?: return@launch vm.showMessage("The comparison could not be read; nothing was changed.")
    val lag = r.lagUs ?: return@launch vm.showMessage("\"${otherItem.displayName}\" and \"${refItem.displayName}\" don't sound like the same moment, so nothing was moved.")
    if (vm.edit { t, fm -> SoundSyncEdits.align(t, fm, ref.id, other.id, r.referenceFromUs, r.otherFromUs, lag) }) {
        vm.showInfo("\"${otherItem.displayName}\" now plays in step with \"${refItem.displayName}\" (${String.format(Locale.ROOT, "%.0f", r.score * 100)}% alike).")
    }
}
