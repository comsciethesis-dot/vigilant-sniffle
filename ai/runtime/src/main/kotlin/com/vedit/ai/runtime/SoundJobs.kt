package com.vedit.ai.runtime

import android.content.ContentResolver
import android.net.Uri
import com.vedit.core.model.ai.AiAudioInput
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.BeatTracker
import com.vedit.core.model.ai.BeatsFound
import com.vedit.core.model.ai.OnsetEnvelope
import com.vedit.core.model.ai.SoundAlign
import com.vedit.core.model.ai.SoundLineUp
import com.vedit.core.model.ai.SpeechAudio
import com.vedit.core.project.ai.ModelJobCancelled
import com.vedit.engine.audio.decode.AudioClipReader
import java.io.File
import java.util.Locale

/**
 * Sound analysis without a model (AUD-15 beats, AUD-16 lining up two recordings), run on the AI engine's worker
 * thread like the other long media jobs: the sound is streamed by the mixer's reader, brought to 16 kHz mono and
 * reduced to an [OnsetEnvelope] (100 values a second), so even an hour of sound needs little memory.
 */
class SoundJobs(private val resolver: ContentResolver) {
    fun findBeats(job: AiJob.FindBeats, ctx: JobContext): AiEvent.Finished {
        val env = envelope(job.input, ctx, "Listening to", 0f, 0.95f)
        ctx.progress(0.97f, "Finding the beat")
        val beats = BeatTracker.track(env)
        val found = BeatsFound(beats.timesUs.map { job.input.startUs + it }, beats.bpm)
        writeResult(job.resultPath, AiWire.json.encodeToString(BeatsFound.serializer(), found))
        val text = if (beats.bpm == null || found.beatsUs.isEmpty()) "No steady beat was found in ${job.input.name}."
        else "Found ${found.beatsUs.size} beats, about ${String.format(Locale.ROOT, "%.0f", beats.bpm)} a minute."
        return AiEvent.Finished(job.id, text, null, job.resultPath)
    }

    fun align(job: AiJob.AlignSound, ctx: JobContext): AiEvent.Finished {
        val a = envelope(job.reference, ctx, "Listening to", 0f, 0.45f)
        val b = envelope(job.other, ctx, "Listening to", 0.45f, 0.45f)
        ctx.progress(0.95f, "Comparing the recordings")
        val m = SoundAlign.align(a, b)
        val result = SoundLineUp(job.reference.startUs, job.other.startUs, m?.lagUs, m?.score ?: 0.0, (m?.margin ?: 0.0).coerceAtMost(99.0))
        writeResult(job.resultPath, AiWire.json.encodeToString(SoundLineUp.serializer(), result))
        val text = if (m == null) "No clear match between ${job.other.name} and ${job.reference.name}."
        else "Matched, ${String.format(Locale.ROOT, "%.0f", m.score * 100)}% alike."
        return AiEvent.Finished(job.id, text, null, job.resultPath)
    }

    private fun envelope(input: AiAudioInput, ctx: JobContext, what: String, from: Float, share: Float): FloatArray {
        val total = ((input.endUs - input.startUs).coerceAtLeast(0) * 48_000L / 1_000_000L)
        if (total <= 0) throw JobFailure("\"${input.name}\" has no sound to work on.")
        val conv = SpeechAudio(3)
        val env = OnsetEnvelope()
        val block = 48_000
        val buf = FloatArray(block * 2)
        val temp = FloatArray(block * 2)
        val reader = try {
            AudioClipReader(resolver, Uri.parse(input.uri), input.startUs)
        } catch (e: Exception) {
            throw JobFailure("\"${input.name}\" can't be read: ${e.message}")
        }
        reader.use { r ->
            var done = 0L
            while (done < total) {
                if (ctx.cancelled) throw ModelJobCancelled()
                val n = minOf(block.toLong(), total - done).toInt()
                buf.fill(0f, 0, n * 2)
                r.mixInto(buf, 0, n, temp)
                env.push(conv.push(buf, n))
                done += n
                ctx.progress(from + share * done / total, "$what ${input.name}")
            }
        }
        return env.values()
    }

    private fun writeResult(path: String, json: String) {
        val out = File(path)
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, ".${out.name}.part")
        tmp.writeText(json)
        if (!tmp.renameTo(out)) { tmp.delete(); throw JobFailure("The result could not be saved.") }
    }
}
