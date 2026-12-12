package com.vedit.ai.runtime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ColorSamples
import com.vedit.core.model.ai.HighlightMeasures
import com.vedit.core.model.ai.Highlights
import com.vedit.core.model.color.AutoEnhance
import com.vedit.core.model.color.ColorKeys
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sin

/** AI-13 highlight measures and AI-14 colour samples through the AI engine's process. No model needed. */
@RunWith(AndroidJUnit4::class)
class AnalysisJobsTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "test-analysis").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    private suspend fun <T> runJob(client: AiClient, job: AiJob, out: File, read: (String) -> T): T {
        client.submit(job)
        val state = withTimeout(120_000) { client.await(job.id) }
        assertEquals(state.message, AiJobState.Status.DONE, state.status)
        Log.i(TAG, "${job.label}: ${state.message}")
        return read(out.readText())
    }

    @Test fun theMovingStretchScoresHighest() = runBlocking {
        // 4 s, a still textured picture except frames 60..74 (2.0–2.5 s), where the texture slides every frame.
        val src = File(dir, "lively.mp4")
        ReverseFixtures.picture(src, frames = 120, soundMs = 0) { k, x, y ->
            val shift = if (k in 60..74) (k - 59) * 5 else 0
            (128 + 60 * sin((x + shift) * 0.3) * sin(y * 0.25)).toInt()
        }
        val client = AiClient(context)
        val out = File(dir, "hl.json")
        val m = runJob(client, AiJob.FindHighlights(client.newId(), AiImageInput(Uri.fromFile(src).toString(), src.name), 0, 4_000_000, out.path), out) {
            AiWire.json.decodeFromString(HighlightMeasures.serializer(), it)
        }
        Log.i(TAG, "motion ${m.motion}, sound ${m.sound}")
        assertEquals(8, m.motion.size)
        assertTrue("no sound track reads as silence", m.sound.all { it == 0 })
        assertEquals("the lively window", 4, m.motion.indices.maxBy { m.motion[it] })
        val best = Highlights.pick(m, 2_000_000).single()
        assertTrue(best.toString(), 2_000_000L in best.fromUs until best.untilUs)
    }

    @Test fun aDarkWarmPhotoIsBrightenedAndCooled() = runBlocking {
        val png = File(dir, "warm.png")
        val b = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        for (y in 0 until 120) for (x in 0 until 160) {
            val v = 0.5 + 0.35 * sin(x * 0.11) * sin(y * 0.09 + 1)
            b.setPixel(x, y, Color.rgb((v * 0.6 * 1.12 * 255).toInt().coerceIn(0, 255), (v * 0.6 * 255).toInt(), (v * 0.6 * 0.88 * 255).toInt()))
        }
        png.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val client = AiClient(context)
        val out = File(dir, "colors.json")
        val s = runJob(client, AiJob.SampleColors(client.newId(), AiImageInput(Uri.fromFile(png).toString(), png.name), true, 0, 0, out.path), out) {
            AiWire.json.decodeFromString(ColorSamples.serializer(), it)
        }
        assertEquals(1, s.frames)
        assertTrue(s.rgb.size >= 64)
        val r = AutoEnhance.choose(s.rgb.toIntArray())!!
        Log.i(TAG, "auto enhance $r")
        assertTrue(r.toString(), r.values.getValue(ColorKeys.EXPOSURE) > 0 && r.values.getValue(ColorKeys.TEMPERATURE) < 0)
    }

    private companion object {
        const val TAG = "AnalysisJobsTest"
    }
}
