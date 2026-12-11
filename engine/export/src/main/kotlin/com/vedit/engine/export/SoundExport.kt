package com.vedit.engine.export

import android.content.ContentResolver
import com.vedit.core.model.ExportFormat
import com.vedit.core.model.VLog
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.audio.TimelineMixer
import com.vedit.engine.audio.mix.AudioTime
import com.vedit.engine.audio.mix.SincResampler
import com.vedit.engine.audio.record.WavWriter
import com.vedit.engine.export.plan.Eta
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/**
 * Exports the sound alone (EXP-13): the exported range of the same mix the video export uses ([TimelineMixer] with
 * the high-quality [SincResampler], every effect and the loudness gain), as AAC in an M4A file or as 16-bit PCM in
 * a WAV file, 48 kHz stereo. WAV gets the same one-LSB triangular dither as the AAC encoder's input. A clip that
 * can't be heard fails the export with its reason.
 */
internal class SoundExport(
    private val resolver: ContentResolver,
    private val job: ExportJob,
    private val output: File,
    private val isCancelled: () -> Boolean,
    private val onProgress: (ExportProgress) -> Unit,
) {
    fun run(sound: AudioSnapshot) {
        val plan = job.plan
        val startSample = AudioTime.sampleAt(plan.startUs)
        val total = AudioTime.sampleAt(plan.durationUs)
        val mixer = TimelineMixer(resolver, ::SincResampler)
        val out: Writer = if (plan.format == ExportFormat.WAV) Wav(output) else M4a(output)
        try {
            val mix = FloatArray(AudioEncoder.MAX_FRAMES * 2)
            val began = System.nanoTime()
            var lastReport = 0L
            var next = 0L
            while (next < total) {
                if (isCancelled()) throw CancellationException("Export cancelled")
                val frames = minOf(AudioEncoder.MAX_FRAMES.toLong(), total - next).toInt()
                java.util.Arrays.fill(mix, 0, frames * 2, 0f)
                val failures = mixer.mix(sound, startSample + next, frames, mix)
                failures.firstOrNull()?.let { f -> throw ExportFailure("The sound of \"${f.displayName}\" can't be exported: ${f.reason.trim()}") }
                out.write(mix, frames, next)
                next += frames
                val activeMs = (System.nanoTime() - began) / 1_000_000
                if (activeMs - lastReport >= PROGRESS_EVERY_MS || next >= total) {
                    lastReport = activeMs
                    val fraction = next.toDouble() / total
                    onProgress(ExportProgress(fraction, Eta.remainingMs(activeMs, fraction), false))
                }
            }
            if (isCancelled()) throw CancellationException("Export cancelled")
            out.finish(total)
            VLog.i(TAG, "Exported $total samples of sound to ${output.name} (${output.length()} bytes)")
        } finally {
            runCatching { mixer.close() }
            out.close()
        }
    }

    private interface Writer : AutoCloseable {
        fun write(mix: FloatArray, frames: Int, firstSample: Long)
        fun finish(endSample: Long)
        override fun close()
    }

    /** AAC in an MP4 container with no video track (.m4a). */
    private class M4a(file: File) : Writer {
        private val sink = MuxerSink(file, hasVideo = false, hasAudio = true)
        private val encoder = try { AudioEncoder(sink) } catch (e: Exception) { sink.close(); throw e }
        override fun write(mix: FloatArray, frames: Int, firstSample: Long) = encoder.encode(mix, frames, firstSample)
        override fun finish(endSample: Long) {
            encoder.finish(endSample)
            sink.finish()
        }
        override fun close() {
            encoder.close()
            sink.close()
        }
    }

    /** 16-bit PCM WAV, 48 kHz stereo. */
    private class Wav(private val file: File) : Writer {
        private val writer = WavWriter(file, 48_000, 2)
        private val random = Random(1)
        private var shorts = ShortArray(0)
        override fun write(mix: FloatArray, frames: Int, firstSample: Long) {
            if (writer.frames + frames > WavWriter.MAX_DATA_BYTES / 4) {
                throw ExportFailure("The sound is too long for a WAV file (at most 4 GB, about 6 hours at 48 kHz stereo). Export it as M4A instead.")
            }
            val n = frames * 2
            if (shorts.size < n) shorts = ShortArray(n)
            for (i in 0 until n) shorts[i] = dither(mix[i], random)
            try {
                writer.write(shorts, n)
            } catch (e: java.io.IOException) {
                throw ExportFailure("The WAV file could not be written: ${e.message ?: e.javaClass.simpleName}", e)
            }
        }
        override fun finish(endSample: Long) = writer.sync()
        override fun close() { runCatching { writer.close() } }
    }

    companion object {
        private const val TAG = "SoundExport"
        private const val PROGRESS_EVERY_MS = 250L

        /** One float sample to 16 bits with triangular dither of one LSB, clipped at ±1 (as [AudioEncoder.encode]). */
        fun dither(v: Float, random: Random): Short {
            val d = random.nextFloat() - random.nextFloat()
            return Math.round(v.coerceIn(-1f, 1f) * 32767f + d).coerceIn(-32768, 32767).toShort()
        }
    }
}
