package com.vedit.ai.runtime

import android.content.ContentResolver
import android.net.Uri
import com.vedit.ai.speech.LoadedModel
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiAudioInput
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.CaptionLanguages
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.RecognizedSegment
import com.vedit.core.model.ai.SourceSpan
import com.vedit.core.model.ai.SpeechAudio
import com.vedit.core.model.ai.SpeechFound
import com.vedit.core.model.ai.SpeechText
import com.vedit.core.model.ai.Transcript
import com.vedit.core.project.ai.ModelJobCancelled
import com.vedit.core.project.ai.ModelStore
import com.vedit.engine.audio.decode.AudioClipReader
import com.vedit.engine.audio.record.WavWriter
import java.io.File

/**
 * The speech jobs (AI-03, AI-04, AI-08, AI-10), run on the AI engine's worker thread. Sound is decoded by the same
 * reader the mixer uses (48 kHz stereo float, streamed) and brought to what the model takes ([SpeechAudio]); results
 * are written to the file the app named, through a temporary file renamed at the end, so the app never reads half.
 */
class SpeechJobs(private val resolver: ContentResolver, private val store: ModelStore, private val host: ModelHost) {

    fun run(job: AiJob, ctx: JobContext): AiEvent.Finished = when (job) {
        is AiJob.FindSpeech -> findSpeech(job, ctx)
        is AiJob.Transcribe -> transcribe(job, ctx)
        is AiJob.Speak -> speak(job, ctx)
        is AiJob.Denoise -> denoise(job, ctx)
        else -> throw IllegalArgumentException("Not a speech job")
    }

    private fun model(id: String, task: AiTask): AiModelManifest {
        val m = store.read(id) ?: throw JobFailure("The ${task.label.lowercase()} model is no longer there. Pick another in AI Studio.")
        if (m.task != task) throw JobFailure("\"${m.name}\" is not a ${task.label.lowercase()} model.")
        return m
    }

    private inline fun <reified T : LoadedModel> loaded(m: AiModelManifest, threads: Int, ctx: JobContext): T {
        ctx.progress(null, "Loading ${m.name}…")
        return host.get(m, threads) as? T ?: throw JobFailure("\"${m.name}\" is not the kind of model this needs.")
    }

    private fun findSpeech(job: AiJob.FindSpeech, ctx: JobContext): AiEvent.Finished {
        val vad = loaded<LoadedModel.VoiceActivity>(model(job.vadModelId, AiTask.VOICE_ACTIVITY), 1, ctx)
        val spans = speechIn(job.input, vad, ctx, "Finding speech").map { SourceSpan(it.startUs, it.endUs) }
        writeResult(job.resultPath, AiWire.json.encodeToString(SpeechFound.serializer(), SpeechFound(spans, job.input.startUs, job.input.endUs)))
        return AiEvent.Finished(job.id, "Found ${spans.size} stretches of speech.", job.vadModelId, job.resultPath)
    }

