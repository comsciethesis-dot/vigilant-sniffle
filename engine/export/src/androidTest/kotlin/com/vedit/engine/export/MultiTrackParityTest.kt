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
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * QA-02: preview/export parity across a multi-track project. Four layers at once (a video, a scaled and rotated
 * picture-in-picture video, a photo blended with Screen at 60%, and a title), plus sound, exported through
 * [Exporter]; the export's frames at sample times are compared with what the preview's own renderFrame draws.
 */
@RunWith(AndroidJUnit4::class)
class MultiTrackParityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "multitrack").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun item(id: String, file: File, type: MediaType, durationUs: Long?, w: Int?, h: Int?) = MediaItem(
        id, Uri.fromFile(file).toString(), file.name, type,
        MediaMetadata(container = file.extension.uppercase(), durationUs = durationUs, width = w, height = h, sizeBytes = file.length()),
        Fingerprint(file.length(), durationUs, "a", "b"), 0,
    )

    @Test fun fourLayersMatchThePreviewAtSampleTimes() {
        // 720p: the smallest export size offered, so the export is the size renderFrame draws here.
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val v1 = File(dir, "one.mp4").also { ExportFixtures.h264Mp4(it, 640, 360, 30, 90, seed = 0) }
        val v2 = File(dir, "two.mp4").also { ExportFixtures.h264Mp4(it, 480, 480, 30, 90, seed = 1) }
        val photo = File(dir, "photo.png").also { ExportFixtures.photo(it, 800, 600) }
        val song = File(dir, "tone.wav").also { ExportFixtures.wav(it, 44_100, 3_000) }
        val media = listOf(
            item("v1", v1, MediaType.VIDEO, 3_000_000, 640, 360),
            item("v2", v2, MediaType.VIDEO, 3_000_000, 480, 480),
            item("p1", photo, MediaType.IMAGE, null, 800, 600),
            item("a1", song, MediaType.AUDIO, 3_000_000, null, null),
        ).associateBy { it.id }
        var t = Timeline(listOf(
            Track("t3", TrackKind.VIDEO, "Video 3", listOf(
                Clip("c3", "p1", ClipKind.IMAGE, 0, 3_000_000, visual = ClipVisual(opacity = 0.6, blend = BlendMode.SCREEN, scale = 0.6, y = 0.2)),
            )),
            Track("t2", TrackKind.VIDEO, "Video 2", listOf(
                Clip("c2", "v2", ClipKind.VIDEO, 1_000_000, 3_000_000, 0, 3_000_000, visual = ClipVisual(x = 0.25, y = -0.2, scale = 0.4, rotation = 15.0)),
            )),
            Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c1", "v1", ClipKind.VIDEO, 0, 3_000_000, 0, 3_000_000))),
            Track("t5", TrackKind.AUDIO, "Audio 1", listOf(Clip("c4", "a1", ClipKind.AUDIO, 0, 3_000_000, 0, 3_000_000))),
        ), nextId = 10)
        // A title on top, through the same edit the editor uses.
        val added = TextEdits.addText(t, fm, 500_000, "Parity 123", TextStyle(size = 90.0, bold = true, shadow = true)) as EditResult.Applied
        t = added.timeline
        t = (TextEdits.setTiming(t, fm, added.selection!!.single(), 500_000, 2_500_000) as EditResult.Applied).timeline
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> error(d.reason)
        }
        val out = File(dir, "multi.mp4")
        val job = ExportJob("p", "QA-02", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) { }.run()

        val times = listOf(5, 20, 35, 50, 65, 80).map { fm.timeOf(it.toLong()) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnrYuv420(expected[i], got)
                val rgb = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Multi-track PSNR at $time µs: %.2f dB (YUV 4:2:0), %.2f dB (RGB)".format(psnr, rgb))
                assertTrue("at $time µs: PSNR $psnr dB (YUV 4:2:0), $rgb dB (RGB)", psnr >= 30.0)
            }
        }
    }

    private companion object { const val TAG = "MultiTrackParityTest" }
}
