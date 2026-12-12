package com.vedit.feature.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.CameraMotion
import com.vedit.core.model.ai.Silences
import com.vedit.core.model.ai.SpotPath
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.FollowEdits
import com.vedit.core.model.timeline.StabilizeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.visual.MotionEstimator
import com.vedit.core.model.visual.Pt
import com.vedit.core.model.visual.StabilizePath
import com.vedit.core.model.visual.VisualGeometry
import java.io.File

const val STABILIZE_TOOL = "Stabilize"
const val TRACK_TOOL = "Track"
const val REFRAME_TOOL = "Smart reframe"

/** Stabilization strengths offered (VID-16): smoothing and the share of each side given up. */
enum class StabilizeChoice(val label: String, val strength: Int, val margin: Double) {
    OFF("Off", 0, 0.0), LOW("Low", 25, 0.05), MEDIUM("Medium", 50, 0.08), HIGH("High", 85, 0.12),
}

private fun AiEditActions.resultFile(): File = File(vm.context.cacheDir, "ai-results/${client.newId()}.json")

private fun AiEditActions.offline(mediaId: String): Boolean {
    val item = vm.session?.manifest?.value?.media?.firstOrNull { it.id == mediaId } ?: return true
    if (item.id in vm.missing.value) { vm.showMessage("\"${item.displayName}\" is offline. Relink it first."); return true }
    return false
}

private fun AiEditActions.inputOf(clip: Clip): AiImageInput? {
    val item = vm.session?.manifest?.value?.media?.firstOrNull { it.id == clip.mediaId } ?: return null
    return AiImageInput(item.uri, item.displayName)
}

/**
 * Stabilize (VID-16): the first time, the engine measures the camera's shake in the part the clip shows (no model);
 * then the chosen strength turns it into a moving crop, turn and zoom on the clip. One undo step; Off removes it.
 */
internal fun AiEditActions.stabilize(choice: StabilizeChoice) = vm.launch {
    val clip = sceneClip() ?: return@launch vm.showMessage("Select one video clip.")
    if (choice == StabilizeChoice.OFF) {
        if (clip.stabilization != null && vm.edit { t, _ -> StabilizeEdits.remove(t, clip.id) }) vm.showInfo("Stabilization is off.")
        return@launch
    }
    if (offline(clip.mediaId)) return@launch
    val input = inputOf(clip) ?: return@launch
    val from = clip.sourceInUs
    val until = Silences.toSource(clip, clip.endUs)
    val key = "${clip.mediaId}:$from:$until"
    val motion = shakeCache[key] ?: run {
        val out = resultFile()
        if (run(AiJob.AnalyseShake(client.newId(), input, from, until, out.path)) == null) { out.delete(); return@launch }
        val m = readAndDelete(out) { AiWire.json.decodeFromString(CameraMotion.serializer(), it) }
            ?: return@launch vm.showMessage("The measured shake could not be read; nothing was changed.")
        shakeCache[key] = m
        m
    }
    val motions = motion.timesUs.indices.map { MotionEstimator.Motion(motion.dx[it] / 100.0, motion.dy[it] / 100.0, motion.turn[it] / 1_000_000.0, 0) }
    val s = StabilizePath.build(motion.timesUs, motions, motion.width, motion.height, choice.strength, choice.margin)
    if (vm.edit { t, _ -> StabilizeEdits.set(t, clip.id, s) }) vm.showInfo("Stabilized (${choice.label.lowercase()}): the picture is zoomed ${"%.0f".format(100 / (1 - 2 * choice.margin) - 100)}% to make room.")
}

/** The overlay that Track would move and the video under it at the playhead, or null. */
internal fun AiEditActions.trackPair(t: Timeline): Pair<Clip, Clip>? {
    val sel = vm.view.value.selection.singleOrNull() ?: return null
    val overlay = t.clip(sel) ?: return null
    if (!overlay.kind.trackKind.isVisual || overlay.kind == ClipKind.SUBTITLE || overlay.isEffect) return null
    val at = vm.view.value.playheadUs
    if (!overlay.covers(at)) return null
    val index = t.tracks.indexOfFirst { tr -> tr.clips.any { it.id == overlay.id } }
    val video = t.tracks.drop(index + 1).asSequence().filter { it.kind.isVisual && !it.hidden }
        .mapNotNull { tr -> tr.clips.firstOrNull { it.covers(at) } }.firstOrNull() ?: return null
    if (video.kind != ClipKind.VIDEO || !video.isMoving) return null
    return overlay to video
}

/**
 * Track (VID-18): the spot of the video under the selected overlay's centre, at the playhead, is followed forwards
 * by the engine (no model), and the overlay gets position keyframes that keep it on the spot. One undo step.
 */
