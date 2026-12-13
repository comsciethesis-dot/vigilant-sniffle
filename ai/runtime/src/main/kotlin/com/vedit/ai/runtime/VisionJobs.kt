package com.vedit.ai.runtime

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.vedit.ai.vision.LoadedVision
import com.vedit.ai.vision.MediaPipeModels
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.Accelerator
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiRuntime
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.Detections
import com.vedit.core.model.ai.MatteRefiner
import com.vedit.core.model.ai.PackedAlphaMath
import com.vedit.core.model.ai.VideoCutout
import com.vedit.core.project.ai.ModelJobCancelled
import com.vedit.core.project.ai.ModelStore
import java.io.File

/**
 * The picture jobs (AI-05, AI-07, AI-09), run on the AI engine's worker thread. Pictures are decoded at most
 * [MAX_SIDE] pixels on their longer side (turned upright by their EXIF orientation), so a 50-megapixel photo can't run
 * the engine out of memory; the cut-out is written at that size, through a temporary file renamed at the end.
 */
class VisionJobs(private val resolver: ContentResolver, private val store: ModelStore, private val host: ModelHost) {

    fun run(job: AiJob, ctx: JobContext): AiEvent.Finished = when (job) {
        is AiJob.RemoveBackground -> removeBackground(job, ctx)
        is AiJob.RemoveVideoBackground -> removeVideoBackground(job, ctx)
        is AiJob.Detect -> detect(job, ctx)
        is AiJob.SetAccelerator -> setAccelerator(job, ctx)
        is AiJob.FindSubject -> findSubject(job, ctx)
        is AiJob.TrackPose -> trackPose(job, ctx)
        else -> throw IllegalArgumentException("Not a picture job")
    }

    private fun model(id: String, vararg tasks: AiTask): AiModelManifest {
        val m = store.read(id) ?: throw JobFailure("The model is no longer there. Pick another in AI Studio.")
        if (m.task !in tasks) throw JobFailure("\"${m.name}\" is not a ${tasks.joinToString(" or ") { it.label.lowercase() }} model.")
        return m
    }

    private inline fun <reified T : LoadedVision> loaded(m: AiModelManifest, ctx: JobContext): T {
        ctx.progress(null, "Loading ${m.name}…")
        return host.get(m, 1) as? T ?: throw JobFailure("\"${m.name}\" is not the kind of model this needs.")
    }

