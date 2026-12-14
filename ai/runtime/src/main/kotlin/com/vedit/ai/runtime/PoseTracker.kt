package com.vedit.ai.runtime

import android.content.ContentResolver
import android.graphics.Bitmap
import android.media.Image
import com.vedit.ai.vision.LoadedVision
import com.vedit.ai.vision.MediaPipeModels
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.PackedAlphaMath
import com.vedit.core.model.ai.PoseLandmarks
import com.vedit.core.model.ai.PoseTrack
import com.vedit.core.model.ai.PoseTrackCodec
import com.vedit.core.model.ai.PoseTracked
import java.io.File
import java.io.FileOutputStream

/**
 * Arm and leg tracking (FX-16): every frame of the clip's part of its video (up to 30 a second) is shown to the Pose
 * Landmarker in video mode at [WIDTH] pixels wide, and the person's 33 body points are kept as fractions of the upright
 * picture. For a packed-alpha cut-out only its picture part is looked at. Frames where nobody is found are left out;
 * pose effects draw nothing there. The [PoseTrack] file is written through a temp file and a rename.
 */
internal class PoseTracker(private val resolver: ContentResolver, private val model: LoadedVision.Pose, private val ctx: JobContext) {
    fun run(job: AiJob.TrackPose): PoseTracked {
        model.restart()
        val walker = FrameWalker(resolver, job.input, job.fromUs, job.untilUs) { ctx.cancelled }
        var rect = doubleArrayOf(0.0, 0.0, 1.0, 1.0)
        val w = WIDTH
        var h = 0
        var bitmap: Bitmap? = null
        var pixels = IntArray(0)
        var next = job.fromUs
        var looked = 0
        val times = ArrayList<Long>()
        val points = ArrayList<FloatArray>()
        try {
            walker.walk({ uw, uh ->
                if (job.packed != null) rect = PackedAlphaMath.uprightPictureRect(job.packed!!, walker.rotation)
                val pw = uw * (rect[2] - rect[0])
                val ph = uh * (rect[3] - rect[1])
                h = (w * ph / pw / 2).toInt().times(2).coerceAtLeast(32)
                bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                pixels = IntArray(w * h)
            }) { image, t ->
                if (t < next || t > job.untilUs) return@walk
                next = t + STEP_US
                uprightRgbIn(image, walker.rotation, rect, w, h, pixels)
                val bmp = bitmap!!
                bmp.setPixels(pixels, 0, w, 0, 0, w, h)
                looked++
                MediaPipeModels.pose(model, bmp, (t - job.fromUs) / 1000)?.let { p ->
                    times += t
                    points += p
                }
                ctx.progress(MotionJobs.progress(t, job.fromUs, job.untilUs), "Tracking arms and legs in ${job.input.name}")
            }
        } finally {
            bitmap?.recycle()
        }
        if (ctx.cancelled) throw com.vedit.core.project.ai.ModelJobCancelled()
        val n = PoseLandmarks.COUNT
        val xs = ShortArray(times.size * n)
        val ys = ShortArray(times.size * n)
        val vis = ByteArray(times.size * n)
        for ((f, p) in points.withIndex()) for (k in 0 until n) {
            xs[f * n + k] = PoseTrack.quantize(p[k * 3])
            ys[f * n + k] = PoseTrack.quantize(p[k * 3 + 1])
            vis[f * n + k] = Math.round(p[k * 3 + 2].coerceIn(0f, 1f) * 100).toByte()
        }
        if (times.isNotEmpty()) write(File(job.outPath), PoseTrackCodec.encode(PoseTrack(times.toLongArray(), xs, ys, vis)))
        VLog.i(TAG, "Pose of ${job.input.name}: person in ${times.size} of $looked frames")
        return PoseTracked(times.size, looked)
    }

    private fun write(out: File, bytes: ByteArray) {
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, ".${out.name}.part")
        FileOutputStream(tmp).use { s ->
            s.write(bytes)
            s.flush()
            s.fd.sync()
        }
        if (!tmp.renameTo(out)) { tmp.delete(); throw JobFailure("The tracked body points could not be saved.") }
    }

    private companion object {
        const val TAG = "PoseTracker"
        /** The picture the model sees: it works at 256 pixels, so this keeps hands and feet sharp enough. */
        const val WIDTH = 512
        /** At most 30 frames a second. */
        const val STEP_US = 30_000L

        /**
         * Fills [out] (ARGB, [w] × [h]) with the part [rect] (fractions of the upright frame) of [src] turned upright by
         * [rotation], nearest pixel, BT.709 limited range (as [YuvPack.uprightRgb] for the whole frame).
         */
        fun uprightRgbIn(src: Image, rotation: Int, rect: DoubleArray, w: Int, h: Int, out: IntArray) {
            val crop = src.cropRect
            val (yp, up, vp) = src.planes
            val cw = crop.width()
            val ch = crop.height()
            for (y in 0 until h) for (x in 0 until w) {
                val ux = rect[0] + (x + 0.5) / w * (rect[2] - rect[0])
                val uy = rect[1] + (y + 0.5) / h * (rect[3] - rect[1])
                val (cx, cy) = PackedAlphaMath.uprightToCoded(ux, uy, rotation)
                val px = crop.left + (cx * cw).toInt().coerceIn(0, cw - 1)
                val py = crop.top + (cy * ch).toInt().coerceIn(0, ch - 1)
                val yy = (yp.buffer.get(py * yp.rowStride + px * yp.pixelStride).toInt() and 0xFF) - 16
                val u = (up.buffer.get((py / 2) * up.rowStride + (px / 2) * up.pixelStride).toInt() and 0xFF) - 128
                val v = (vp.buffer.get((py / 2) * vp.rowStride + (px / 2) * vp.pixelStride).toInt() and 0xFF) - 128
                val l = 1.1644 * yy
                val r = (l + 1.7927 * v).toInt().coerceIn(0, 255)
                val g = (l - 0.2132 * u - 0.5329 * v).toInt().coerceIn(0, 255)
                val b = (l + 2.1124 * u).toInt().coerceIn(0, 255)
                out[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }
}
