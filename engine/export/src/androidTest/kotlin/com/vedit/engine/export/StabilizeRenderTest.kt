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
import com.vedit.core.model.timeline.StabilizeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.Stabilization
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

/**
 * Milestone 8 Part D on a device or emulator: a stabilized clip (VID-16) shows, in the preview and in the export, the
 * window its stabilization says. The source is a still left-to-right ramp, so the grey at the centre tells which
 * column of the source is shown there.
 */
@RunWith(AndroidJUnit4::class)
class StabilizeRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "stabilize-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    /** Luma of source column [x] (of 640). */
    private fun lumaOf(x: Double) = 30 + x * 180 / 639

    /** Source column shown by an RGB grey (BT.601 limited range back to luma). */
    private fun columnOf(grey: Int) = ((grey * 219.0 / 255.0 + 16) - 30) * 639 / 180

    @Test fun aStabilizedClipShowsTheWindowItsPathSays() {
        val file = File(dir, "ramp.mp4")
        ExportFixtures.yuvMp4(file, 640, 360, 25, 100) { p, x, _, _ -> if (p == 0) lumaOf(x.toDouble()).toInt() else 128 }
        val media = mapOf("v" to MediaItem(
            "v", Uri.fromFile(file).toString(), file.name, MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = 4_000_000, width = 640, height = 360, sizeBytes = file.length()),
            Fingerprint(file.length(), 4_000_000, "a", "b"), 0,
        ))
        // Every 10 source frames the window jumps 5% of the width right, then left: a shake of ±32 source columns.
        val times = (0 until 100).map { it * 40_000L }
        val dx = times.indices.map { if (it / 10 % 2 == 0) 5_000 else -5_000 }
        val s = Stabilization(50, 0.1, times, dx, List(100) { 0 }, List(100) { 0 })
        var t = Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c", "v", ClipKind.VIDEO, 0, fm.timeOf(90), 0, 4_000_000)))))
        t = (StabilizeEdits.set(t, "c", s) as? EditResult.Applied ?: run { fail("stabilization refused: $t"); return }).timeline
        // Middle of each 10-frame stretch inside the 3 s clip: source frames 5, 15, 25, 35, 45, 55, 65.
        val samples = (0 until 7).map { fm.timeOf(fm.frameOf(it * 400_000L + 200_000L)) }
        val shift = samples.map { (if (t.clip("c")!!.sourceTimeAt(it) / 400_000 % 2 == 0L) 32.0 else -32.0) }

        val preview = ParityHarness.render(context, media, settings.resolution, t, samples)
        val out = File(dir, "stabilized.mp4")
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Stabilize", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
        // The same clip without stabilization shows the source's own centre.
        val plain = Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c", "v", ClipKind.VIDEO, 0, fm.timeOf(90), 0, 4_000_000)))))
        val still = ParityHarness.render(context, media, settings.resolution, plain, samples.take(1)).single()

        fun centre(b: Bitmap) = columnOf((b.getPixel(b.width / 2, b.height / 2) shr 8) and 0xFF)
        val failures = mutableListOf<String>()
        val c0 = centre(still)
        Log.i(TAG, "unstabilized centre column %.1f".format(c0))
        // Grey levels come back a few columns off through YUV and back (one luma step is 3.5 columns), so the shifted
        // windows are checked against what the unstabilized clip shows at the centre.
        if (abs(c0 - 319.5) > 10) failures += "the unstabilized clip shows column %.1f at the centre, not 319.5".format(c0)
        val expected = shift.map { c0 + it }
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            samples.forEachIndexed { i, time ->
                val exported = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val p = centre(preview[i])
                val e = centre(exported)
                Log.i(TAG, "t=$time µs: expected column %.1f, preview %.1f, export %.1f".format(expected[i], p, e))
                if (abs(p - expected[i]) > 6) failures += "preview at $time µs shows column %.1f, not %.1f".format(p, expected[i])
                if (abs(e - expected[i]) > 6) failures += "export at $time µs shows column %.1f, not %.1f".format(e, expected[i])
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private companion object {
        const val TAG = "StabilizeRenderTest"
    }
}
