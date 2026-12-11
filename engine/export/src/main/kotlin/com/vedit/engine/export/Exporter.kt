package com.vedit.engine.export

import com.vedit.engine.render.text.TextRenderer
import android.content.ContentResolver
import android.os.Handler
import android.os.HandlerThread
import com.vedit.core.model.FrameMath
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.TimeFormat
import com.vedit.core.model.VLog
import com.vedit.core.model.perf.ThermalPolicy
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.audio.TimelineMixer
import com.vedit.engine.audio.mix.AudioTime
import com.vedit.engine.audio.mix.LoudnessScan
import com.vedit.core.model.audio.LoudnessTarget
import com.vedit.core.model.audio.MasterSound
import com.vedit.engine.audio.mix.SincResampler
import com.vedit.engine.export.plan.Eta
import com.vedit.engine.export.plan.ExportPlan
import com.vedit.engine.export.plan.FrameRateConversion
import com.vedit.engine.export.plan.ThermalGate
import com.vedit.engine.render.Compositor
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.RenderTarget
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.EffectMemory
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Everything one export needs, fixed when it starts: later edits don't change a running export. */
data class ExportJob(
    val projectId: String,
    val projectName: String,
    val timeline: Timeline,
    val settings: ProjectSettings,
    val render: RenderProject,
    val audio: AudioSnapshot,
    val plan: ExportPlan,
    val encoderName: String,
    val budget: DecodeBudget,
    /** Export loudness (AUD-10): the whole mix is measured first, then one gain brings it to the target. */
    val loudness: LoudnessTarget = LoudnessTarget.OFF,
    /** Graphics memory effects may use, from physical RAM ([EffectMemory.measure]). */
    val effectMemoryBytes: Long = EffectMemory.FALLBACK_BYTES,
)

/** Where an export is, for the progress UI and the notification. */
data class ExportProgress(
    val fraction: Double,
    val remainingMs: Long?,
    val thermalPaused: Boolean,
    val measuring: Boolean = false,
    /** Running slower because the phone is warm (DEV-06, [ThermalPolicy]). */
    val slowed: Boolean = false,
)

/**
 * Makes the MP4 (EXP-01..EXP-04): each frame n at `FrameMath.timeOf(n)` is drawn by the preview's own
 * [Compositor.renderFrame] at full scale into the H.264 encoder's input surface, with that time as its
 * presentation time (constant frame rate); between frames, the preview's mixer renders the sound up to
 * the next frame into the AAC encoder, through the high-quality [SincResampler]. Any clip that can't be
 * drawn or heard fails the export with its reason: nothing is ever left out silently. On failure or
 * cancel, [output] is deleted. Runs on the calling thread, which must be free to own a GL context.
 */