internal fun AiEditActions.track() = vm.launch {
    val session = vm.session ?: return@launch
    val m = session.manifest.value
    val (overlay, video) = trackPair(m.timeline) ?: return@launch vm.showMessage("Select a clip that sits over a video at the playhead.")
    if (offline(video.mediaId)) return@launch
    val (pw, ph) = vm.visual.pictureSize(video) ?: return@launch vm.showMessage("The video's size is not known; open it in the media library first.")
    val canvas = m.settings.resolution
    val at = vm.view.value.playheadUs
    val look = overlay.visualAt(at)
    val g = VisualGeometry.layer(pw, ph, canvas.width, canvas.height, video.shownAt(at))
    val q = g.toQuad(Pt((0.5 + look.x) * canvas.width, (0.5 + look.y) * canvas.height))
    if (q.x !in 0.0..1.0 || q.y !in 0.0..1.0) return@launch vm.showMessage("Move the clip's centre over the spot in the video it should follow.")
    val fu = if (g.flipH) 1 - q.x else q.x
    val fv = if (g.flipV) 1 - q.y else q.y
    val px = g.crop.left + fu * g.crop.width
    val py = g.crop.top + fv * g.crop.height
    val from = video.sourceTimeAt(at)
    val until = Silences.toSource(video, minOf(overlay.endUs, video.endUs))
    val input = inputOf(video) ?: return@launch
    val out = resultFile()
    if (run(AiJob.TrackSpot(client.newId(), input, from, until, px, py, SPOT_SIZE, out.path)) == null) { out.delete(); return@launch }
    val path = readAndDelete(out) { AiWire.json.decodeFromString(SpotPath.serializer(), it) }
        ?: return@launch vm.showMessage("The tracked path could not be read; nothing was changed.")
    val frame = FollowEdits.Frame(pw, ph, canvas.width, canvas.height)
    if (vm.edit { t, fm -> FollowEdits.follow(t, fm, overlay.id, video.id, path, frame) }) {
        val lost = path.lostAtUs?.let { " The spot was lost after ${"%.1f".format((it - from) / 1e6)} s; the clip stays where it was then." } ?: ""
        vm.showInfo("The clip now follows the spot.$lost")
    }
}

/**
 * Smart reframe (AI-12): a face (or else object) detection model finds the main subject about five times a second and
 * the clip fills the canvas and pans to keep it in view, as position keyframes. One undo step.
 */
internal fun AiEditActions.reframe() = vm.launch {
    val session = vm.session ?: return@launch
    val clip = sceneClip() ?: return@launch vm.showMessage("Select one video clip.")
    if (offline(clip.mediaId)) return@launch
    val model = modelFor(AiTask.FACE_DETECTION) ?: modelFor(AiTask.OBJECT_DETECTION)
        ?: return@launch vm.showMessage("Import a face or object detection model in AI Studio first.")
    val (pw, ph) = vm.visual.pictureSize(clip) ?: return@launch vm.showMessage("The video's size is not known; open it in the media library first.")
    val canvas = session.manifest.value.settings.resolution
    val input = inputOf(clip) ?: return@launch
    val out = resultFile()
    if (run(AiJob.FindSubject(client.newId(), input, clip.sourceInUs, Silences.toSource(clip, clip.endUs), model.id, out.path)) == null) { out.delete(); return@launch }
    val path = readAndDelete(out) { AiWire.json.decodeFromString(SpotPath.serializer(), it) }
        ?: return@launch vm.showMessage("The subject's path could not be read; nothing was changed.")
    if (vm.edit { t, fm -> FollowEdits.reframe(t, fm, clip.id, path, FollowEdits.Frame(pw, ph, canvas.width, canvas.height)) }) {
        vm.showInfo("Reframed: the clip fills the canvas and follows the ${if (model.task == AiTask.FACE_DETECTION) "face" else "subject"} (found in ${path.found} of ${path.looked} looks).")
    }
}

/** The Stabilize level (VID-16): Off, Low, Medium, High; the current one is selected. False when [level] isn't it. */
@Composable
internal fun StabilizeLevelTools(vm: EditorViewModel, timeline: Timeline, level: ClipLevel): Boolean {
    if (level != ClipLevel.STABILIZE) return false
    val clip = vm.view.value.selection.singleOrNull()?.let { timeline.clip(it) } ?: return true
    val current = clip.stabilization
    for (c in StabilizeChoice.entries) {
        val selected = if (c == StabilizeChoice.OFF) current == null else current?.strength == c.strength
        Tool(if (c == StabilizeChoice.OFF) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam, c.label, selected = selected) { vm.ai.stabilize(c) }
    }
    return true
}

/** Stabilize, Track and Smart reframe in the clip's tools, each shown only when it can act. */
@Composable
internal fun MotionClipTools(vm: EditorViewModel, timeline: Timeline) {
    val models by vm.ai.models.collectAsState()
    val video = vm.ai.sceneClip()
    if (video != null) Tool(Icons.Outlined.Videocam, STABILIZE_TOOL) { vm.visual.open(ClipLevel.STABILIZE) }
    if (vm.ai.trackPair(timeline) != null) Tool(Icons.Outlined.GpsFixed, TRACK_TOOL) { vm.ai.track() }
    if (video != null && models.any { it.task == AiTask.FACE_DETECTION || it.task == AiTask.OBJECT_DETECTION }) {
        Tool(Icons.Outlined.CenterFocusStrong, REFRAME_TOOL) { vm.ai.reframe() }
    }
}

/** Size of the tracked spot, as a share of the picture's width. */
private const val SPOT_SIZE = 0.06
