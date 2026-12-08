package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
import com.vedit.core.model.text.SrtCue
import com.vedit.core.model.text.TextCase
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.LayerEdits
import com.vedit.core.model.timeline.LayerMove
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.VisualEdits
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
 * M3 Part B acceptance 5 on a device or emulator: a styled, rotated, half-transparent text clip and a
 * subtitle cue export the same picture Compositor.renderFrame draws (PSNR ≥ 30 dB at 3 times), and emoji
 * render in colour through the system fallback font (TXT-12).
 */
@RunWith(AndroidJUnit4::class)
class TextParityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "text-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun Timeline.applied(r: EditResult): Timeline = (r as? EditResult.Applied)?.timeline ?: error("refused: ${(r as EditResult.Rejected).reason}")

    private fun background(): Map<String, MediaItem> {
        val file = File(dir, "bg.png")
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawRect(0f, 0f, 1280f, 720f, Paint().apply { shader = LinearGradient(0f, 0f, 1280f, 720f, 0xFF3060C0.toInt(), 0xFFE09040.toInt(), Shader.TileMode.CLAMP) })
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = MediaItem("bg", Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
            MediaMetadata(container = "PNG", durationUs = null, width = 1280, height = 720, sizeBytes = file.length()), Fingerprint(file.length(), null, "a", "b"), 0)
        return mapOf("bg" to item)
    }

    @Test fun styledRotatedTextAndASubtitleExportWhatRenderFrameDraws() {
        val media = background()
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, 2_000_000)))))
        val style = TextStyle(size = 110.0, bold = true, color = 0xFFFFEB3B, strokeWidth = 0.1, strokeColor = 0xFF000000, shadow = true, box = true, boxColor = 0xFF8E24AA, boxOpacity = 0.7)
        val added = TextEdits.addText(t, fm, 0, "Hello 🎉\nsecond line", style) as EditResult.Applied
        t = added.timeline
        val textId = added.selection!!.single()
        t = t.applied(TextEdits.setTiming(t, fm, textId, 0, 2_000_000))
        t = t.applied(VisualEdits.setVisual(t, listOf(textId)) { it.copy(rotation = 20.0, opacity = 0.5, scale = 1.1, x = -0.1, y = -0.15) })
        t = t.applied(TextEdits.importCues(t, fm, listOf(SrtCue(0, 2000, "A subtitle cue")), "Subs"))
        val out = File(dir, "text.mp4")
        export(t, media, out)
        val times = listOf(fm.timeOf(10), fm.timeOf(30), fm.timeOf(50))
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Text PSNR at $time µs: %.2f dB".format(psnr))
                assertTrue("PSNR at $time µs is $psnr dB", psnr >= 30.0)
            }
        }
        // The text really is there: the drawn frame differs from the background alone.
        val plain = ParityHarness.render(context, media, settings.resolution, Timeline(listOf(t.tracks.last())), listOf(times[0])).single()
        assertTrue("text visible", ParityHarness.psnr(plain, expected[0]) < 30.0)
    }

    /**
     * M3 Part B2: glow, underline and case, and layer order (text sent under an overlay photo), export what
     * Compositor.renderFrame draws (PSNR ≥ 30 dB at 3 times); the layer order really changes the picture.
     */
    @Test fun glowUnderlineCaseAndTextUnderAnOverlayExportWhatRenderFrameDraws() {
        val media = background() + overlay()
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, 2_000_000)))), nextId = 10)
        t = t.applied(ClipPlacement.addOverlay(t, fm, MediaSource("ov", MediaType.IMAGE, null, false), 0, 2_000_000))
        val style = TextStyle(size = 120.0, color = 0xFFFFFFFF, glow = true, glowColor = 0xFF00E5FF, glowIntensity = 0.9, glowSize = 0.3,
            underline = true, textCase = TextCase.UPPER, shadow = true, shadowAngle = 135.0, shadowOffset = 0.1, shadowOpacity = 0.6)
        val added = TextEdits.addText(t, fm, 0, "glow line", style) as EditResult.Applied
        t = added.timeline
        val textId = added.selection!!.single()
        t = t.applied(TextEdits.setTiming(t, fm, textId, 0, 2_000_000))
        val textOnTop = t
        // Send the text under the overlay: the overlay now covers part of it.
        t = t.applied(LayerEdits.move(t, textId, LayerMove.BACKWARD))
        val out = File(dir, "glow.mp4")
        export(t, media, out)
        val times = listOf(fm.timeOf(10), fm.timeOf(30), fm.timeOf(50))
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Glow/underline/case PSNR at $time µs: %.2f dB".format(psnr))
                assertTrue("PSNR at $time µs is $psnr dB", psnr >= 30.0)
            }
        }
        val onTop = ParityHarness.render(context, media, settings.resolution, textOnTop, listOf(times[0])).single()
        val layerPsnr = ParityHarness.psnr(onTop, expected[0])
        Log.i(TAG, "Text on top vs under the overlay: %.2f dB".format(layerPsnr))
        assertTrue("the layer order changes the picture ($layerPsnr dB)", layerPsnr < 40.0)
    }

    /** A small opaque red photo, placed as an overlay at 50% over the centre. */
    private fun overlay(): Map<String, MediaItem> {
        val file = File(dir, "ov.png")
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFD02020.toInt()) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = MediaItem("ov", Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
            MediaMetadata(container = "PNG", durationUs = null, width = 640, height = 360, sizeBytes = file.length()), Fingerprint(file.length(), null, "c", "d"), 0)
        return mapOf("ov" to item)
    }

    @Test fun emojiRenderInColour() {
        var t = Timeline()
        t = t.applied(TextEdits.addText(t, fm, 0, "🎉😀", TextStyle(size = 300.0)))
        val frame = ParityHarness.render(context, emptyMap(), settings.resolution, t, listOf(0L)).single()
        var coloured = 0
        val px = IntArray(frame.width * frame.height).also { frame.getPixels(it, 0, frame.width, 0, 0, frame.width, frame.height) }
        for (p in px) {
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            if (maxOf(abs(r - g), abs(g - b), abs(r - b)) > 60) coloured++
        }
        Log.i(TAG, "Emoji: $coloured coloured pixels")
        assertTrue("emoji drew $coloured coloured pixels (white text would draw none)", coloured > 2000)
    }

    private fun export(t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Text", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
    }

    private companion object {
        const val TAG = "TextParityTest"
    }
}