class Exporter(
    private val resolver: ContentResolver,
    /** The app's text renderer ([TextRenderer.get]), shared with the preview so text matches (TXT-12). */
    private val text: TextRenderer,
    private val job: ExportJob,
    private val output: File,
    private val isCancelled: () -> Boolean,
    /** PowerManager's current thermal status. */
    private val thermalStatus: () -> Int,
    private val onProgress: (ExportProgress) -> Unit,
) {
    /** The mix's integrated loudness before the master gain (LUFS), once the loudness pass has measured it. */
    @Volatile var measuredLufs: Double? = null
        private set

    /** Writes [output]; throws [ExportFailure] with the reason, or [CancellationException]. */
    fun run() {
        output.delete()
        output.parentFile?.mkdirs()
        var ok = false
        try {
            if (job.plan.format.audioOnly) SoundExport(resolver, job, output, isCancelled, onProgress).run(loudnessPass()) else encode()
            ok = true
        } catch (e: ExportFailure) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VLog.e(TAG, "Export failed", e)
            throw ExportFailure("The export failed: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            if (!ok) output.delete()
        }
    }

    private fun encode() {
        val plan = job.plan
        val fm = FrameMath(plan.frameRate)
        val timelineFm = FrameMath(plan.timelineRate)
        val callbackThread = HandlerThread("VeditExportFrames").apply { start() }
        val sink = MuxerSink(output)
        val startSample = AudioTime.sampleAt(plan.startUs)
        var video: VideoEncoder? = null
        var audio: AudioEncoder? = null
        var egl: EglCore? = null
        var compositor: Compositor? = null
        var window: android.opengl.EGLSurface? = null
        val mixer = TimelineMixer(resolver, ::SincResampler)
        try {
            val sound = loudnessPass()
            video = VideoEncoder(job.encoderName, plan.resolution, plan.frameRate, plan.videoBitrate, sink, videoCodec = plan.codec)
            audio = AudioEncoder(sink)
            val e = EglCore().also { egl = it }
            val w = e.createWindowSurface(video.inputSurface).also { window = it }
            val target = object : RenderTarget {
                override val width = plan.resolution.width
                override val height = plan.resolution.height
                override fun makeCurrent() = e.makeCurrent(w)
            }
            val c = Compositor(e, resolver, Handler(callbackThread.looper), job.budget, text, job.effectMemoryBytes).also { compositor = it }
            c.project = job.render

            val totalSamples = AudioTime.sampleAt(plan.durationUs)
            var nextSample = 0L
            val mix = FloatArray(AudioEncoder.MAX_FRAMES * 2)
            var activeMs = 0L
            var last = System.nanoTime()
            var paused = false
            var lastReport = 0L
            var slowed = false
            for (n in 0 until plan.frameCount) {
                if (isCancelled()) throw CancellationException("Export cancelled")
                val frameStart = System.nanoTime()
                paused = waitWhileHot(paused, fm.timeOf(n)) { p -> onProgress(ExportProgress(n.toDouble() / plan.frameCount, null, p)) }
                if (paused) last = System.nanoTime()
                paused = false

                // Output frame n at its own time shows the nearest timeline frame (EXP-07; same rate: the same frame).
                val timeUs = fm.timeOf(n)
                val report = c.renderFrame(job.timeline, FrameRateConversion.timelineTimeFor(n, fm, timelineFm, plan.lastTimelineFrame, plan.startFrame), target, 1f)
                report.problems.firstOrNull()?.let { p ->
                    throw ExportFailure("At ${TimeFormat.clock(timeUs, plan.durationUs, fm, frames = true)}, \"${p.mediaName}\" can't be drawn: ${p.reason.trim()}")
                }
                e.setPresentationTime(w, timeUs * 1_000)
                if (!e.swap(w)) throw ExportFailure("Frame ${n + 1} could not be handed to the video encoder.")
                video.drain(untilEnd = false)

                // Sound up to the start of the next frame (the end, after the last one).
                val until = if (n + 1 == plan.frameCount) totalSamples else minOf(totalSamples, AudioTime.sampleAt(fm.timeOf(n + 1)))
                while (nextSample < until) {
                    val frames = minOf(AudioEncoder.MAX_FRAMES.toLong(), until - nextSample).toInt()
                    java.util.Arrays.fill(mix, 0, frames * 2, 0f)
                    val failures = mixer.mix(sound, startSample + nextSample, frames, mix)
                    failures.firstOrNull()?.let { f -> throw ExportFailure("The sound of \"${f.displayName}\" can't be exported: ${f.reason.trim()}") }
                    audio.encode(mix, frames, nextSample)
                    nextSample += frames
                }

                // Warm phone (DEV-06): rest a share of this frame's working time, so the export runs slower and cooler.
                val rest = ThermalPolicy.restNanos(ThermalPolicy.heat(thermalStatus(), null), System.nanoTime() - frameStart)
                slowed = rest > 0
                if (rest > 0) Thread.sleep(rest / 1_000_000, (rest % 1_000_000).toInt())
                val now = System.nanoTime()
                activeMs += (now - last) / 1_000_000
                last = now
                if (activeMs - lastReport >= PROGRESS_EVERY_MS || n + 1 == plan.frameCount) {
                    lastReport = activeMs
                    val fraction = (n + 1).toDouble() / plan.frameCount
                    onProgress(ExportProgress(fraction, Eta.remainingMs(activeMs, fraction), false, slowed = slowed))
                }
            }
            if (isCancelled()) throw CancellationException("Export cancelled")
            video.finish(fm.timeOf(plan.frameCount))
            audio.finish(totalSamples)
            sink.finish()
            VLog.i(TAG, "Exported ${plan.frameCount} frames, ${totalSamples} samples to ${output.name} (${output.length()} bytes)")
        } finally {
            runCatching { mixer.close() }
            runCatching { compositor?.release() }
            egl?.let { e -> window?.let { w -> runCatching { e.makeDefaultCurrent(); e.releaseSurface(w) } }; runCatching { e.release() } }
            video?.close()
            audio?.close()
            sink.close()
            callbackThread.quitSafely()
        }
    }

    /**
     * Export loudness (AUD-10): with a target, the exported range of the mix is measured first (BS.1770, through the same mixer with
     * every effect, before the master gain and the limiter), and one gain (target − measured, at most ±30 dB) goes
     * on the master, followed by the limiter. Returns the sound to encode. A silent mix gets no gain.
     */
    private fun loudnessPass(): AudioSnapshot {
        val target = job.loudness.lufs ?: return job.audio
        val from = AudioTime.sampleAt(job.plan.startUs)
        val total = AudioTime.sampleAt(job.plan.durationUs)
        val lufs = try {
            LoudnessScan.measure(
                TimelineMixer.opener(resolver, ::SincResampler), job.audio.timeline, job.audio.media, job.audio.unavailable, from, from + total,
                progress = { onProgress(ExportProgress(it, null, false, measuring = true)) },
                cancelled = isCancelled,
            )
        } catch (e: java.io.IOException) {
            throw ExportFailure(e.message ?: "The sound could not be measured.", e)
        }
        if (!lufs.isFinite()) {
            VLog.i(TAG, "Loudness: the mix is silent; no gain")
            return job.audio
        }
        measuredLufs = lufs
        val gain = MasterSound(job.loudness, lufs).gainDb
        VLog.i(TAG, "Loudness: measured %.2f LUFS, target %.0f LUFS, master gain %+.2f dB".format(lufs, target, gain))
        return job.audio.copy(masterGainDb = gain)
    }

    /** Pauses while the phone is too hot (ThermalGate); returns whether it paused at all. */
    private fun waitWhileHot(wasPaused: Boolean, atUs: Long, report: (Boolean) -> Unit): Boolean {
        var paused = ThermalGate.paused(thermalStatus(), wasPaused)
        if (!paused) return wasPaused
        VLog.w(TAG, "Export paused for heat at $atUs µs")
        while (paused) {
            report(true)
            if (isCancelled()) throw CancellationException("Export cancelled")
            Thread.sleep(THERMAL_POLL_MS)
            paused = ThermalGate.paused(thermalStatus(), true)
        }
        VLog.i(TAG, "Export resumed after cooling")
        return true
    }

    private companion object {
        const val TAG = "Exporter"
        const val PROGRESS_EVERY_MS = 250L
        const val THERMAL_POLL_MS = 2_000L
    }
}
