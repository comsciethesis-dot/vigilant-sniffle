package com.vedit.ai.runtime

import android.content.ContentResolver
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.CameraMotion
import com.vedit.core.model.ai.SpotPath
import com.vedit.core.model.visual.MotionEstimator
import com.vedit.core.model.visual.PointTracker
import java.io.File
import kotlin.math.roundToInt

/** Picture analysis without a model (VID-16 shake, VID-18 tracking), on small upright luma pictures of every frame. */
class MotionJobs(private val resolver: ContentResolver) {
    fun analyseShake(job: AiJob.AnalyseShake, ctx: JobContext): AiEvent.Finished {
        val walker = FrameWalker(resolver, job.input, job.fromUs, job.untilUs) { ctx.cancelled }
        val w = SHAKE_WIDTH
        var h = 0
        var prev: IntArray? = null
        val times = ArrayList<Long>()
        val dx = ArrayList<Int>()
        val dy = ArrayList<Int>()
        val turn = ArrayList<Int>()
        walker.walk({ uw, uh -> h = FrameWalker.gridHeight(w, uw, uh) }) { image, t ->
            val cur = IntArray(w * h)
            FrameWalker.lumaGrid(image, walker.rotation, w, h, cur)
            val m = prev?.let { MotionEstimator.estimate(it, cur, w, h) } ?: MotionEstimator.Motion.NONE
            times += t
            dx += (m.dx * 100).roundToInt()
            dy += (m.dy * 100).roundToInt()
            turn += (m.radians * 1_000_000).roundToInt()
            prev = cur
            if (times.size % 10 == 0) ctx.progress(progress(t, job.fromUs, job.untilUs), "Measuring the shake in ${job.input.name}")
        }
        writeResult(job.resultPath, AiWire.json.encodeToString(CameraMotion.serializer(), CameraMotion(w, h, times, dx, dy, turn)))
        return AiEvent.Finished(job.id, "Measured ${times.size} frames.", null, job.resultPath)
    }

    fun trackSpot(job: AiJob.TrackSpot, ctx: JobContext): AiEvent.Finished {
        val walker = FrameWalker(resolver, job.input, job.fromUs, job.untilUs) { ctx.cancelled }
        val w = TRACK_WIDTH
        var h = 0
        var tracker: PointTracker? = null
        val times = ArrayList<Long>()
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        var lostAt: Long? = null
        walker.walk({ uw, uh ->
            h = FrameWalker.gridHeight(w, uw, uh)
            val box = (job.box * w).roundToInt().coerceIn(MIN_BOX, w / 3) / 2 * 2
            tracker = PointTracker(w, h, job.x * w, job.y * h, box)
        }) { image, t ->
            if (lostAt != null) return@walk
            val grid = IntArray(w * h)
            FrameWalker.lumaGrid(image, walker.rotation, w, h, grid)
            val s = tracker!!.push(grid)
            if (s == null) { lostAt = t; return@walk }
            times += t
            xs += (s.x / w * 100_000).roundToInt()
            ys += (s.y / h * 100_000).roundToInt()
            if (times.size % 10 == 0) ctx.progress(progress(t, job.fromUs, job.untilUs), "Tracking in ${job.input.name}")
        }
        if (times.isEmpty()) throw JobFailure("The spot could not be followed: pick a spot with clear detail, not a flat area or the picture's edge.")
        writeResult(job.resultPath, AiWire.json.encodeToString(SpotPath.serializer(), SpotPath(times, xs, ys, lostAt, times.size, times.size + if (lostAt != null) 1 else 0)))
        val text = if (lostAt != null) "Followed the spot for ${times.size} frames, then lost it at ${lostAt!! / 1000} ms." else "Followed the spot through ${times.size} frames."
        return AiEvent.Finished(job.id, text, null, job.resultPath)
    }

    companion object {
        const val SHAKE_WIDTH = 192
        const val TRACK_WIDTH = 256
        private const val MIN_BOX = 12

        fun progress(t: Long, from: Long, until: Long): Float = ((t - from).toFloat() / (until - from).coerceAtLeast(1)).coerceIn(0f, 1f)

        fun writeResult(path: String, json: String) {
            val out = File(path)
            out.parentFile?.mkdirs()
            val tmp = File(out.parentFile, ".${out.name}.part")
            tmp.writeText(json)
            if (!tmp.renameTo(out)) { tmp.delete(); throw JobFailure("The result could not be saved.") }
        }
    }
}
