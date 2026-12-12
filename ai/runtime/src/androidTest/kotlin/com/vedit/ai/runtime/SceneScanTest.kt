package com.vedit.ai.runtime

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ScenesFound
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** VID-13 scene detection through the AI engine's process, on a video with two hard cuts. No model needed. */
@RunWith(AndroidJUnit4::class)
class SceneScanTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "test-scenes").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    @Test fun findsTheCutsInThePartAsked() = runBlocking {
        // Three shots: frames 0–29 dark, 30–69 bright, 70–99 mid grey (each with a slight drift, like a real shot).
        val src = File(dir, "shots.mp4")
        ReverseFixtures.video(src, frames = 100, soundMs = 0) { k -> when { k < 30 -> 43 + k % 3; k < 70 -> 179 + k % 3; else -> 123 + k % 2 } }
        val client = AiClient(context)
        suspend fun scenes(fromUs: Long, untilUs: Long): ScenesFound {
            val out = File(dir, "scenes-$fromUs.json")
            val job = AiJob.FindScenes(client.newId(), AiImageInput(Uri.fromFile(src).toString(), src.name), fromUs, untilUs, out.path)
            client.submit(job)
            val state = withTimeout(120_000) { client.await(job.id) }
            assertEquals(state.message, AiJobState.Status.DONE, state.status)
            return AiWire.json.decodeFromString(ScenesFound.serializer(), out.readText()).also { Log.i(TAG, "$fromUs..$untilUs: $it; ${state.message}") }
        }
        val frame = 1_000_000L / ReverseFixtures.FPS
        val all = scenes(0, 100 * frame + 1)
        assertEquals(listOf(30 * frame, 70 * frame), all.cutsUs.map { it / frame * frame })
        assertEquals(100, all.frames)
        // Only from frame 50: the second cut alone.
        val part = scenes(50 * frame, 100 * frame + 1)
        assertEquals(listOf(70 * frame), part.cutsUs.map { it / frame * frame })
    }

    private companion object {
        const val TAG = "SceneScanTest"
    }
}
