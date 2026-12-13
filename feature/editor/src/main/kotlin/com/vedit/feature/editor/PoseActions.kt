package com.vedit.feature.editor

import android.net.Uri
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.PoseTracked
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.CutoutEdits
import com.vedit.core.model.timeline.PoseRef
import java.io.File

/** What [trackPose] made: the clip's [PoseRef] and in how many frames the person was found. */
internal data class TrackedPose(val ref: PoseRef, val found: PoseTracked)

/**
 * Arm and leg tracking (FX-16): the clip's part of its video goes through the imported Pose Landmarker once; the body
 * points are kept in a file next to the project's other generated files (the original video is only read). Null, with
 * the reason shown, when there is no pose model, the video is offline, or nobody was found.
 */
internal suspend fun AiEditActions.trackPose(clip: Clip): TrackedPose? {
    val m = vm.session?.manifest?.value ?: return null
    val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return null
    if (item.id in vm.missing.value) return null.also { vm.showMessage("\"${item.displayName}\" is offline. Relink it first.") }
    val model = modelFor(AiTask.POSE_LANDMARKS)
        ?: return null.also { vm.showMessage(NO_POSE_MODEL) }
    val dir = vm.recordingsDir() ?: return null
    val stamp = stamp()
    val out = File(dir, "pose-$stamp.vpose")
    val result = File(vm.context.cacheDir, "ai-results/pose-$stamp.json")
    val (from, until) = CutoutEdits.sourceRange(clip)
    val job = AiJob.TrackPose(client.newId(), AiImageInput(item.uri, item.displayName), from, until, model.id, out.path, result.path, item.metadata.packedAlpha)
    if (run(job) == null) {
        out.delete()
        result.delete()
        return null
    }
    val found = readAndDelete(result) { AiWire.json.decodeFromString(PoseTracked.serializer(), it) }
    if (found == null || !out.isFile) {
        out.delete()
        return null.also { vm.showMessage("The tracked body points could not be read; nothing was changed.") }
    }
    return TrackedPose(PoseRef(Uri.fromFile(out).toString(), 0), found)
}

internal const val NO_POSE_MODEL = "Import the MediaPipe Pose Landmarker (for example pose_landmarker_heavy.task) in AI Studio first: it tracks the arms and legs."
