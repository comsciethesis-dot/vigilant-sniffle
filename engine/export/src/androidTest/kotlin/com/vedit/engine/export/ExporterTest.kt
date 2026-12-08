package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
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
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.project.ManifestCodec
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.Compositor
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.RenderTarget
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.plan.DecodeBudget
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.log10

/**
 * EXP-01..EXP-04 on a real device or emulator: a 1280×720 / 30 fps project with two videos, a photo and
 * a 44.1 kHz WAV is exported through [Exporter] (the same code the service runs), then the MP4 is read
 * back: size, frame rate, frame count, duration, AAC 48 kHz stereo, A/V lengths, and picture parity with
 * the preview's own [Compositor.renderFrame].
 */
@RunWith(AndroidJUnit4::class)
class ExporterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "export-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)
    private lateinit var media: Map<String, MediaItem>
    private lateinit var timeline: Timeline

    @Before fun setUp() {
        val v1 = File(dir, "one.mp4").also { ExportFixtures.h264Mp4(it, 640, 360, 30, 60, seed = 0) }
        val v2 = File(dir, "two.mp4").also { ExportFixtures.h264Mp4(it, 480, 480, 30, 60, seed = 1) }
        val photo = File(dir, "photo.png").also { ExportFixtures.photo(it, 800, 600) }
        val song = File(dir, "tone.wav").also { ExportFixtures.wav(it, 44_100, 3_000) }
        media = listOf(
            item("v1", v1, MediaType.VIDEO, 2_000_000, 640, 360),
            item("v2", v2, MediaType.VIDEO, 2_000_000, 480, 480),
            item("p1", photo, MediaType.IMAGE, null, 800, 600),
            item("a1", song, MediaType.AUDIO, 3_000_000, null, null),
        ).associateBy { it.id }
        timeline = Timeline(listOf(
            Track("t1", TrackKind.VIDEO, "Video 1", listOf(
                Clip("c1", "v1", ClipKind.VIDEO, 0, 2_000_000, 0, 2_000_000),
                Clip("c2", "p1", ClipKind.IMAGE, 2_000_000, 3_000_000),
                Clip("c3", "v2", ClipKind.VIDEO, 3_000_000, 5_000_000, 0, 2_000_000),
            )),
            Track("t2", TrackKind.AUDIO, "Audio 1", listOf(Clip("c4", "a1", ClipKind.AUDIO, 0, 3_000_000, 0, 3_000_000))),
        ))
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun item(id: String, file: File, type: MediaType, durationUs: Long?, w: Int?, h: Int?) = MediaItem(
        id, Uri.fromFile(file).toString(), file.name, type,
        MediaMetadata(container = file.extension.uppercase(), durationUs = durationUs, width = w, height = h, sizeBytes = file.length()),
        Fingerprint(file.length(), durationUs, "a", "b"), 0,
    )

    private fun job(t: Timeline = timeline, m: Map<String, MediaItem> = media): ExportJob {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        Log.i(TAG, "Encoder for 1280x720@30: $encoder")
        return ExportJob("p", "Test", t, settings, RenderProject(m, settings.resolution, emptyMap()), AudioSnapshot(t, m, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
    }

    private fun export(job: ExportJob, out: File, cancelAfter: Int = Int.MAX_VALUE) {
        var reports = 0
        Exporter(context.contentResolver, job, out, { reports >= cancelAfter }, { 0 }) { reports++ }.run()
    }

    @Test fun exportsH264AndAacAtTheProjectSizeAndRate() {
        val out = File(dir, "out.mp4")
        val start = System.nanoTime()
        export(job(), out)
        Log.i(TAG, "Exported 5 s in ${(System.nanoTime() - start) / 1_000_000} ms, ${out.length()} bytes")
        assertTrue(out.length() > 0)

        val ex = MediaExtractor().apply { setDataSource(out.path) }
        val formats = (0 until ex.trackCount).map { ex.getTrackFormat(it) }
        assertEquals(2, formats.size)
        val video = formats.single { it.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC }
        val audio = formats.single { it.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC }
        assertEquals(1280, video.getInteger(MediaFormat.KEY_WIDTH))
        assertEquals(720, video.getInteger(MediaFormat.KEY_HEIGHT))
        assertEquals(48_000, audio.getInteger(MediaFormat.KEY_SAMPLE_RATE))
        assertEquals(2, audio.getInteger(MediaFormat.KEY_CHANNEL_COUNT))

        // Every frame, at exactly n / 30 s: constant frame rate, 150 frames.
        ex.selectTrack(formats.indexOf(video))
        val times = ArrayList<Long>()
        while (ex.sampleTime >= 0) { times += ex.sampleTime; ex.advance() }
        ex.release()
        times.sort()
        assertEquals(150, times.size)
        times.forEachIndexed { n, t -> assertTrue("frame $n at $t", abs(t - fm.timeOf(n.toLong())) <= 100) }

        val frame = fm.timeOf(1)
        val videoUs = video.getLong(MediaFormat.KEY_DURATION)
        val audioUs = audio.getLong(MediaFormat.KEY_DURATION)
        Log.i(TAG, "Durations: video $videoUs µs, audio $audioUs µs")
        assertTrue("video $videoUs", abs(videoUs - 5_000_000) <= frame)
        assertTrue("audio $audioUs vs video $videoUs", abs(audioUs - videoUs) <= frame)

        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            assertEquals("150", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT))
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue("duration $ms ms", abs(ms - 5_000) <= 34)
        }
    }

    /** Export matches the preview: the same frames drawn by renderFrame into a pbuffer, PSNR ≥ 30 dB. */
    @Test fun exportedFramesMatchThePreviewRenderer() {
        val out = File(dir, "parity.mp4")
        export(job(), out)
        val times = listOf(fm.timeOf(30), fm.timeOf(75), fm.timeOf(120)) // video 1, the photo, video 2
        val expected = renderWithCompositor(times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, t ->
                val got = r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = psnr(expected[i], got)
                Log.i(TAG, "PSNR at $t µs: %.2f dB".format(psnr))
                assertTrue("PSNR at $t µs is $psnr dB", psnr >= 30.0)
            }
        }
    }

    /** Diagnosis: the preview path alone (no encoder) decodes and draws each fixture on this device. */
    @Test fun previewPathDrawsEveryFixtureWithoutAnEncoder() {
        val list = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
        Log.i(TAG, "AVC decoders: " + list.filter { !it.isEncoder && MediaFormat.MIMETYPE_VIDEO_AVC in it.supportedTypes }.joinToString { "${it.name} (hw=${it.isHardwareAccelerated})" })
        Log.i(TAG, "AVC encoders: " + list.filter { it.isEncoder && MediaFormat.MIMETYPE_VIDEO_AVC in it.supportedTypes }.joinToString { "${it.name} (hw=${it.isHardwareAccelerated})" })
        renderWithCompositor(listOf(fm.timeOf(0), fm.timeOf(30), fm.timeOf(75), fm.timeOf(120)))
    }

    @Test fun cancelDeletesThePartialFile() {
        val out = File(dir, "cancel.mp4")
        try {
            export(job(), out, cancelAfter = 2)
            fail("The export was not cancelled")
        } catch (e: CancellationException) {
            // expected
        }
        assertFalse("partial file left: ${out.length()} bytes", out.exists())
    }

    /** A failure (a clip's file is gone) names the file, leaves no output and never touches the project. */
    @Test fun failureLeavesNoFileAndTheManifestByteIdentical() {
        val gone = media.getValue("v2").copy(uri = Uri.fromFile(File(dir, "deleted.mp4")).toString(), displayName = "deleted.mp4")
        val m = media + ("v2" to gone)
        val manifest = ProjectManifest(id = "p", name = "Test", createdAtMs = 1, modifiedAtMs = 2, settings = settings, media = m.values.toList(), timeline = timeline)
        val manifestFile = File(dir, "project.json").also { it.writeBytes(ManifestCodec().encodeBytes(manifest)) }
        val before = manifestFile.readBytes()
        val out = File(dir, "fail.mp4")
        try {
            export(job(m = m), out)
            fail("The export did not fail")
        } catch (e: ExportFailure) {
            Log.i(TAG, "Failure message: ${e.message}")
            assertTrue(e.message, e.message!!.contains("deleted.mp4"))
        }
        assertFalse(out.exists())
        assertArrayEquals(before, manifestFile.readBytes())
    }

    @Test fun copyToTheDestinationDeletesTheTempFile() {
        val temp = File(dir, "temp.mp4").apply { writeBytes(ByteArray(3_000_000) { (it % 251).toByte() }) }
        val bytes = temp.readBytes()
        val dest = File(dir, "dest.mp4").apply { writeBytes(ByteArray(10)) }
        val copied = DestinationCopy.copy(context.contentResolver, temp, Uri.fromFile(dest)) { false }
        assertEquals(bytes.size.toLong(), copied)
        assertFalse(temp.exists())
        assertArrayEquals(bytes, dest.readBytes())
    }

    /** What the preview path draws at [times], read back from a 1280×720 pbuffer as top-down ARGB bitmaps. */
    private fun renderWithCompositor(times: List<Long>): List<Bitmap> {
        val callbacks = HandlerThread("ParityFrames").apply { start() }
        val egl = EglCore()
        val surface = egl.createPbufferSurface(1280, 720)
        val target = object : RenderTarget {
            override val width = 1280
            override val height = 720
            override fun makeCurrent() = egl.makeCurrent(surface)
        }
        val c = Compositor(egl, context.contentResolver, Handler(callbacks.looper), DecodeBudget.FALLBACK)
        c.project = RenderProject(media, settings.resolution, emptyMap())
        try {
            return times.map { t ->
                val report = c.renderFrame(timeline, t, target, 1f)
                assertTrue("${report.problems}", report.problems.isEmpty())
                val buf = ByteBuffer.allocateDirect(1280 * 720 * 4).order(ByteOrder.nativeOrder())
                GLES30.glReadPixels(0, 0, 1280, 720, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
                val px = IntArray(1280 * 720)
                for (y in 0 until 720) for (x in 0 until 1280) {
                    val i = ((719 - y) * 1280 + x) * 4 // GL rows start at the bottom
                    val r = buf.get(i).toInt() and 0xFF
                    val g = buf.get(i + 1).toInt() and 0xFF
                    val b = buf.get(i + 2).toInt() and 0xFF
                    px[y * 1280 + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                Bitmap.createBitmap(px, 1280, 720, Bitmap.Config.ARGB_8888)
            }
        } finally {
            c.release()
            egl.makeDefaultCurrent(); egl.releaseSurface(surface); egl.release()
            callbacks.quitSafely()
        }
    }

    private fun psnr(a: Bitmap, b: Bitmap): Double {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var se = 0.0
        val pa = IntArray(a.width * a.height).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
        val pb = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        for (i in pa.indices) for (shift in intArrayOf(16, 8, 0)) {
            val d = ((pa[i] shr shift) and 0xFF) - ((pb[i] shr shift) and 0xFF)
            se += d * d
        }
        val mse = se / (pa.size * 3)
        return if (mse == 0.0) 99.0 else 10 * log10(255.0 * 255.0 / mse)
    }

    private companion object {
        const val TAG = "ExporterTest"
    }
}
