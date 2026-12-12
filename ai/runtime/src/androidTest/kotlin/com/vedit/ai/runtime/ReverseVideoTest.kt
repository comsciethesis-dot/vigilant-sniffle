package com.vedit.ai.runtime

import android.content.Context
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ReversedVideo
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * VID-15 Reverse on the emulator: a numbered-frame video with a swelling tone is reversed through the AI engine's
 * media-job service, and the copy is read back frame by frame and sound by sound. No model is needed.
 */
@RunWith(AndroidJUnit4::class)
class ReverseVideoTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "test-reverse").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun frameAt(r: MediaMetadataRetriever, us: Long): Double {
        val bmp = r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!
        val grey = Color.red(bmp.getPixel(bmp.width / 2, bmp.height / 2))
        bmp.recycle()
        return ReverseFixtures.frameOfGrey(grey)
    }

    @Test fun aPartIsReversedWithItsSound() = runBlocking {
        val src = File(dir, "numbered.mp4")
        ReverseFixtures.video(src, frames = 60, soundMs = 2000)
        val fps = ReverseFixtures.FPS
        val fromUs = 10 * 1_000_000L / fps
        val untilUs = 50 * 1_000_000L / fps // frames 10..49
        val out = File(dir, "reversed.mp4")
        val res = File(dir, "reversed.json")
        val client = AiClient(context)
        val job = AiJob.ReverseVideo(client.newId(), AiImageInput(Uri.fromFile(src).toString(), src.name), out.path, res.path, fromUs, untilUs)
        client.submit(job)
        val state = withTimeout(300_000) { client.await(job.id) }
        assertEquals(state.message, AiJobState.Status.DONE, state.status)
        val result = AiWire.json.decodeFromString(ReversedVideo.serializer(), res.readText())
        Log.i(TAG, "Result: $result; ${state.message}")
        assertEquals(40, result.frames)
        assertTrue("sound kept: ${result.soundProblem}", result.hasSound)
        assertTrue("duration ${result.durationUs}", abs(result.durationUs - (untilUs - fromUs)) <= 1_000_000L / fps)
        assertFalse("no part file left", File(dir, ".reversed.mp4.part").exists())
        assertFalse("no scratch file left", File(dir, ".reversed.mp4.frames").exists())

        // Picture: copy frame j shows original frame 49 − j.
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(out.path)
            val seen = (0 until 40).map { j -> frameAt(r, j * 1_000_000L / fps + 1_000_000L / (2 * fps)) }
            Log.i(TAG, "Frames seen: ${seen.map { it.roundToInt() }}")
            seen.forEachIndexed { j, f -> assertEquals("copy frame $j", 49.0 - j, f, 0.6) }
        } finally {
            r.release()
        }

        // Sound: the tone swelled in the original, so it fades in the copy.
        val sound = ReverseFixtures.sound(out)!!
        val third = sound.size / 3
        val head = ReverseFixtures.rms(sound, 0, third)
        val tail = ReverseFixtures.rms(sound, 2 * third, sound.size)
        val srcSound = ReverseFixtures.sound(src)!!
        Log.i(TAG, "Sound: ${sound.size} samples, head rms $head, tail rms $tail; source ${srcSound.size} samples")
        assertTrue("about the part's length: ${sound.size}", abs(sound.size - 48_000L * (untilUs - fromUs) / 1_000_000L) < 48_000 / 10)
        assertTrue("loud start, quiet end: $head vs $tail", head > tail * 1.5)
    }

    @Test fun aSilentVideoIsReversedWithoutSound() {
        val src = File(dir, "silent.mp4")
        ReverseFixtures.video(src, frames = 45, soundMs = 0)
        val out = File(dir, "silent-reversed.mp4")
        val result = VideoReverse(context.contentResolver, AiImageInput(Uri.fromFile(src).toString(), src.name), out, 0L,
            45 * 1_000_000L / ReverseFixtures.FPS, { false }) { _, _ -> }.run()
        Log.i(TAG, "Silent result: $result")
        assertEquals(45, result.frames)
        assertFalse(result.hasSound)
        assertEquals(null, result.soundProblem)
        assertEquals(null, ReverseFixtures.sound(out))
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(out.path)
            assertEquals(44.0, frameAt(r, 1_000_000L / 60), 0.6)
            assertEquals(0.0, frameAt(r, 44 * 1_000_000L / 30 + 1_000_000L / 60), 0.6)
        } finally {
            r.release()
        }
    }

    @Test fun cancellingLeavesNoFiles() {
        val src = File(dir, "cancel.mp4")
        ReverseFixtures.video(src, frames = 45, soundMs = 0)
        val out = File(dir, "cancel-reversed.mp4")
        var calls = 0
        val thrown = runCatching {
            VideoReverse(context.contentResolver, AiImageInput(Uri.fromFile(src).toString(), src.name), out, 0L,
                45 * 1_000_000L / ReverseFixtures.FPS, { ++calls > 3 }) { _, _ -> }.run()
        }.exceptionOrNull()
        assertTrue("cancelled: $thrown", thrown is com.vedit.core.project.ai.ModelJobCancelled)
        assertFalse(out.exists())
        assertEquals(listOf("cancel.mp4"), dir.list()!!.toList())
    }

    private companion object {
        const val TAG = "ReverseVideoTest"
    }
}
