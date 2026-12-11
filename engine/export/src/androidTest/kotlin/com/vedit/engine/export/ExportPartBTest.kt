package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.ExportFormat
import com.vedit.core.model.ExportOptions
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.ExportRangeKind
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

/**
 * Milestone 6 Part B on a device or emulator, through [Exporter] (the code the service runs): a range (EXP-12),
 * sound alone as M4A and WAV (EXP-13), HEVC where the device has an encoder (EXP-08), and the 10-minute A/V drift
 * test (AUD-14). Small frames keep the emulator's software encoder quick.
 */
@RunWith(AndroidJUnit4::class)
class ExportPartBTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "export-partb").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 360, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)
    private val frame = fm.timeOf(1)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun item(id: String, file: File, type: MediaType, durationUs: Long?, w: Int?, h: Int?) = MediaItem(
        id, Uri.fromFile(file).toString(), file.name, type,
        MediaMetadata(container = file.extension.uppercase(), durationUs = durationUs, width = w, height = h, sizeBytes = file.length()),
        Fingerprint(file.length(), durationUs, "a", "b"), 0,
    )

    private fun solid(file: File, color: Int) {
        val bmp = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A photo for the whole [endUs], a white photo from [whiteFromUs], and a tone whose onset is at [toneOnsetUs]. */
    private fun project(endUs: Long, whiteFromUs: Long, toneOnsetUs: Long): Pair<Timeline, Map<String, MediaItem>> {
        val photo = File(dir, "photo.png").also { ExportFixtures.photo(it, 640, 360) }
        val white = File(dir, "white.png").also { solid(it, Color.WHITE) }
        val beep = File(dir, "beep.wav").also { ExportFixtures.wavWithOnset(it, 48_000, 2_000, 500) }
        val media = listOf(
            item("p", photo, MediaType.IMAGE, null, 640, 360),
            item("w", white, MediaType.IMAGE, null, 320, 180),
            item("b", beep, MediaType.AUDIO, 2_000_000, null, null),
        ).associateBy { it.id }
        val t = Timeline(listOf(
            Track("v", TrackKind.VIDEO, "Video 1", listOf(
                Clip("c1", "p", ClipKind.IMAGE, 0, whiteFromUs),
                Clip("c2", "w", ClipKind.IMAGE, whiteFromUs, endUs),
            )),
            Track("a", TrackKind.AUDIO, "Audio 1", listOf(Clip("c3", "b", ClipKind.AUDIO, toneOnsetUs - 500_000, toneOnsetUs + 1_500_000, 0, 2_000_000))),
        ))
        return t to media
    }

    private fun export(t: Timeline, media: Map<String, MediaItem>, options: ExportOptions, out: File): ExportJob {
        // The export sheet's smallest class is 720p; these tests export at the project's own 640×360 to stay quick.
        val plan = ExportPlanner.plan(settings, t, options, media).getOrThrow().let { p ->
            if (p.format.audioOnly) p else p.copy(resolution = settings.resolution, videoBitrate = 1_500_000)
        }
        val encoder = if (options.format.audioOnly) "" else when (val d = EncoderSupport.choose(plan.resolution, plan.frameRate, options.codec)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> error(d.reason)
        }
        val job = ExportJob("p", "Part B", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        val start = System.nanoTime()
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) { }.run()
        Log.i(TAG, "${options.format} ${options.codec} ${options.range}: ${plan.frameCount} frames in ${(System.nanoTime() - start) / 1_000_000} ms, ${out.length()} bytes")
        return job
    }

    private fun options(format: ExportFormat = ExportFormat.MP4, range: ExportRangeKind = ExportRangeKind.WHOLE, codec: VideoCodec = VideoCodec.H264) =
        ExportOptions(ExportResolution.nearest(360), settings.frameRate, ExportQuality.STANDARD, codec, format, range)

    private fun tracks(out: File): Pair<MediaExtractor, List<MediaFormat>> {
        val ex = MediaExtractor().apply { setDataSource(out.path) }
        return ex to (0 until ex.trackCount).map { ex.getTrackFormat(it) }
    }

    /** White at a quarter of the width and height: the photo fixture's white disc is in the centre, its corners are coloured. */
    private fun isWhite(b: Bitmap): Boolean {
        val p = b.getPixel(b.width / 4, b.height / 4)
        return Color.red(p) > 235 && Color.green(p) > 235 && Color.blue(p) > 235
    }

    /** EXP-12: in 1 s to out 3 s makes 2 s; the white photo at 2 s is frame 30 and the tone at 1.5 s starts at 0.5 s. */
    @Test fun aRangeStartsAtTheInPointWithPictureAndSoundTogether() {
        val (t0, media) = project(5_000_000, whiteFromUs = 2_000_000, toneOnsetUs = 1_500_000)
        val t = t0.copy(inUs = 1_000_000, outUs = 3_000_000)
        val out = File(dir, "range.mp4")
        export(t, media, options(range = ExportRangeKind.IN_OUT), out)
        val (ex, formats) = tracks(out)
        val video = formats.single { it.getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        val audio = formats.indexOfFirst { it.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC }
        assertTrue("video ${video.getLong(MediaFormat.KEY_DURATION)}", abs(video.getLong(MediaFormat.KEY_DURATION) - 2_000_000) <= frame)
        ex.selectTrack(audio)
        val onset = DecodedSound.onsetUs(ex, formats[audio], threshold = 0.4f)
        ex.release()
        Log.i(TAG, "Range: tone starts at $onset µs (500000 expected)")
        assertTrue("tone at $onset", abs(onset - 500_000) <= frame)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            assertEquals("60", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT))
            assertTrue("frame 29 is still the photo", !isWhite(r.getFrameAtIndex(29)!!))
            assertTrue("frame 30 is white", isWhite(r.getFrameAtIndex(30)!!))
        }
    }

    /** EXP-13: sound alone as M4A: one AAC track, no video, as long as the timeline, tone in place. */
    @Test fun soundAloneAsM4a() {
        val (t, media) = project(5_000_000, whiteFromUs = 2_000_000, toneOnsetUs = 1_500_000)
        val out = File(dir, "sound.m4a")
        export(t, media, options(format = ExportFormat.M4A), out)
        val (ex, formats) = tracks(out)
        assertEquals(listOf(MediaFormat.MIMETYPE_AUDIO_AAC), formats.map { it.getString(MediaFormat.KEY_MIME) })
        assertEquals(48_000, formats[0].getInteger(MediaFormat.KEY_SAMPLE_RATE))
        assertEquals(2, formats[0].getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        assertTrue("duration ${formats[0].getLong(MediaFormat.KEY_DURATION)}", abs(formats[0].getLong(MediaFormat.KEY_DURATION) - 5_000_000) <= frame)
        ex.selectTrack(0)
        val onset = DecodedSound.onsetUs(ex, formats[0], threshold = 0.4f)
        ex.release()
        assertTrue("tone at $onset", abs(onset - 1_500_000) <= frame)
    }

    /** EXP-13: sound alone as WAV: 16-bit PCM 48 kHz stereo, exactly the timeline's samples, the tone sample-exact. */
    @Test fun soundAloneAsWav() {
        val (t, media) = project(5_000_000, whiteFromUs = 2_000_000, toneOnsetUs = 1_500_000)
        val out = File(dir, "sound.wav")
        export(t, media, options(format = ExportFormat.WAV), out)
        val bytes = out.readBytes()
        val le = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4)); assertEquals("WAVE", String(bytes, 8, 4)); assertEquals("data", String(bytes, 36, 4))
        assertEquals(2, le.getShort(22).toInt())
        assertEquals(48_000, le.getInt(24))
        assertEquals(16, le.getShort(34).toInt())
        val dataBytes = le.getInt(40)
        assertEquals(5 * 48_000 * 4, dataBytes)
        assertEquals(44 + dataBytes, bytes.size)
        // First left sample above 0.4 full scale.
        var onset = -1
        for (i in 0 until dataBytes / 4) if (abs(le.getShort(44 + i * 4) / 32768f) > 0.4f) { onset = i; break }
        Log.i(TAG, "WAV: tone starts at sample $onset (72000 expected)")
        assertTrue("onset sample $onset", abs(onset - 72_000) <= 48)
    }

    /** EXP-08: HEVC where this device has an encoder for the size; skipped (and logged) where it has none. */
    @Test fun hevcWhereTheDeviceCanEncodeIt() {
        val decision = EncoderSupport.choose(settings.resolution, settings.frameRate, VideoCodec.HEVC)
        Log.i(TAG, "HEVC at ${settings.resolution}: $decision")
        assumeTrue("no HEVC encoder here: $decision", decision is EncoderDecision.Use)
        val (t, media) = project(3_000_000, whiteFromUs = 1_000_000, toneOnsetUs = 1_500_000)
        val out = File(dir, "hevc.mp4")
        export(t, media, options(codec = VideoCodec.HEVC), out)
        val (ex, formats) = tracks(out)
        ex.release()
        assertTrue(formats.any { it.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_HEVC })
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            assertEquals("90", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT))
            assertTrue(isWhite(r.getFrameAtIndex(30)!!))
        }
    }

    /**
     * AUD-14: a 10-minute export keeps picture and sound within one frame. A tone starts exactly when the picture turns
     * white at 9:58.5; both are found in the file. Track lengths match too.
     */
    @Test fun tenMinutesDriftLessThanOneFrame() {
        val end = 600_000_000L
        val mark = 598_500_000L
        val (t, media) = project(end, whiteFromUs = mark, toneOnsetUs = mark)
        val out = File(dir, "ten.mp4")
        export(t, media, options(), out)
        val (ex, formats) = tracks(out)
        val vi = formats.indexOfFirst { it.getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        val ai = formats.indexOfFirst { it.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC }
        val videoUs = formats[vi].getLong(MediaFormat.KEY_DURATION)
        val audioUs = formats[ai].getLong(MediaFormat.KEY_DURATION)
        ex.selectTrack(vi)
        val times = ArrayList<Long>()
        while (ex.sampleTime >= 0) { times += ex.sampleTime; ex.advance() }
        ex.unselectTrack(vi)
        times.sort()
        ex.selectTrack(ai)
        ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val onset = DecodedSound.onsetUs(ex, formats[ai], threshold = 0.4f)
        ex.release()
        val whiteFrame = MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            (17_953..17_957).first { isWhite(r.getFrameAtIndex(it)!!) }
        }
        val pictureUs = times[whiteFrame]
        Log.i(TAG, "10 min: video $videoUs µs, audio $audioUs µs, ${times.size} frames, last at ${times.last()}; white from frame $whiteFrame at $pictureUs µs, tone at $onset µs, offset ${onset - pictureUs} µs")
        assertEquals(18_000, times.size)
        assertTrue("last frame at ${times.last()}", abs(times.last() - fm.timeOf(17_999)) <= 100)
        assertTrue("audio $audioUs vs video $videoUs", abs(audioUs - videoUs) <= frame)
        assertTrue("picture $pictureUs vs tone $onset", abs(onset - pictureUs) <= frame)
        assertTrue("picture turned white at $pictureUs", abs(pictureUs - mark) <= frame)
    }

    private companion object { const val TAG = "ExportPartBTest" }
}
