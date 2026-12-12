package com.vedit.ai.runtime

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.ai.Accelerator
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiSource
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.Detections
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.model.ai.VideoCutout
import com.vedit.core.model.PackedAlpha
import com.vedit.core.model.ai.PackedAlphaMath
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * AI-05, AI-06, AI-07, AI-09 through the AI engine's process with real MediaPipe models and photos: import (the kind is found
 * from the file's contents, not its name), background removal, face and object detection, and the CPU/GPU choice.
 * Skipped when CI didn't package the models.
 */
@RunWith(AndroidJUnit4::class)
class VisionJobsTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Copies test asset [name] to a file, under [as] if given (to show that names don't matter). */
    private fun asset(name: String, `as`: String = name): File? = try {
        val out = File(context.cacheDir, "test-vision/$`as`").apply { parentFile!!.mkdirs() }
        if (!out.isFile) context.assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
        out
    } catch (e: java.io.IOException) {
        null
    }

    @Test
    fun pictureModelsImportCutOutAndDetect() = runBlocking {
        val segFile = asset("selfie_segmenter.tflite", "model-a.tflite")
        val faceFile = asset("blaze_face_short_range.tflite", "model-b.tflite")
        val objFile = asset("efficientdet_lite0.tflite", "model-c.tflite")
        val portrait = asset("portrait.jpg")
        val pets = asset("cats_and_dogs.jpg")
        assumeTrue("test models not packaged", listOf(segFile, faceFile, objFile, portrait, pets).all { it != null })
        val client = AiClient(context)
        val store = client.models
        store.list().forEach { store.remove(it.id) }
        suspend fun run(job: AiJob): AiJobState { client.submit(job); return withTimeout(300_000) { client.await(job.id) } }
        fun src(f: File) = AiSource(Uri.fromFile(f).toString(), f.name, f.length())
        fun image(f: File) = AiImageInput(Uri.fromFile(f).toString(), f.name)

        // AI-09 import: renamed files are still recognised by their contents.
        for (f in listOf(segFile!!, faceFile!!, objFile!!)) {
            val r = run(AiJob.ImportModel(client.newId(), listOf(src(f)), ModelPrecision.SMALLER, 2))
            assertEquals(r.message, AiJobState.Status.DONE, r.status)
        }
        val models = store.list()
        Log.i(TAG, "Imported: ${models.map { "${it.name} ${it.task} ${it.architecture} ${it.accelerator}" }}")
        val seg = models.single { it.task == AiTask.IMAGE_SEGMENTATION }
        val faces = models.single { it.task == AiTask.FACE_DETECTION }
        val objects = models.single { it.task == AiTask.OBJECT_DETECTION }
        for (m in models) {
            val r = run(AiJob.TestLoad(client.newId(), m.id, 1))
            assertEquals(r.message, AiJobState.Status.DONE, r.status)
            Log.i(TAG, "${m.name}: ${store.read(m.id)?.lastCheck?.message}")
        }

        // AI-05: the portrait's subject is kept, its background made transparent, at the photo's size.
        val cut = File(context.cacheDir, "test-vision/cutout.png").apply { delete() }
        val t0 = System.currentTimeMillis()
        val r = run(AiJob.RemoveBackground(client.newId(), image(portrait!!), seg.id, cut.path))
        assertEquals(r.message, AiJobState.Status.DONE, r.status)
        Log.i(TAG, "Cut-out in ${System.currentTimeMillis() - t0} ms: ${r.message}")
        val photo = BitmapFactory.decodeFile(portrait.path)
        val out = BitmapFactory.decodeFile(cut.path)
        assertEquals(photo.width, out.width)
        assertEquals(photo.height, out.height)
        assertTrue(out.hasAlpha())
        val w = out.width
        val h = out.height
        val corners = listOf(out.getPixel(2, 2), out.getPixel(w - 3, 2)).map { it ushr 24 }
        val centre = out.getPixel(w / 2, h / 2) ushr 24
        Log.i(TAG, "Alpha: corners $corners, centre $centre")
        assertTrue("corners $corners", corners.all { it < 64 })
        assertTrue("centre $centre", centre > 192)
        assertTrue(File(cut.parentFile, ".${cut.name}.part").exists().not())

        // AI-06: a 1 s video made of the portrait, cut out frame by frame into a packed-alpha video.
        val clipFile = File(context.cacheDir, "test-vision/portrait.mp4").apply { delete() }
        val (vw, vh) = photoVideo(photo, clipFile, 30)
        val packed = File(context.cacheDir, "test-vision/cutout.mp4").apply { delete() }
        val result = File(context.cacheDir, "test-vision/cutout.json").apply { delete() }
        val t1 = System.currentTimeMillis()
        val v = run(AiJob.RemoveVideoBackground(client.newId(), AiImageInput(Uri.fromFile(clipFile).toString(), clipFile.name), seg.id, packed.path, result.path, 0, 1_100_000))
        assertEquals(v.message, AiJobState.Status.DONE, v.status)
        val cutout = AiWire.json.decodeFromString(VideoCutout.serializer(), result.readText())
        Log.i(TAG, "Video cut-out of ${vw}×$vh in ${System.currentTimeMillis() - t1} ms: ${v.message} $cutout")
        val layout = PackedAlphaMath.layoutFor(vw, vh)
        assertEquals(layout, cutout.layout)
        assertEquals(30, cutout.frames)
        assertEquals(0L, cutout.firstFrameUs)
        assertEquals(vw to vh, cutout.pictureWidth to cutout.pictureHeight)
        assertTrue(cutout.subjectShare > 0.1)
        assertTrue(File(packed.parentFile, ".${packed.name}.part").exists().not())
        MediaMetadataRetriever().apply { setDataSource(packed.path) }.use { mr ->
            val (mx, my) = if (layout == PackedAlpha.RIGHT) vw to 0 else 0 to vh
            assertEquals(vw + mx, mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt())
            assertEquals(vh + my, mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt())
            val frame = mr.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            fun grey(x: Int, y: Int) = (frame.getPixel(mx + x, my + y) shr 8) and 0xFF
            val mattes = listOf(grey(3, 3), grey(vw - 4, 3))
            val middle = grey(vw / 2, vh / 2)
            Log.i(TAG, "Video matte: corners $mattes, centre $middle")
            assertTrue("matte corners $mattes", mattes.all { it < 64 })
            assertTrue("matte centre $middle", middle > 192)
        }

        // AI-07: the face in the portrait, and the cats and dogs in the other photo.
        val found = File(context.cacheDir, "test-vision/found.json")
        suspend fun detect(m: String, f: File): Detections {
            found.delete()
            val d = run(AiJob.Detect(client.newId(), image(f), m, found.path))
            assertEquals(d.message, AiJobState.Status.DONE, d.status)
            return AiWire.json.decodeFromString(Detections.serializer(), found.readText())
        }
        val face = detect(faces.id, portrait)
        Log.i(TAG, "Faces: ${face.boxes}")
        assertTrue(face.boxes.isNotEmpty())
        val b = face.boxes.first()
        assertTrue("face $b", b.left < 0.5f && b.right > 0.5f && b.score > 0.5f)
        val pet = detect(objects.id, pets!!)
        Log.i(TAG, "Objects: ${pet.boxes}")
        val labels = pet.boxes.map { it.label.lowercase() }
        assertTrue("found $labels", labels.count { it == "cat" || it == "dog" } >= 2)
        assertTrue(pet.boxes.all { it.left in 0f..1f && it.right in 0f..1f && it.top in 0f..1f && it.bottom in 0f..1f && it.left < it.right && it.top < it.bottom })

        // AI-09 accelerator: the GPU is used only if the model really loads and runs there; otherwise it stays on the CPU.
        val g = run(AiJob.SetAccelerator(client.newId(), faces.id, Accelerator.GPU))
        Log.i(TAG, "GPU: ${g.status} ${g.message}")
        val after = store.read(faces.id)!!.accelerator
        if (g.status == AiJobState.Status.DONE) {
            assertEquals(Accelerator.GPU, after)
            assertTrue(detect(faces.id, portrait).boxes.isNotEmpty())
        } else {
            assertEquals(Accelerator.CPU, after)
            assertTrue(g.message, g.message.orEmpty().contains("stays on the CPU"))
        }
        store.list().forEach { store.remove(it.id) }
    }

    /**
     * [frames] at 30 fps of [photo] fitted into a portrait frame 360 px wide (moving 1 px a frame), as H.264 in [file].
     * Returns the frame's size.
     */
    private fun photoVideo(photo: android.graphics.Bitmap, file: File, frames: Int): Pair<Int, Int> {
        val w = 360
        val h = (w * photo.height / photo.width) / 2 * 2
        val scaled = android.graphics.Bitmap.createScaledBitmap(photo, w + frames, h, true)
        val px = IntArray(w * h)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        var track = -1
        var frame = 0
        var inputDone = false
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val pts = frame * 1_000_000L / 30
                        if (frame == frames) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            scaled.getPixels(px, 0, w, frame, 0, w, h)
                            val image = codec.getInputImage(i)!!
                            val (yp, up, vp) = image.planes
                            for (y in 0 until h) for (x in 0 until w) {
                                val c = px[y * w + x]
                                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                                yp.buffer.put(y * yp.rowStride + x * yp.pixelStride, (16 + (0.1826 * r + 0.6142 * g + 0.0620 * b)).toInt().coerceIn(0, 255).toByte())
                                if (x % 2 == 0 && y % 2 == 0) {
                                    val u = (128 + (-0.1006 * r - 0.3386 * g + 0.4392 * b)).toInt().coerceIn(0, 255)
                                    val vv = (128 + (0.4392 * r - 0.3989 * g - 0.0403 * b)).toInt().coerceIn(0, 255)
                                    up.buffer.put((y / 2) * up.rowStride + (x / 2) * up.pixelStride, u.toByte())
                                    vp.buffer.put((y / 2) * vp.rowStride + (x / 2) * vp.pixelStride, vv.toByte())
                                }
                            }
                            codec.queueInputBuffer(i, 0, w * h * 3 / 2, pts, 0)
                            frame++
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                    o >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            codec.stop(); codec.release()
            muxer.stop(); muxer.release()
            scaled.recycle()
        }
        return w to h
    }

    private companion object {
        const val TAG = "VisionJobsTest"
    }
}