    private fun picture(input: AiImageInput): Bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, Uri.parse(input.uri))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longer = maxOf(info.size.width, info.size.height)
            if (longer > MAX_SIDE) {
                val f = MAX_SIDE.toDouble() / longer
                decoder.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
            }
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false).also { _ -> it.recycle() } }
    } catch (e: Exception) {
        throw JobFailure("\"${input.name}\" can't be read as a picture: ${e.message ?: e.javaClass.simpleName}")
    }

    private fun removeBackground(job: AiJob.RemoveBackground, ctx: JobContext): AiEvent.Finished {
        val m = model(job.modelId, AiTask.IMAGE_SEGMENTATION)
        val seg = loaded<LoadedVision.Segmenter>(m, ctx)
        ctx.progress(0.1f, "Reading ${job.input.name}")
        val pic = picture(job.input)
        try {
            if (ctx.cancelled) throw ModelJobCancelled()
            ctx.progress(0.3f, "Finding the subject with ${m.name}")
            val alpha = MediaPipeModels.subjectAlpha(seg, pic)
            val kept = alpha.count { it >= 0.5f }.toDouble() / alpha.size
            if (kept < MIN_SUBJECT) throw JobFailure("${m.name} found no subject in \"${job.input.name}\" (${"%.1f".format(kept * 100)}% of the picture). It is made for ${subjectOf(seg)}.")
            if (ctx.cancelled) throw ModelJobCancelled()
            ctx.progress(0.6f, "Cleaning up the edges")
            val (gw, gh) = PackedAlphaMath.analysisSize(pic.width, pic.height, MatteRefiner.WORK_SIDE)
            val refined = MatteRefiner(overTime = false).refine(alpha, pic.width, pic.height, lumaOf(pic, gw, gh), gw, gh)
            if (ctx.cancelled) throw ModelJobCancelled()
            ctx.progress(0.7f, "Writing the cut-out")
            val w = pic.width
            val row = IntArray(w)
            val out = Bitmap.createBitmap(w, pic.height, Bitmap.Config.ARGB_8888)
            try {
                for (y in 0 until pic.height) {
                    pic.getPixels(row, 0, w, 0, y, w, 1)
                    for (x in 0 until w) {
                        val m = if (gw == w && gh == pic.height) refined[y * w + x] else PackedAlphaMath.sample(refined, gw, gh, (x + 0.5) / w, (y + 0.5) / pic.height)
                        val a = ((row[x] ushr 24) * m + 0.5f).toInt().coerceIn(0, 255)
                        row[x] = (a shl 24) or (row[x] and 0xFFFFFF)
                    }
                    out.setPixels(row, 0, w, 0, y, w, 1)
                }
                val file = File(job.outPath)
                val tmp = File(file.parentFile, ".${file.name}.part")
                tmp.parentFile?.mkdirs()
                try {
                    tmp.outputStream().use { s -> if (!out.compress(Bitmap.CompressFormat.PNG, 100, s)) throw JobFailure("The cut-out could not be saved.") ; s.fd.sync() }
                    if (!tmp.renameTo(file)) throw JobFailure("The cut-out could not be saved.")
                } catch (e: Throwable) {
                    tmp.delete()
                    throw e
                }
            } finally {
                out.recycle()
            }
            VLog.i(TAG, "Cut-out of ${job.input.name}: ${w}×${pic.height}, subject ${"%.1f".format(kept * 100)}%")
            return AiEvent.Finished(job.id, "Cut out the subject (${"%.0f".format(kept * 100)}% of the picture) with ${m.name}.", m.id, job.outPath)
        } finally {
            pic.recycle()
        }
    }

    /** [pic]'s luma (BT.709, 0..1) scaled to [w] × [h], the guide for [MatteRefiner]. */
    private fun lumaOf(pic: Bitmap, w: Int, h: Int): FloatArray {
        val small = if (w == pic.width && h == pic.height) pic else Bitmap.createScaledBitmap(pic, w, h, true)
        try {
            val px = IntArray(w * h)
            small.getPixels(px, 0, w, 0, 0, w, h)
            return FloatArray(w * h) { k ->
                val c = px[k]
                (0.2126f * ((c shr 16) and 0xFF) + 0.7152f * ((c shr 8) and 0xFF) + 0.0722f * (c and 0xFF)) / 255f
            }
        } finally {
            if (small !== pic) small.recycle()
        }
    }

    /** AI-06: every frame of the clip's part of the video through the segmenter, into a packed-alpha MP4 ([VideoMatte]). */
    private fun removeVideoBackground(job: AiJob.RemoveVideoBackground, ctx: JobContext): AiEvent.Finished {
        val m = model(job.modelId, AiTask.IMAGE_SEGMENTATION)
        val seg = loaded<LoadedVision.Segmenter>(m, ctx)
        val out = File(job.outPath)
        val result = VideoMatte(resolver, job.input, out, job.fromUs, job.untilUs, { ctx.cancelled }, { f, t -> ctx.progress(f, t) }) { pic ->
            MediaPipeModels.subjectAlpha(seg, pic)
        }.run()
        if (result.subjectShare < MIN_SUBJECT) {
            out.delete()
            throw JobFailure("${m.name} found no subject in \"${job.input.name}\" (${"%.1f".format(result.subjectShare * 100)}% of the picture on average). It is made for ${subjectOf(seg)}.")
        }
        val res = File(job.resultPath)
        res.parentFile?.mkdirs()
        val tmp = File(res.parentFile, ".${res.name}.part")
        tmp.writeText(AiWire.json.encodeToString(VideoCutout.serializer(), result))
        if (!tmp.renameTo(res)) { tmp.delete(); out.delete(); throw JobFailure("The result could not be saved.") }
        VLog.i(TAG, "Video cut-out of ${job.input.name}: ${result.frames} frames, ${result.pictureWidth}×${result.pictureHeight} ${result.layout}, subject ${"%.1f".format(result.subjectShare * 100)}%")
        return AiEvent.Finished(job.id, "Cut out the subject in ${result.frames} frames (${"%.0f".format(result.subjectShare * 100)}% of the picture) with ${m.name}.", m.id, job.outPath)
    }

    private fun subjectOf(seg: LoadedVision.Segmenter): String =
        seg.labels.filterNot { it.equals("background", true) }.take(4).joinToString(", ").ifEmpty { "people" }

    private fun detect(job: AiJob.Detect, ctx: JobContext): AiEvent.Finished {
        val m = model(job.modelId, AiTask.FACE_DETECTION, AiTask.OBJECT_DETECTION)
        val det = loaded<LoadedVision>(m, ctx)
        val pic = picture(job.input)
        try {
            ctx.progress(0.5f, "Looking with ${m.name}")
            val boxes = MediaPipeModels.detect(det, pic)
            val out = File(job.resultPath)
            out.parentFile?.mkdirs()
            val tmp = File(out.parentFile, ".${out.name}.part")
            tmp.writeText(AiWire.json.encodeToString(Detections.serializer(), Detections(boxes, pic.width, pic.height, m.name)))
            if (!tmp.renameTo(out)) { tmp.delete(); throw JobFailure("The result could not be saved.") }
            val what = if (m.task == AiTask.FACE_DETECTION) "faces" else "objects"
            return AiEvent.Finished(job.id, "Found ${boxes.size} $what.", m.id, job.resultPath)
        } finally {
            pic.recycle()
        }
    }

    /** AI-12: [SubjectFinder] with the chosen face or object detection model; writes the [com.vedit.core.model.ai.SpotPath]. */
    private fun findSubject(job: AiJob.FindSubject, ctx: JobContext): AiEvent.Finished {
        val m = model(job.modelId, AiTask.FACE_DETECTION, AiTask.OBJECT_DETECTION)
        val det = loaded<LoadedVision>(m, ctx)
        val path = SubjectFinder(resolver, det, ctx).run(job)
        if (path.found == 0) throw JobFailure("${m.name} found no ${if (m.task == AiTask.FACE_DETECTION) "face" else "subject"} in ${path.looked} frames of \"${job.input.name}\", so nothing was changed.")
        MotionJobs.writeResult(job.resultPath, AiWire.json.encodeToString(com.vedit.core.model.ai.SpotPath.serializer(), path))
        return AiEvent.Finished(job.id, "Found the subject in ${path.found} of ${path.looked} frames.", m.id, job.resultPath)
    }

    /** FX-16: [PoseTracker] with the chosen pose model; writes the pose file and a [com.vedit.core.model.ai.PoseTracked]. */
    private fun trackPose(job: AiJob.TrackPose, ctx: JobContext): AiEvent.Finished {
        val m = model(job.modelId, AiTask.POSE_LANDMARKS)
        val pose = loaded<LoadedVision.Pose>(m, ctx)
        val found = PoseTracker(resolver, pose, ctx).run(job)
        if (found.found == 0) throw JobFailure("${m.name} found no person in ${found.looked} frames of \"${job.input.name}\", so nothing was changed.")
        MotionJobs.writeResult(job.resultPath, AiWire.json.encodeToString(com.vedit.core.model.ai.PoseTracked.serializer(), found))
        return AiEvent.Finished(job.id, "Tracked arms and legs in ${found.found} of ${found.looked} frames with ${m.name}.", m.id, job.outPath)
    }

    /** Switches a picture model to [AiJob.SetAccelerator.accelerator] only if it loads and runs there. */
    private fun setAccelerator(job: AiJob.SetAccelerator, ctx: JobContext): AiEvent.Finished {
        val m = store.read(job.modelId) ?: throw JobFailure("The model is no longer there.")
        if (m.task.runtime != AiRuntime.MEDIAPIPE && job.accelerator != Accelerator.CPU) throw JobFailure("Speech models run on the CPU only: sherpa-onnx can't report when a faster path falls back to the CPU.")
        if (m.accelerator == job.accelerator) return AiEvent.Finished(job.id, "${m.name} already runs on the ${job.accelerator.label}.", m.id)
        ctx.progress(null, "Loading ${m.name} on the ${job.accelerator.label}…")
        val previous = m.accelerator
        store.update(m.id) { it.copy(accelerator = job.accelerator) }
        val check = try {
            host.testLoad(store.read(m.id)!!, 1)
        } catch (e: Exception) {
            host.unload(m.id)
            store.update(m.id) { it.copy(accelerator = previous) }
            throw JobFailure("${e.message} ${m.name} stays on the ${previous.label}.")
        }
        return AiEvent.Finished(job.id, "${m.name} now runs on the ${job.accelerator.label}. ${check.message}", m.id)
    }

    private companion object {
        const val TAG = "VisionJobs"
        const val MAX_SIDE = 4096
        /** Less than this share of the picture kept means the model found nothing to cut out. */
        const val MIN_SUBJECT = 0.005
    }
}
