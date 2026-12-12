package com.vedit.ai.runtime

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.CameraMotion
import com.vedit.core.model.ai.SpotPath
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** VID-16 shake measuring and VID-18 spot tracking through the AI engine's process, on encoded videos. No model needed. */
@RunWith(AndroidJUnit4::class)
class MotionJobsTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "test-motion").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    /** A detailed scene, defined everywhere so a moved camera can see it. */
    private fun scene(x: Double, y: Double): Int =
        (128 + 50 * sin(x * 0.21) * cos(y * 0.17) + 35 * sin((x + 2 * y) * 0.09) + 25 * cos(x * 0.5 - y * 0.33)).roundToInt()

    /** The camera's shake at frame [k], in fixture pixels: whole pixels, so the encoded frames are exact shifts. */
    private fun shakeX(k: Int) = (4 * sin(k * 0.9)).roundToInt()
    private fun shakeY(k: Int) = (3 * cos(k * 1.3)).roundToInt()

    private suspend fun <T> runJob(client: AiClient, job: AiJob, out: File, read: (String) -> T): T {
        client.submit(job)
        val state = withTimeout(120_000) { client.await(job.id) }
        assertEquals(state.message, AiJobState.Status.DONE, state.status)
        Log.i(TAG, "${job.label}: ${state.message}")
        return read(out.readText())
    }

    @Test fun measuresTheShakeFrameToFrame() = runBlocking {
        val src = File(dir, "shaky.mp4")
        ReverseFixtures.picture(src, frames = 45, soundMs = 0) { k, x, y -> scene((x - shakeX(k)).toDouble(), (y - shakeY(k)).toDouble()) }
        val client = AiClient(context)
        val out = File(dir, "shake.json")
        val frame = 1_000_000L / ReverseFixtures.FPS
        val job = AiJob.AnalyseShake(client.newId(), AiImageInput(Uri.fromFile(src).toString(), src.name), 0, 45 * frame + 1, out.path)
        val m = runJob(client, job, out) { AiWire.json.decodeFromString(CameraMotion.serializer(), it) }
        assertEquals(45, m.timesUs.size)
        val scale = m.width.toDouble() / ReverseFixtures.W
        var bad = 0
        for (k in 1 until 45) {
            val ex = (shakeX(k) - shakeX(k - 1)) * scale
            val ey = (shakeY(k) - shakeY(k - 1)) * scale
            val gx = m.dx[k] / 100.0
            val gy = m.dy[k] / 100.0
            Log.i(TAG, "frame $k: expected ($ex, $ey) measured ($gx, $gy) turn ${m.turn[k]}")
            if (abs(gx - ex) > 0.8 || abs(gy - ey) > 0.8) bad++
        }
        assertTrue("frames measured wrong: $bad of 44", bad <= 2)
    }

    @Test fun followsAMovingSquare() = runBlocking {
        // A bright 14 px square slides from x 30 to x 118 over 60 frames on a still, detailed background.
        fun left(k: Int) = 30 + (k * 88) / 59
        val src = File(dir, "square.mp4")
        ReverseFixtures.picture(src, frames = 60, soundMs = 0) { k, x, y ->
            if (x in left(k) until left(k) + 14 && y in 40 until 54) 235 - ((x + y) % 3) * 10 else scene(x.toDouble(), y.toDouble()) / 2 + 20
        }
        val client = AiClient(context)
        val out = File(dir, "spot.json")
        val frame = 1_000_000L / ReverseFixtures.FPS
        val startX = (left(0) + 7.0) / ReverseFixtures.W
        val startY = 47.0 / ReverseFixtures.H
        val job = AiJob.TrackSpot(client.newId(), AiImageInput(Uri.fromFile(src).toString(), src.name), 0, 60 * frame + 1, startX, startY, 0.12, out.path)
        val path = runJob(client, job, out) { AiWire.json.decodeFromString(SpotPath.serializer(), it) }
        assertNull("the square was never lost", path.lostAtUs)
        assertEquals(60, path.timesUs.size)
        for (k in listOf(0, 20, 40, 59)) {
            val x = path.xs[k] / 100_000.0 * ReverseFixtures.W
            val y = path.ys[k] / 100_000.0 * ReverseFixtures.H
            Log.i(TAG, "frame $k: square centre ${left(k) + 7} tracked at ($x, $y)")
            assertEquals(left(k) + 7.0, x, 3.0)
            assertEquals(47.0, y, 3.0)
        }
    }

    private companion object {
        const val TAG = "MotionJobsTest"
    }
}
