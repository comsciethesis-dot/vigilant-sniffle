package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.ai.PoseLandmarks
import com.vedit.core.model.ai.PoseTrack
import com.vedit.core.model.ai.PoseTrackCodec
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.PoseRef
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.EffectMemory
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * FX-16 on a real GL ES driver: pose effects draw at the tracked body points, wherever the layer shows them; a clip
 * without a tracked pose gets nothing drawn; and every pose effect exports what renderFrame draws. The "person" is a
 * made-up pose file over a dark blue video: both hands at a quarter of the picture's width, half way down.
 */
@RunWith(AndroidJUnit4::class)
class PoseEffectsRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "pose-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun media(seconds: Int = 1): Map<String, MediaItem> {
        val file = File(dir, "blue.mp4")
        ExportFixtures.yuvMp4(file, 320, 180, 30, 30 * seconds) { p, _, _, _ -> when (p) { 0 -> 40; 1 -> 150; else -> 120 } }
        return mapOf("p" to MediaItem(
            "p", Uri.fromFile(file).toString(), file.name, MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = seconds * 1_000_000L, width = 320, height = 180, sizeBytes = file.length()),
            Fingerprint(file.length(), seconds * 1_000_000L, "a", "b"), 0,
        ))
    }

    /** A pose file over [seconds] at 30 frames a second: a standing person, hands at (0.25, 0.5) of the picture. */
    private fun poseFile(seconds: Int = 1): PoseRef {
        val n = PoseLandmarks.COUNT
        val frames = 30 * seconds
        val at = HashMap<Int, Pair<Float, Float>>()
        for (k in 0 until n) at[k] = 0.5f to 0.4f
        at[PoseLandmarks.LEFT_SHOULDER] = 0.42f to 0.35f
        at[PoseLandmarks.RIGHT_SHOULDER] = 0.58f to 0.35f
        at[PoseLandmarks.LEFT_ELBOW] = 0.33f to 0.45f
        at[PoseLandmarks.RIGHT_ELBOW] = 0.3f to 0.48f
        for (k in listOf(PoseLandmarks.LEFT_WRIST, PoseLandmarks.LEFT_INDEX, PoseLandmarks.RIGHT_WRIST, PoseLandmarks.RIGHT_INDEX)) at[k] = 0.25f to 0.5f
        for (k in 23..32) at[k] = (if (k % 2 == 1) 0.45f else 0.55f) to (0.6f + 0.035f * ((k - 23) / 2))
        val xs = ShortArray(frames * n) { PoseTrack.quantize(at.getValue(it % n).first) }
        val ys = ShortArray(frames * n) { PoseTrack.quantize(at.getValue(it % n).second) }
        val vis = ByteArray(frames * n) { 95 }
        val track = PoseTrack(LongArray(frames) { it * 33_333L }, xs, ys, vis)
        val file = File(dir, "pose.vpose").apply { writeBytes(PoseTrackCodec.encode(track)) }
        return PoseRef(Uri.fromFile(file).toString())
    }

    private fun timeline(pose: PoseRef?, untilUs: Long = 1_000_000) = Timeline(
        listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("c", "p", ClipKind.VIDEO, 0, untilUs, 0, untilUs, pose = pose)))),
        nextId = 100,
    )

    private fun withEffect(t: Timeline, id: String): Timeline = (EffectEdits.addOnClip(t, "c", id) as EditResult.Applied).timeline

    private fun bright(c: Int) = ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)

    @Test fun poseEffectsDrawAtTheTrackedPointsOnly() {
        val media = media()
        val pose = poseFile()
        val at = listOf(fm.timeOf(10))
        val plain = ParityHarness.render(context, media, settings.resolution, timeline(pose), at).single()
        for (id in listOf("power_fists", "lightning_hands", "fire_hands")) {
            val fx = ParityHarness.render(context, media, settings.resolution, withEffect(timeline(pose), id), at).single()
            val w = fx.width
            val h = fx.height
            // The picture fills the 16:9 canvas, so its (0.25, 0.5) is the canvas's.
            val hand = bright(fx.getPixel(w / 4, h / 2)) - bright(plain.getPixel(w / 4, h / 2))
            val far = bright(fx.getPixel(w * 7 / 8, h / 8)) - bright(plain.getPixel(w * 7 / 8, h / 8))
            Log.i(TAG, "$id: brighter by $hand at the hand, $far far away")
            assertTrue("$id lights the hand ($hand)", hand > 60)
            assertTrue("$id leaves the far corner alone ($far)", far < 12)
        }
    }

    @Test fun withoutATrackedPoseNothingIsDrawn() {
        val media = media()
        val at = listOf(fm.timeOf(10))
        val plain = ParityHarness.render(context, media, settings.resolution, timeline(null), at).single()
        val reasons = mutableListOf<String>()
        val fx = ParityHarness.render(context, media, settings.resolution, withEffect(timeline(null), "lightning_hands"), at, allowProblems = true) { _, report ->
            reasons += report.problems.map { it.reason }
        }.single()
        // The effect is skipped, with the reason on the frame (no pose, nothing drawn, never a guess).
        assertEquals(listOf("Pose effects need the person's arms and legs tracked first: apply them from the video clip's Style › Body effects."), reasons)
        val psnr = ParityHarness.psnr(plain, fx)
        Log.i(TAG, "Pose effect without a pose: %.2f dB from the plain frame".format(psnr))
        assertTrue("nothing drawn without a pose ($psnr dB)", psnr > 45.0)
    }

    /** Every pose effect, one after another on half-second clips, exports what renderFrame draws (YUV PSNR ≥ 30 dB). */
    @Test fun everyPoseEffectExportsWhatRenderFrameDraws() {
        val poseFx = EffectRegistry.inGroup(EffectGroup.BODY).filter { it.needsPose }
        assertEquals(8, poseFx.size)
        val each = fm.timeOf(15)
        val media = media()
        val pose = poseFile()
        var t = Timeline(
            listOf(Track("v", TrackKind.VIDEO, "Video 1", poseFx.indices.map { i -> Clip("c$i", "p", ClipKind.VIDEO, each * i, each * (i + 1), 0, 1_000_000, pose = pose) })),
            nextId = 100,
        )
        for ((i, def) in poseFx.withIndex()) t = (EffectEdits.addOnClip(t, "c$i", def.id) as EditResult.Applied).timeline
        val out = File(dir, "pose.mp4")
        export(t, media, out)
        val times = poseFx.indices.map { i -> each * i + fm.timeOf(7) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnrYuv420(expected[i], got)
                Log.i(TAG, "${poseFx[i].id} PSNR at $time µs: %.2f dB (YUV 4:2:0)".format(psnr))
                assertTrue("${poseFx[i].id} at $time µs: PSNR $psnr dB", psnr >= 30.0)
            }
        }
    }

    private fun export(t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> error(d.reason)
        }
        val job = ExportJob("p", "Pose", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder,
            DecodeBudget.FALLBACK, effectMemoryBytes = EffectMemory.measure(context))
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
        assertTrue("export written", out.length() > 0)
    }

    private companion object {
        const val TAG = "PoseEffectsRenderTest"
    }
}