    private fun transcribe(job: AiJob.Transcribe, ctx: JobContext): AiEvent.Finished {
        val asrModel = model(job.asrModelId, AiTask.SPEECH_TO_TEXT)
        val vad = loaded<LoadedModel.VoiceActivity>(model(job.vadModelId, AiTask.VOICE_ACTIVITY), 1, ctx)
        val pieces = speechIn(job.input, vad, ctx, "Finding speech", share = 0.3f)
        val asr = loaded<LoadedModel.Recognizer>(asrModel, job.threads, ctx)
        // A multilingual Whisper guesses the language of every piece on its own, and on a short or sung piece it
        // often guesses wrong (Korean or Japanese for one Tagalog line), writing nonsense. So every piece uses the
        // language the owner chose, or (Auto) the one heard in the longest piece, which is heard first.
        val lockLanguage = CaptionLanguages.multilingualWhisper(asrModel)
        var language: String? = job.language?.trim()?.takeIf { lockLanguage && it.isNotEmpty() }
        val order = if (lockLanguage && language == null) pieces.indices.sortedByDescending { pieces[it].samples.size } else pieces.indices.toList()
        val found = arrayOfNulls<RecognizedSegment>(pieces.size)
        order.forEachIndexed { done, i ->
            if (ctx.cancelled) throw ModelJobCancelled()
            ctx.progress(0.3f + 0.7f * done / pieces.size, "Recognising speech ${done + 1} of ${pieces.size}")
            val p = pieces[i]
            val stream = asr.recognizer.createStream()
            try {
                language?.let { stream.setOption("language", it) }
                stream.acceptWaveform(p.samples, SPEECH_RATE)
                asr.recognizer.decode(stream)
                val r = asr.recognizer.getResult(stream)
                if (lockLanguage && language == null && r.lang.isNotBlank()) {
                    language = r.lang.trim()
                    VLog.i(TAG, "Captions in \"$language\", heard in the longest piece (${p.samples.size / SPEECH_RATE} s)")
                }
                val raw = r.text.trim()
                val text = SpeechText.cleanRecognized(raw)
                if (text.isNotEmpty()) {
                    // Measured word times belong to the raw words; when tags or loops were removed, estimate instead.
                    val words = if (text == raw.split(Regex("\\s+")).joinToString(" ")) SpeechText.words(r.tokens.toList(), r.timestamps.toList(), p.startUs, p.endUs) else emptyList()
                    found[i] = RecognizedSegment(p.startUs, p.endUs, text, words)
                }
            } finally {
                stream.release()
            }
        }
        val segments = found.filterNotNull()
        writeResult(job.resultPath, AiWire.json.encodeToString(Transcript.serializer(), Transcript(segments, asrModel.name)))
        val words = segments.sumOf { s -> s.text.split(Regex("\\s+")).size }
        return AiEvent.Finished(job.id, "Heard ${segments.size} stretches of speech, about $words words.", asrModel.id, job.resultPath)
    }

    /** A stretch of speech and its 16 kHz samples. */
    private class Piece(val startUs: Long, val endUs: Long, val samples: FloatArray)

    /** The stretches of speech in [input], found by [vad] on 16 kHz mono sound; progress fills [share] of the bar. */
    private fun speechIn(input: AiAudioInput, vad: LoadedModel.VoiceActivity, ctx: JobContext, what: String, share: Float = 1f): List<Piece> {
        val out = ArrayList<Piece>()
        val window = vad.config.sileroVadModelConfig.windowSize.takeIf { vad.manifest.architecture == "silero" } ?: vad.config.tenVadModelConfig.windowSize
        val v = vad.vad
        v.reset()
        val pending = FloatArray(window)
        var filled = 0
        fun drain() {
            while (!v.empty()) {
                val s = v.front()
                val startUs = input.startUs + s.start * 1_000_000L / SPEECH_RATE
                out += Piece(startUs, startUs + s.samples.size * 1_000_000L / SPEECH_RATE, s.samples)
                v.pop()
            }
        }
        decode(input, 3, ctx, what, share) { mono ->
            var i = 0
            while (i < mono.size) {
                val n = minOf(window - filled, mono.size - i)
                System.arraycopy(mono, i, pending, filled, n)
                filled += n; i += n
                if (filled == window) { v.acceptWaveform(pending.copyOf()); filled = 0; drain() }
            }
        }
        v.flush()
        drain()
        return out
    }

