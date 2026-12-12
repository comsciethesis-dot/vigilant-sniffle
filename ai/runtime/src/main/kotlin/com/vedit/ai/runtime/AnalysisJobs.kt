package com.vedit.ai.runtime

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ColorSamples
import com.vedit.core.model.ai.HighlightMeasures
import com.vedit.core.model.ai.Highlights
import com.vedit.core.project.ai.ModelJobCancelled
import com.vedit.engine.audio.decode.AudioClipReader
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Picture and sound statistics without a model: highlights (AI-13) and auto enhance's samples (AI-14). */
class AnalysisJobs(private val resolver: ContentResolver) {
    fun findHighlights(job: AiJob.FindHighlights, ctx: JobContext): AiEvent.Finished {
        val w = Highlights.WINDOW_US
        val n = ((job.untilUs - job.fromUs + w - 1) / w).toInt()
        if (n <= 0) throw JobFailure("\"${job.input.name}\": nothing to look at in this part.")
        val sound = soundLevels(job, n, ctx)
        val motion = motionLevels(job, n, ctx)
        val m = HighlightMeasures(job.fromUs, job.untilUs, w, sound.toList(), motion.toList())
        MotionJobs.writeResult(job.resultPath, AiWire.json.encodeToString(HighlightMeasures.serializer(), m))
        return AiEvent.Finished(job.id, "Measured ${n} half-seconds of ${job.input.name}.", null, job.resultPath)
    }

    /** RMS of each window's sound (mono mix), in 1/10 000 of full scale; all 0 when the file has no sound. */
    private fun soundLevels(job: AiJob.FindHighlights, n: Int, ctx: JobContext): IntArray {
        val out = IntArray(n)
        val reader = try { AudioClipReader(resolver, Uri.parse(job.input.uri), job.fromUs) } catch (e: Exception) { return out }
        reader.use { r ->
            val per = (48_000L * Highlights.WINDOW_US / 1_000_000L).toInt()
            val buf = FloatArray(per * 2)
            val temp = FloatArray(per * 2)
            for (i in 0 until n) {
                if (ctx.cancelled) throw ModelJobCancelled()
                buf.fill(0f)
                r.mixInto(buf, 0, per, temp)
                var sum = 0.0
                for (k in 0 until per) { val v = (buf[2 * k] + buf[2 * k + 1]) / 2.0; sum += v * v }
                out[i] = (sqrt(sum / per) * 10_000).roundToInt()
                if (i % 20 == 0) ctx.progress(0.4f * i / n, "Listening to ${job.input.name}")
            }
        }
        return out
    }

    /** Mean absolute luma change between frames in each window, ×100, on a 64-wide upright picture. */
    private fun motionLevels(job: AiJob.FindHighlights, n: Int, ctx: JobContext): IntArray {
        val sum = DoubleArray(n)
        val count = IntArray(n)
        val walker = FrameWalker(resolver, job.input, job.fromUs, job.untilUs) { ctx.cancelled }
        val gw = 64
        var gh = 0
        var prev: IntArray? = null
        var frames = 0
        walker.walk({ uw, uh -> gh = FrameWalker.gridHeight(gw, uw, uh) }) { image, t ->
            val cur = IntArray(gw * gh)
            FrameWalker.lumaGrid(image, walker.rotation, gw, gh, cur)
            prev?.let { p ->
                var d = 0L
                for (k in cur.indices) d += abs(cur[k] - p[k])
                val i = ((t - job.fromUs) / Highlights.WINDOW_US).toInt().coerceIn(0, n - 1)
                sum[i] += d.toDouble() / cur.size
                count[i]++
            }
            prev = cur
            if (++frames % 15 == 0) ctx.progress(0.4f + 0.6f * MotionJobs.progress(t, job.fromUs, job.untilUs), "Watching ${job.input.name}")
        }
        // A window with no frame of its own (a low frame rate) takes its neighbour's value.
        val out = IntArray(n) { if (count[it] > 0) (sum[it] / count[it] * 100).roundToInt() else -1 }
        for (i in out.indices) if (out[i] < 0) out[i] = out.getOrNull(i - 1)?.takeIf { it >= 0 } ?: out.drop(i).firstOrNull { it >= 0 } ?: 0
        return out
    }

    fun sampleColors(job: AiJob.SampleColors, ctx: JobContext): AiEvent.Finished {
        val pictures = if (job.photo) listOf(photo(job)) else frames(job, ctx)
        if (pictures.isEmpty()) throw JobFailure("\"${job.input.name}\": no picture could be read to judge its colours.")
        val rgb = ArrayList<Int>()
        for (b in pictures) {
            val sw = SAMPLE_W
            val sh = (sw * b.height / b.width).coerceAtLeast(8)
            val small = Bitmap.createScaledBitmap(b, sw, sh, true)
            val px = IntArray(sw * sh)
            small.getPixels(px, 0, sw, 0, 0, sw, sh)
            px.forEach { rgb += it and 0xFFFFFF }
            if (small !== b) small.recycle()
            b.recycle()
        }
        MotionJobs.writeResult(job.resultPath, AiWire.json.encodeToString(ColorSamples.serializer(), ColorSamples(rgb, pictures.size)))
        return AiEvent.Finished(job.id, "Looked at ${pictures.size} pictures.", null, job.resultPath)
    }

    private fun photo(job: AiJob.SampleColors): Bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, Uri.parse(job.input.uri))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val f = 256.0 / maxOf(info.size.width, info.size.height)
            if (f < 1) decoder.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    } catch (e: Exception) {
        throw JobFailure("\"${job.input.name}\" can't be read as a picture: ${e.message ?: e.javaClass.simpleName}")
    }

    private fun frames(job: AiJob.SampleColors, ctx: JobContext): List<Bitmap> {
        val r = MediaMetadataRetriever()
        try {
            resolver.openFileDescriptor(Uri.parse(job.input.uri), "r")?.use { r.setDataSource(it.fileDescriptor) }
                ?: throw JobFailure("\"${job.input.name}\" can't be opened.")
            return (0 until FRAMES).mapNotNull { i ->
                if (ctx.cancelled) throw ModelJobCancelled()
                ctx.progress(i.toFloat() / FRAMES, "Looking at ${job.input.name}")
                val t = job.fromUs + (job.untilUs - job.fromUs) * (2 * i + 1) / (2 * FRAMES)
                r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 256)?.let { b ->
                    if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
                }
            }
        } catch (e: JobFailure) {
            throw e
        } catch (e: ModelJobCancelled) {
            throw e
        } catch (e: Exception) {
            throw JobFailure("\"${job.input.name}\" can't be read: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            r.release()
        }
    }

    private companion object {
        const val FRAMES = 8
        const val SAMPLE_W = 24
    }
}
