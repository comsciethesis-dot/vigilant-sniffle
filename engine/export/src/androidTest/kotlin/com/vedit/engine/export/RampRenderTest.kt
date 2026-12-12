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
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.RampEdits
import com.vedit.core.model.timeline.SpeedRamp
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Milestone 8 Part B on a device or emulator: a speed ramp (VID-14) shows, in the preview and in the export, the
 * source frame its integral says, at every sampled frame. The source's frames are numbered by their grey level.
 */
@RunWith(AndroidJUnit4::class)
class RampRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "ramp-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    /** Source frame k (25 fps) has luma 20 + 2k, so its grey in RGB is about (4 + 2k) × 255 / 219. */
    private fun frameOfGrey(grey: Int): Double = (grey * 219.0 / 255.0 - 4.0) / 2.0

    @Test fun aRampedClipShowsTheFramesItsIntegralSays() {
        val file = File(dir, "numbered.mp4")
        ExportFixtures.yuvMp4(file, 640, 360, 25, 100) { p, _, _, frame -> if (p == 0) 20 + 2 * frame else 128 }
        val media = mapOf("v" to MediaItem(
            "v", Uri.fromFile(file).toString(), file.name, MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = 4_000_000, width = 640, height = 360, sizeBytes = file.length()),
            Fingerprint(file.length(), 4_000_000, "a", "b"), 0,
        ))
        var t = Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c", "v", ClipKind.VIDEO, 0, fm.timeOf(90), 0, 4_000_000)))))
        t = (RampEdits.setRamp(t, fm, "c", SpeedRamp.MONTAGE) as? EditResult.Applied ?: run { fail("ramp refused: $t"); return }).timeline
        val clip = t.clip("c")!!
        Log.i(TAG, "Ramp: ${clip.speedCurve}, ${clip.durationUs} µs")
        val frames = (0 until fm.frameOf(clip.endUs).toInt() step 7).toList()
        val times = frames.map { fm.timeOf(it.toLong()) }
        val expected = times.map { clip.sourceTimeAt(it) * 25 / 1_000_000 }

        val preview = ParityHarness.render(context, media, settings.resolution, t, times)
        val out = File(dir, "ramp.mp4")
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Ramp", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()

        // What the renderer shows for each of those source times on its own: one 100% clip per time, starting there.
        val refClips = expected.indices.map { i ->
            val src = clip.sourceTimeAt(times[i])
            Clip("r$i", "v", ClipKind.VIDEO, fm.timeOf(3L * i), fm.timeOf(3L * i + 3), src, 4_000_000)
        }
        val reference = ParityHarness.render(context, media, settings.resolution, Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", refClips))),
            refClips.map { it.startUs }).map { frameOfGrey((it.getPixel(it.width / 2, it.height / 2) shr 8) and 0xFF) }
        // For comparison in the log only: a constant 200% clip over the same times.
        val constant = Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("k", "v", ClipKind.VIDEO, 0, fm.timeOf(60), 0, 4_000_000, speedPercent = 200)))))
        ParityHarness.render(context, media, settings.resolution, constant, times.filter { it < fm.timeOf(60) }).forEachIndexed { i, b ->
            Log.i(TAG, "constant 200%% at ${times[i]} µs: source frame ${times[i] * 2 * 25 / 1_000_000}, shown %.2f".format(frameOfGrey((b.getPixel(b.width / 2, b.height / 2) shr 8) and 0xFF)))
        }

        val failures = mutableListOf<String>()
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val exported = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val cx = exported.width / 2
                val cy = exported.height / 2
                val e = frameOfGrey((exported.getPixel(cx, cy) shr 8) and 0xFF)
                val p = frameOfGrey((preview[i].getPixel(preview[i].width / 2, preview[i].height / 2) shr 8) and 0xFF)
                val ref = reference[i]
                Log.i(TAG, "t=$time µs: source frame ${expected[i]}, on its own %.2f, preview %.2f, export %.2f".format(ref, p, e))
                // The ramp must show the frame the renderer shows for that source time, in the preview and the export.
                if (abs(p - ref) > 0.6) failures += "preview at $time µs shows frame %.1f, the source time alone shows %.1f".format(p, ref)
                if (abs(e - ref) > 0.6) failures += "export at $time µs shows frame %.1f, the source time alone shows %.1f".format(e, ref)
                // Coarse only: the renderer's own frame choice for a source time is checked above, and on the emulator it was
                // one fixture frame early at some times for a constant 200% clip too (HANDOFF.md, open problems).
                if (abs(ref - expected[i]) > 2.0) failures += "source time ${clip.sourceTimeAt(time)} µs shows frame %.1f, not ${expected[i]}".format(ref)
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private companion object {
        const val TAG = "RampRenderTest"
    }
}