    /**
     * Streams [input]'s sound, as mono at 48 kHz / [factor], to [sink] in pieces of about a second. Progress fills
     * [share] of the bar; Cancel is checked between pieces.
     */
    private fun decode(input: AiAudioInput, factor: Int, ctx: JobContext, what: String, share: Float, sink: (FloatArray) -> Unit) {
        val total = ((input.endUs - input.startUs).coerceAtLeast(0) * 48_000L / 1_000_000L)
        if (total <= 0) throw JobFailure("The clip has no sound to work on.")
        val conv = SpeechAudio(factor)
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
                sink(conv.push(buf, n))
                done += n
                ctx.progress(share * done / total, "$what in ${input.name}")
            }
        }
    }

    private fun speak(job: AiJob.Speak, ctx: JobContext): AiEvent.Finished {
        val text = job.text.trim()
        if (text.isEmpty()) throw JobFailure("Type the words to read aloud first.")
        val m = model(job.modelId, AiTask.TEXT_TO_SPEECH)
        val tts = loaded<LoadedModel.Speech>(m, job.threads, ctx).tts
        val speakers = tts.numSpeakers()
        if (speakers > 0 && job.speaker !in 0 until speakers) throw JobFailure("\"${m.name}\" has voices 1 to $speakers.")
        ctx.progress(null, "Reading aloud with ${m.name}…")
        val audio = tts.generateWithCallback(text, job.speaker.coerceAtLeast(0), job.speed.coerceIn(0.5f, 2f)) { _ -> if (ctx.cancelled) 0 else 1 }
        if (ctx.cancelled) throw ModelJobCancelled()
        if (audio.samples.isEmpty()) throw JobFailure("\"${m.name}\" made no sound for this text. It may not cover this language or these characters.")
        writeWav(File(job.outPath), audio.samples, audio.sampleRate)
        val sec = audio.samples.size.toDouble() / audio.sampleRate
        return AiEvent.Finished(job.id, "Made ${"%.1f".format(sec)} s of speech with ${m.name}.", m.id, job.outPath)
    }

    private fun denoise(job: AiJob.Denoise, ctx: JobContext): AiEvent.Finished {
        val m = model(job.modelId, AiTask.SPEECH_ENHANCEMENT)
        val d = loaded<LoadedModel.Denoiser>(m, job.threads, ctx).denoiser
        val rate = d.sampleRate
        val factor = when (rate) { 16_000 -> 3; 48_000 -> 1; else -> throw JobFailure("\"${m.name}\" works at $rate Hz; only 16 kHz and 48 kHz noise reduction models are supported.") }
        val out = File(job.outPath)
        val tmp = File(out.parentFile, ".${out.name}.part")
        tmp.parentFile?.mkdirs()
        val chunk = rate * CHUNK_SECONDS
        val overlap = rate / 4
        var pending = FloatArray(0)
        var tail: FloatArray? = null
        var written = 0L
        try {
            WavWriter(tmp, rate, 1).use { w ->
                fun emit(cleaned: FloatArray, keep: Int) {
                    // Cross-fade the overlap with the previous piece's tail, so piece borders don't click.
                    tail?.let { t ->
                        val n = minOf(t.size, cleaned.size)
                        for (i in 0 until n) { val a = i.toFloat() / n; cleaned[i] = t[i] * (1 - a) + cleaned[i] * a }
                    }
                    val body = cleaned.copyOf(keep)
                    w.write(toShorts(body), body.size); written += body.size
                    tail = cleaned.copyOfRange(keep, cleaned.size).takeIf { it.isNotEmpty() }
                }
                decode(job.input, factor, ctx, "Reducing noise", 1f) { mono ->
                    pending += mono
                    while (pending.size >= chunk + overlap) {
                        val piece = pending.copyOf(chunk + overlap)
                        emit(d.run(piece, rate).samples.fit(piece.size), chunk)
                        pending = pending.copyOfRange(chunk, pending.size)
                    }
                }
                if (pending.isNotEmpty()) {
                    val cleaned = d.run(pending, rate).samples.fit(pending.size)
                    emit(cleaned, cleaned.size)
                }
            }
            if (written == 0L) throw JobFailure("The clip has no sound to work on.")
            if (!tmp.renameTo(out)) throw JobFailure("The cleaned sound could not be saved.")
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
        VLog.i(TAG, "Denoised ${job.input.name}: $written samples at $rate Hz")
        return AiEvent.Finished(job.id, "Made a copy of the sound with the noise reduced by ${m.name}.", m.id, job.outPath)
    }

    private fun writeWav(out: File, samples: FloatArray, rate: Int) {
        val tmp = File(out.parentFile, ".${out.name}.part")
        tmp.parentFile?.mkdirs()
        try {
            WavWriter(tmp, rate, 1).use { it.write(toShorts(samples), samples.size) }
            if (!tmp.renameTo(out)) throw JobFailure("The speech could not be saved.")
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }

    private fun writeResult(path: String, json: String) {
        val out = File(path)
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, ".${out.name}.part")
        tmp.writeText(json)
        if (!tmp.renameTo(out)) { tmp.delete(); throw JobFailure("The result could not be saved.") }
    }

    private companion object {
        const val TAG = "SpeechJobs"
        const val SPEECH_RATE = 16_000
        const val CHUNK_SECONDS = 10

        fun toShorts(f: FloatArray) = ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }

        /** The model's output trimmed or padded to [n] samples (some models round to their frame size). */
        fun FloatArray.fit(n: Int): FloatArray = if (size == n) this else copyOf(n)
    }
}
