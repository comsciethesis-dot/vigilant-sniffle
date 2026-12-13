package com.vedit.ai.runtime

import android.content.ContentResolver
import android.net.Uri
import com.vedit.core.model.Formatting
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.CaptionLanguages
import com.vedit.core.model.ai.ReversedVideo
import com.vedit.core.model.ai.ScenesFound
import java.io.File
import com.vedit.core.project.ai.ModelImport
import com.vedit.core.project.ai.ModelImportException
import com.vedit.core.project.ai.ModelStore

/** What a running job can use: progress reports and its Cancel flag. */
interface JobContext {
    val cancelled: Boolean
    fun progress(fraction: Float?, text: String)
}

/** A job failed for a reason the owner can read in [message]. */
class JobFailure(message: String) : Exception(message)

/**
 * The model manager's jobs (AI-01, AI-02): import (then a test load), test load, verify, rename and remove. Each
 * returns the [AiEvent.Finished] to report, or throws [JobFailure], [ModelImportException] or
 * [com.vedit.core.project.ai.ModelJobCancelled].
 */
class ModelJobs(private val resolver: ContentResolver, private val store: ModelStore, private val host: ModelHost) {
    private val speech = SpeechJobs(resolver, store, host)
    private val vision = VisionJobs(resolver, store, host)
    private val sound = SoundJobs(resolver)
    private val motion = MotionJobs(resolver)
    private val analysis = AnalysisJobs(resolver)

    fun run(job: AiJob, ctx: JobContext): AiEvent.Finished = when (job) {
        is AiJob.ImportModel -> import(job, ctx)
        is AiJob.TestLoad -> {
            val m = store.read(job.modelId) ?: throw JobFailure("The model is no longer there.")
            ctx.progress(null, "Loading ${m.name}…")
            val check = testLoad(m.id, job.threads)
            AiEvent.Finished(job.id, "${m.name}: ${check}", m.id)
        }
        is AiJob.Verify -> {
            val m = store.read(job.modelId) ?: throw JobFailure("The model is no longer there.")
            val problems = store.verify(m, { ctx.cancelled }) { f -> ctx.progress(f, "Checking ${m.name}'s files") }
            if (problems.isNotEmpty()) throw JobFailure("${m.name}: ${problems.joinToString("; ")}. Remove the model and import it again.")
            AiEvent.Finished(job.id, "${m.name}: all ${m.files.size} files match the checksums recorded when it was imported.", m.id)
        }
        is AiJob.Rename -> {
            val name = job.name.trim().take(80)
            if (name.isEmpty()) throw JobFailure("A model needs a name.")
            store.update(job.modelId) { it.copy(name = name) } ?: throw JobFailure("The model is no longer there.")
            AiEvent.Finished(job.id, "Renamed to \"$name\".", job.modelId)
        }
        is AiJob.Remove -> {
            val m = store.read(job.modelId)
            host.unload(job.modelId)
            if (!store.remove(job.modelId)) throw JobFailure("The model is no longer there.")
            AiEvent.Finished(job.id, "Removed \"${m?.name ?: "the model"}\" and freed ${Formatting.bytes(m?.sizeBytes ?: 0)}.", job.modelId)
        }
        is AiJob.FindSpeech, is AiJob.Transcribe, is AiJob.Speak, is AiJob.Denoise -> {
            // A model in use is never unloaded on memory pressure.
            host.busy = true
            try { speech.run(job, ctx) } finally { host.busy = false }
        }
        is AiJob.ReverseVideo -> reverse(job, ctx)
        is AiJob.FindScenes -> scenes(job, ctx)
        is AiJob.AnalyseShake -> motion.analyseShake(job, ctx)
        is AiJob.TrackSpot -> motion.trackSpot(job, ctx)
        is AiJob.FindHighlights -> analysis.findHighlights(job, ctx)
        is AiJob.SampleColors -> analysis.sampleColors(job, ctx)
        is AiJob.FindBeats -> sound.findBeats(job, ctx)
        is AiJob.AlignSound -> sound.align(job, ctx)
        is AiJob.RemoveBackground, is AiJob.RemoveVideoBackground, is AiJob.Detect, is AiJob.SetAccelerator, is AiJob.FindSubject, is AiJob.TrackPose -> {
            host.busy = true
            try { vision.run(job, ctx) } finally { host.busy = false }
        }
    }

