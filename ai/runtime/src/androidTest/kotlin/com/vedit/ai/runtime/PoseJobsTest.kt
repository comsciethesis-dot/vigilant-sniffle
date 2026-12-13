package com.vedit.ai.runtime

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiSource
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.model.ai.PoseLandmarks
import com.vedit.core.model.ai.PoseTrackCodec
import com.vedit.core.model.ai.PoseTracked
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * FX-16 through the AI engine's process with the real MediaPipe Pose Landmarker (the Lite bundle on CI; the owner uses
 * Heavy, the same task): the `.task` bundle is imported whole and recognised, a 1 s video of a portrait is tracked frame
 * by frame, and the pose file holds the person's face and shoulders where the photo has them.
 */
@RunWith(AndroidJUnit4::class)
class PoseJobsTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun asset(name: String, `as`: String = name): File? = try {
        val out = File(context.cacheDir, "test-pose/$`as`").apply { parentFile!!.mkdirs() }
        if (!out.isFile) context.assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
        out
    } catch (e: java.io.IOException) {
        null
    }

    @Test
    fun aPoseBundleImportsAndTracksThePerson() = runBlocking {
        val bundle = asset("pose_landmarker_lite.task")
        val portrait = asset("portrait.jpg")
        assumeTrue("test models not packaged", bundle != null && portrait != null)
        val client = AiClient(context)
        val store = client.models
        store.list().forEach { store.remove(it.id) }
        suspend fun run(job: AiJob): AiJobState { client.submit(job); return withTimeout(300_000) { client.await(job.id) } }

        val imported = run(AiJob.ImportModel(client.newId(), listOf(AiSource(Uri.fromFile(bundle).toString(), bundle!!.name, bundle.length())), ModelPrecision.SMALLER, 1))
        assertEquals(imported.message, AiJobState.Status.DONE, imported.status)
        val pose = store.list().single()
        assertEquals(AiTask.POSE_LANDMARKS, pose.task)
        assertEquals("pose_lite", pose.architecture)
        assertEquals(listOf(bundle.length()), pose.files.map { it.bytes })

        val photo = BitmapFactory.decodeFile(portrait!!.path)
        val clipFile = File(context.cacheDir, "test-pose/portrait.mp4").apply { delete() }
        PhotoVideo.make(photo, clipFile, 30)
        val out = File(context.cacheDir, "test-pose/portrait.vpose").apply { delete() }
        val result = File(context.cacheDir, "test-pose/portrait.json").apply { delete() }
        val t0 = System.currentTimeMillis()
        val tracked = run(AiJob.TrackPose(client.newId(), AiImageInput(Uri.fromFile(clipFile).toString(), clipFile.name), 0, 1_100_000, pose.id, out.path, result.path))
        assertEquals(tracked.message, AiJobState.Status.DONE, tracked.status)
        val found = AiWire.json.decodeFromString(PoseTracked.serializer(), result.readText())
        Log.i(TAG, "Pose tracking in ${System.currentTimeMillis() - t0} ms: ${tracked.message} $found")
        assertEquals(30, found.looked)
        assertTrue("the person is found in most frames: $found", found.found >= 15)
        assertTrue(File(out.parentFile, ".${out.name}.part").exists().not())

        val track = PoseTrackCodec.decode(out.readBytes())
        assertEquals(found.found, track.frames)
        val p = FloatArray(PoseLandmarks.COUNT * 3)
        assertTrue(track.at(500_000, p))
        val nose = p[PoseLandmarks.NOSE * 3] to p[PoseLandmarks.NOSE * 3 + 1]
        val shoulders = p[PoseLandmarks.LEFT_SHOULDER * 3 + 1] to p[PoseLandmarks.RIGHT_SHOULDER * 3 + 1]
        Log.i(TAG, "Nose at $nose (visibility ${p[2]}), shoulders at y $shoulders")
        // The portrait's face is in the middle of the picture, the shoulders below it.
        assertTrue("nose $nose", nose.first in 0.25f..0.75f && nose.second in 0.1f..0.7f && p[2] > 0.5f)
        assertTrue("shoulders below the nose $shoulders", shoulders.first > nose.second && shoulders.second > nose.second)
        store.list().forEach { store.remove(it.id) }
    }

    private companion object {
        const val TAG = "PoseJobsTest"
    }
}
