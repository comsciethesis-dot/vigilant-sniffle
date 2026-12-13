package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.CanvasColor
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.ClipVisual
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
 * PRJ-23 on a device or emulator: a 9:16 project whose main track holds an orange colour clip, with a grey video at half
 * size on the overlay track above it. The preview ([com.vedit.engine.render.Compositor.renderFrame]) and the export both
 * show the clip's grey inside its box and the colour clip everywhere around it; without the colour clip the canvas
 * stays black around it.
 */
@RunWith(AndroidJUnit4::class)
class ColourClipRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "colour-clip-test").apply { deleteRecursively(); mkdirs() }
    private val orange = CanvasColor.rgb(230, 110, 40)
    private val settings = ProjectSettings.of(AspectRatio.PORTRAIT_9_16, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    @Test fun aColourClipFillsWhatTheOverlayLeavesEmptyInPreviewAndExport() {
        val file = File(dir, "flat.mp4")
        ExportFixtures.yuvMp4(file, 360, 640, 25, 50) { p, _, _, _ -> if (p == 0) 180 else 128 }
        val media = mapOf("v" to MediaItem(
            "v", Uri.fromFile(file).toString(), file.name, MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = 2_000_000, width = 360, height = 640, sizeBytes = file.length()),
            Fingerprint(file.length(), 2_000_000, "a", "b"), 0,
        ))
        val clip = Clip("c", "v", ClipKind.VIDEO, 0, fm.timeOf(45), 0, 2_000_000, visual = ClipVisual(scale = 0.5))
        val colour = Clip("k", "", ClipKind.COLOR, 0, fm.timeOf(45), color = orange)
        val t = Timeline(listOf(Track("t2", TrackKind.VIDEO, "Video 2", listOf(clip)), Track("t1", TrackKind.VIDEO, "Video 1", listOf(colour))))
        val noColour = Timeline(listOf(Track("t2", TrackKind.VIDEO, "Video 2", listOf(clip))))
        val samples = listOf(fm.timeOf(5), fm.timeOf(30))
        val res = settings.resolution
        check(res.width == 720 && res.height == 1280) { "9:16 at 720p is ${res.label}" }

        val preview = ParityHarness.render(context, media, res, t, samples)
        val blackPreview = ParityHarness.render(context, media, res, noColour, samples.take(1))
        val out = File(dir, "orange.mp4")
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(res, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Colour clip", t, settings, RenderProject(media, res, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()

        val failures = mutableListOf<String>()
        fun near(px: Int, want: Int, tol: Int) =
            abs(CanvasColor.red(px) - CanvasColor.red(want)) <= tol && abs(CanvasColor.green(px) - CanvasColor.green(want)) <= tol &&
                abs(CanvasColor.blue(px) - CanvasColor.blue(want)) <= tol
        fun check(name: String, b: Bitmap, around: Int, tol: Int) {
            // The box: the middle half of the canvas both ways (a 9:16 picture at half size on a 9:16 canvas).
            val l = b.width / 4.0; val r = b.width * 3 / 4.0; val top = b.height / 4.0; val bottom = b.height * 3 / 4.0
            val edge = 6
            var wrongOutside = 0; var wrongInside = 0; var first = ""
            for (y in 0 until b.height step 8) for (x in 0 until b.width step 8) {
                val px = b.getPixel(x, y)
                val inside = x > l + edge && x < r - edge && y > top + edge && y < bottom - edge
                val outside = x < l - edge || x > r + edge || y < top - edge || y > bottom + edge
                if (outside && !near(px, around, tol)) { if (wrongOutside++ == 0) first = "outside ($x, $y) = ${CanvasColor.toHex(px)}" }
                if (inside && (CanvasColor.green(px) < 150 || abs(CanvasColor.red(px) - CanvasColor.blue(px)) > 30)) {
                    if (wrongInside++ == 0 && first.isEmpty()) first = "inside ($x, $y) = ${CanvasColor.toHex(px)}"
                }
            }
            Log.i(TAG, "$name: $wrongOutside points outside the box not ${CanvasColor.toHex(around)}, $wrongInside inside not grey")
            if (wrongOutside > 0 || wrongInside > 0) failures += "$name: $wrongOutside outside, $wrongInside inside wrong; first $first"
        }
        preview.forEachIndexed { i, b -> check("preview at ${samples[i]} µs", b, orange, 2) }
        check("preview without the colour clip", blackPreview.single(), CanvasColor.BLACK, 2)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            samples.forEach { time ->
                // Through YUV 4:2:0 and back a flat colour comes back within a few levels.
                check("export at $time µs", r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false), orange, 14)
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private companion object {
        const val TAG = "ColourClipRenderTest"
    }
}