    /** VID-15: [VideoReverse], then its [ReversedVideo] next to it (temp file + rename). Needs no model. */
    /** VID-13: [SceneScan], its [ScenesFound] written via temp file + rename. Needs no model. */
    private fun scenes(job: AiJob.FindScenes, ctx: JobContext): AiEvent.Finished {
        val found = SceneScan(resolver, job.input, job.fromUs, job.untilUs, { ctx.cancelled }) { f, t -> ctx.progress(f, t) }.run()
        val res = File(job.resultPath)
        res.parentFile?.mkdirs()
        val tmp = File(res.parentFile, ".${res.name}.part")
        tmp.writeText(AiWire.json.encodeToString(ScenesFound.serializer(), found))
        if (!tmp.renameTo(res)) { tmp.delete(); throw JobFailure("The result could not be saved.") }
        val text = if (found.cutsUs.isEmpty()) "No scene changes in ${found.frames} frames." else "Found ${found.cutsUs.size} scene changes in ${found.frames} frames."
        return AiEvent.Finished(job.id, text, null, job.resultPath)
    }

    private fun reverse(job: AiJob.ReverseVideo, ctx: JobContext): AiEvent.Finished {
        val out = File(job.outPath)
        val result = VideoReverse(resolver, job.input, out, job.fromUs, job.untilUs, { ctx.cancelled }) { f, t -> ctx.progress(f, t) }.run()
        val res = File(job.resultPath)
        res.parentFile?.mkdirs()
        val tmp = File(res.parentFile, ".${res.name}.part")
        tmp.writeText(AiWire.json.encodeToString(ReversedVideo.serializer(), result))
        if (!tmp.renameTo(res)) { tmp.delete(); out.delete(); throw JobFailure("The result could not be saved.") }
        val sound = when {
            result.hasSound -> " with its sound"
            result.soundProblem != null -> "; ${result.soundProblem}"
            else -> ""
        }
        return AiEvent.Finished(job.id, "Reversed ${result.frames} frames$sound.", null, job.outPath)
    }

    private fun import(job: AiJob.ImportModel, ctx: JobContext): AiEvent.Finished {
        val sources = job.sources.map { s ->
            ModelImport.Source(s.name, s.bytes) {
                resolver.openInputStream(Uri.parse(s.uri)) ?: throw ModelImportException("\"${s.name}\" can't be read. Pick it again.")
            }
        }
        val result = ModelImport(store).run(sources, job.precision, { ctx.cancelled }) { f, text -> ctx.progress(f.takeIf { it >= 0f }, text) }
        val m = result.manifest
        ctx.progress(null, "Checking that ${m.name} loads…")
        val check = try {
            testLoad(m.id, job.threads)
        } catch (e: Exception) {
            // A model that can't be loaded is of no use: it is not kept.
            host.unload(m.id)
            store.remove(m.id)
            throw JobFailure("\"${m.name}\" can't be used: ${e.message}. It was not kept.")
        }
        val left = if (result.leftOut > 0) " ${result.leftOut} other files in the import (test recordings, other precisions, notes) were left out." else ""
        VLog.i(TAG, "Imported ${m.name} (${m.task}, ${m.architecture}, ${m.files.size} files, ${m.sizeBytes} bytes)")
        return AiEvent.Finished(
            job.id,
            "Imported \"${m.name}\" for ${m.task.label.lowercase()}: ${m.files.size} files, ${Formatting.bytes(m.sizeBytes)}. $check$left${CaptionLanguages.sizeNote(m)?.let { " $it" }.orEmpty()}",
            m.id,
        )
    }

    private fun testLoad(id: String, threads: Int): String {
        val m = store.read(id) ?: throw JobFailure("The model is no longer there.")
        host.busy = true
        try {
            val check = host.testLoad(m, threads)
            return check.message
        } finally {
            host.busy = false
        }
    }

    private companion object {
        const val TAG = "ModelJobs"
    }
}
