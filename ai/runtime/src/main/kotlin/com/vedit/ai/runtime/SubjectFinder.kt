package com.vedit.ai.runtime

import android.content.ContentResolver
import android.graphics.Bitmap
import com.vedit.ai.vision.LoadedVision
import com.vedit.ai.vision.MediaPipeModels
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.SpotPath
import kotlin.math.roundToInt

/**
 * Smart reframe's first step (AI-12): about five frames a second of the clip are shown to a face or object detection
 * model at 320 pixels wide, and the main subject (the largest confident box) is noted at each, as fractions of the
 * upright picture. Frames where nothing is found are left out; the reframe holds its last place there.
 */
internal class SubjectFinder(private val resolver: ContentResolver, private val model: LoadedVision, private val ctx: JobContext) {
    fun run(job: AiJob.FindSubject): SpotPath {
        val walker = FrameWalker(resolver, job.input, job.fromUs, job.untilUs) { ctx.cancelled }
        val w = WIDTH
        var h = 0
        var bitmap: Bitmap? = null
        var pixels = IntArray(0)
        var next = job.fromUs
        var looked = 0
        val times = ArrayList<Long>()
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        try {
            walker.walk({ uw, uh ->
                h = FrameWalker.gridHeight(w, uw, uh)
                bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                pixels = IntArray(w * h)
            }) { image, t ->
                if (t < next) return@walk
                next = t + STEP_US
                YuvPack.uprightRgb(image, walker.rotation, w, h, pixels)
                val bmp = bitmap!!
                bmp.setPixels(pixels, 0, w, 0, 0, w, h)
                looked++
                val best = MediaPipeModels.detect(model, bmp)
                    .filter { it.score >= MIN_SCORE }
                    .maxByOrNull { (it.right - it.left) * (it.bottom - it.top) * it.score }
                if (best != null) {
                    times += t
                    xs += ((best.left + best.right) / 2 * 100_000).roundToInt().coerceIn(0, 100_000)
                    ys += ((best.top + best.bottom) / 2 * 100_000).roundToInt().coerceIn(0, 100_000)
                }
                ctx.progress(MotionJobs.progress(t, job.fromUs, job.untilUs), "Finding the subject in ${job.input.name}")
            }
        } finally {
            bitmap?.recycle()
        }
        return SpotPath(times, xs, ys, null, times.size, looked)
    }

    private companion object {
        const val WIDTH = 320
        const val STEP_US = 200_000L
        const val MIN_SCORE = 0.4f
    }
}
