package com.vedit.engine.export.proxy

import android.content.ContentResolver
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import com.vedit.core.model.Formatting
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.VLog
import com.vedit.core.model.perf.ThermalPolicy
import com.vedit.core.model.proxy.Proxies
import com.vedit.core.model.proxy.ProxyQuality
import com.vedit.engine.export.EncoderSupport
import com.vedit.engine.export.ExportFailure
import com.vedit.engine.export.MuxerSink
import com.vedit.engine.export.VideoEncoder
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.export.plan.ThermalGate
import com.vedit.engine.render.decode.VideoClipDecoder
import com.vedit.engine.render.decode.VideoFrameBlitter
import com.vedit.engine.render.gl.EglCore
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/**
 * Makes one proxy file (PRV-08): every frame of [item]'s video is decoded in order, drawn smaller with the preview's
 * own video programs (HDR is tone-mapped to SDR the same way), and encoded as H.264 with the same presentation time,
 * a sync frame every [Proxies.KEY_FRAME_INTERVAL_S]. No sound: the preview always plays the original's sound. The
 * file is written as `[output].part` and renamed to [output] only when complete; on failure or cancel nothing is left.
 * Runs on the calling thread, which must be free to own a GL context.
 */
class ProxyMaker(
    private val resolver: ContentResolver,
    private val item: MediaItem,
    private val quality: ProxyQuality,
    private val output: File,
    private val isCancelled: () -> Boolean,
    /** PowerManager's current thermal status (DEV-06). */
    private val thermalStatus: () -> Int,
    /** Why the job must wait now (an export is running), or null to go on. */
    private val waitReason: () -> String? = { null },
    private val onProgress: (fraction: Double, waiting: String?) -> Unit,
) {
    /** Writes [output]; throws [ExportFailure] with the reason, or [CancellationException]. */
    fun run() {
        val m = item.metadata
        val size = Proxies.size(m.width ?: 0, m.height ?: 0, quality)
            ?: throw ExportFailure("\"${item.displayName}\" is not larger than ${quality.label}; it needs no proxy.")
        val fps = m.frameRate?.takeIf { it > 0 } ?: 30.0
        val rate = FrameRate(maxOf(1, fps.roundToInt()), 1)
        val encoder = when (val d = EncoderSupport.choose(size, rate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> throw ExportFailure("No proxy for \"${item.displayName}\": ${d.reason}")
        }
        output.parentFile?.mkdirs()
        // Low storage (DEV-03): refuse before writing anything, with the numbers.
        val needed = Proxies.estimateBytes(size, fps, m.durationUs ?: 0L) + ExportPlanner.RESERVE_BYTES
        val free = output.parentFile?.usableSpace ?: 0L
        if (free < needed) {
            throw ExportFailure("Not enough free space for the proxy of \"${item.displayName}\": it needs about ${Formatting.bytes(needed)} free " +
                "(${Formatting.bytes(ExportPlanner.RESERVE_BYTES)} of it kept free), but only ${Formatting.bytes(free)} is free.")
        }
        val part = File(output.path + PART)
        part.delete()
        var ok = false
        val callbacks = HandlerThread("VeditProxyFrames").apply { start() }
        var egl: EglCore? = null
        var window: android.opengl.EGLSurface? = null
        var decoder: VideoClipDecoder? = null
        var blitter: VideoFrameBlitter? = null
        var video: VideoEncoder? = null
        val sink = MuxerSink(part, hasVideo = true, hasAudio = false)
        try {
            video = VideoEncoder(encoder, size, rate, Proxies.bitrate(size, fps), sink, Proxies.KEY_FRAME_INTERVAL_S)
            val e = EglCore().also { egl = it }
            val w = e.createWindowSurface(video.inputSurface).also { window = it }
            e.makeCurrent(w)
            val d = try {
                VideoClipDecoder(resolver, Uri.parse(item.uri), Handler(callbacks.looper))
            } catch (x: IOException) {
                throw ExportFailure("No proxy for \"${item.displayName}\": ${x.message ?: "it could not be decoded."}", x)
            }.also { decoder = it }
            val b = VideoFrameBlitter(e).also { blitter = it }
            val duration = (m.durationUs ?: 0L).coerceAtLeast(1L)
            var last = -1L
            var frames = 0L
            var paused = false
            while (true) {
                if (isCancelled()) throw CancellationException("Proxy cancelled")
                paused = waitWhileNeeded(paused, last.coerceAtLeast(0) / duration.toDouble())
                val started = System.nanoTime()
                val pts = try { d.nextFrame() } catch (x: IOException) {
                    throw ExportFailure("No proxy for \"${item.displayName}\": ${x.message}", x)
                } ?: break
                // Timestamps must rise for the encoder; a repeated one (rare in damaged files) is skipped.
                if (pts <= last) continue
                b.draw(d, size.width, size.height)
                e.setPresentationTime(w, pts * 1_000)
                if (!e.swap(w)) throw ExportFailure("A proxy frame could not be handed to the encoder.")
                video.drain(untilEnd = false)
                last = pts
                frames++
                if (frames % PROGRESS_EVERY_FRAMES == 0L) onProgress((pts.toDouble() / duration).coerceIn(0.0, 1.0), null)
                val rest = ThermalPolicy.restNanos(ThermalPolicy.heat(thermalStatus(), null), System.nanoTime() - started)
                if (rest > 0) Thread.sleep(rest / 1_000_000, (rest % 1_000_000).toInt())
            }
            if (frames == 0L) throw ExportFailure("No proxy for \"${item.displayName}\": the video has no frames.")
            video.finish(last + (1_000_000 / fps).toLong())
            sink.finish()
            if (!part.renameTo(output)) throw ExportFailure("The proxy of \"${item.displayName}\" could not be saved.")
            ok = true
            onProgress(1.0, null)
            VLog.i(TAG, "Proxy of ${item.displayName}: $frames frames, ${size.label}, ${output.length()} bytes")
        } catch (x: ExportFailure) {
            throw x
        } catch (x: CancellationException) {
            throw x
        } catch (x: Exception) {
            VLog.e(TAG, "Proxy failed", x)
            throw ExportFailure("No proxy for \"${item.displayName}\": ${x.message ?: x.javaClass.simpleName}", x)
        } finally {
            runCatching { decoder?.close() }
            runCatching { blitter?.close() }
            egl?.let { e -> window?.let { w -> runCatching { e.makeDefaultCurrent(); e.releaseSurface(w) } }; runCatching { e.release() } }
            video?.close()
            sink.close()
            callbacks.quitSafely()
            if (!ok) { part.delete(); output.delete() }
        }
    }

    /** Waits while the phone is too hot ([ThermalGate]) or an export runs; returns whether it is paused for heat. */
    private fun waitWhileNeeded(wasPaused: Boolean, fraction: Double): Boolean {
        var paused = ThermalGate.paused(thermalStatus(), wasPaused)
        var reason = waitReason()
        while (paused || reason != null) {
            onProgress(fraction, if (paused) HOT else reason)
            if (isCancelled()) throw CancellationException("Proxy cancelled")
            Thread.sleep(POLL_MS)
            paused = ThermalGate.paused(thermalStatus(), paused)
            reason = waitReason()
        }
        return false
    }

    companion object {
        const val PART = ".part"
        const val HOT = "Paused: the phone is too hot. It continues once it cools down."
        private const val TAG = "ProxyMaker"
        private const val PROGRESS_EVERY_FRAMES = 15L
        private const val POLL_MS = 1_000L
    }
}
