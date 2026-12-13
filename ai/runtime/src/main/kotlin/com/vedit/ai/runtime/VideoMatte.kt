package com.vedit.ai.runtime

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.vedit.core.model.PackedAlpha
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.MatteRefiner
import com.vedit.core.model.ai.PackedAlphaMath
import com.vedit.core.model.ai.PackedSize
import com.vedit.core.model.ai.VideoCutout
import com.vedit.core.project.ai.ModelJobCancelled
import java.io.File
import java.io.IOException

/**
 * The video cut-out (AI-06): decodes [input] from [fromUs] to [untilUs] with the device's decoder, gives each frame to
 * [segment] (upright, at most 512 px on its longer side), and encodes a packed-alpha H.264 MP4 to [out] whose frames
 * hold the picture (copied in YUV, so its colours are the decoder's own) and beside it the alpha as limited-range grey
 * ([PackedAlphaMath]). Frame times are those of the source minus the first kept frame's, so frame 0 is the first
 * frame shown at [fromUs]. The model's matte is cleaned up against the frame's own luma ([MatteRefiner]: steadier over
 * time, no faint halo or stray specks, edges that follow the picture) before it is stored. No sound: the clip's own linked sound keeps playing from the original file.
 * Written through a temporary file renamed at the end; a cancel or failure leaves nothing behind.
 */
class VideoMatte(
    private val resolver: ContentResolver,
    private val input: AiImageInput,
    private val out: File,
    private val fromUs: Long,
    private val untilUs: Long,
    private val cancelled: () -> Boolean,
    private val progress: (Float?, String) -> Unit,
    private val segment: (Bitmap) -> FloatArray,
) {
    private val tmp = File(out.parentFile, ".${out.name}.part")

    fun run(): VideoCutout {
        out.parentFile?.mkdirs()
        try {
            val r = encode()
            if (!tmp.renameTo(out)) throw JobFailure("The cut-out video could not be saved.")
            return r
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }

    private fun fail(why: String): Nothing = throw JobFailure("\"${input.name}\": $why")

    private fun encode(): VideoCutout {
        val extractor = MediaExtractor()
        try {
            try {
                resolver.openFileDescriptor(Uri.parse(input.uri), "r")?.use { extractor.setDataSource(it.fileDescriptor) } ?: fail("it can't be opened.")
            } catch (e: IOException) {
                fail("it can't be read: ${e.message}")
            }
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: fail("it has no video track.")
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
            if (transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG) fail("HDR videos can't be cut out yet (8-bit SDR only).")
            val width = format.getInteger(MediaFormat.KEY_WIDTH)
            val height = format.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrElse { format.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() } else 30
            val frameUs = 1_000_000L / fps.coerceIn(1, 240)

            val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                info.isEncoder && MediaFormat.MIMETYPE_VIDEO_AVC in info.supportedTypes.map { it.lowercase() } &&
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible in info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).colorFormats
            }.sortedBy { it.isSoftwareOnly }
            if (encoders.isEmpty()) fail("this phone has no H.264 encoder that takes YUV frames.")
            fun supports(info: MediaCodecInfo, w: Int, h: Int) = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities?.isSizeSupported(w, h) == true
            val size = PackedAlphaMath.chooseSize(width, height) { w, h -> encoders.any { supports(it, w, h) } }
                ?: fail("no H.264 encoder here takes a ${width}×$height picture with its alpha beside it.")
            val encoderInfo = encoders.first { supports(it, size.codedWidth, size.codedHeight) }

            extractor.selectTrack(track)
            extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoder = MediaCodec.createDecoderByType(mime)
            val encoder = MediaCodec.createByCodecName(encoderInfo.name)
            var muxer: MediaMuxer? = null
            try {
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                decoder.configure(format, null, null, 0)
                decoder.start()
                val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.codedWidth, size.codedHeight).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate(size, fps))
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(1, 240))
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                tmp.delete()
                val mux = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
                mux.setOrientationHint(((rotation % 360) + 360) % 360)
                val loop = Loop(extractor, decoder, encoder, mux, size, rotation, frameUs)
                loop.run()
                if (loop.frames == 0) fail("no frames were decoded between ${fromUs / 1000} ms and ${untilUs / 1000} ms.")
                return VideoCutout(size.layout, size.pictureWidth, size.pictureHeight, ((rotation % 360) + 360) % 360, loop.firstPts!!,
                    loop.lastPts!! - loop.firstPts!! + frameUs, loop.frames, loop.shareSum / loop.frames)
            } finally {
                runCatching { decoder.stop() }
                decoder.release()
                runCatching { encoder.stop() }
                encoder.release()
                muxer?.let { m -> runCatching { m.stop() }; m.release() }
            }
        } finally {
            extractor.release()
        }
    }

    private fun bitrate(s: PackedSize, fps: Int): Int =
        (s.codedWidth.toLong() * s.codedHeight * fps.coerceIn(1, 60) / 8).coerceIn(2_000_000L, 40_000_000L).toInt()

    /** One decode → segment → encode pass. */
    private inner class Loop(
        private val extractor: MediaExtractor,
        private val decoder: MediaCodec,
        private val encoder: MediaCodec,
        private val muxer: MediaMuxer,
        private val size: PackedSize,
        private val rotation: Int,
        private val frameUs: Long,
    ) {
        var frames = 0
        var firstPts: Long? = null
        var lastPts: Long? = null
        var shareSum = 0.0
        private var muxTrack = -1
        private val info = MediaCodec.BufferInfo()
        private var analysis: Bitmap? = null
        private var pixels = IntArray(0)
        private val refiner = MatteRefiner(overTime = true)
        private var guide = FloatArray(0)

        fun run() {
            var inputDone = false
            var decodeDone = false
            var encodeDone = false
            val span = (untilUs - fromUs).coerceAtLeast(1)
            while (!encodeDone) {
                if (cancelled()) throw ModelJobCancelled()
                if (!inputDone) {
                    val i = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val n = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        // A little past the end, since frames come out of the decoder in display order.
                        if (n < 0 || extractor.sampleTime > untilUs + READ_PAST_US) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                if (!decodeDone) {
                    val o = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (o >= 0) {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val pts = info.presentationTimeUs
                        // Shown at fromUs or later, and starting before untilUs.
                        if (info.size > 0 && pts > fromUs - frameUs && pts < untilUs) {
                            val image = decoder.getOutputImage(o) ?: fail("the decoder gave no picture for the frame at ${pts / 1000} ms.")
                            try {
                                writeFrame(image, pts)
                            } finally {
                                image.close()
                            }
                            progress(((pts - fromUs).toFloat() / span).coerceIn(0f, 0.99f), "Cutting out frame ${frames} of ${input.name}")
                        }
                        decoder.releaseOutputBuffer(o, false)
                        if (eos) {
                            decodeDone = true
                            val e = inputIndex()
                            encoder.queueInputBuffer(e, 0, 0, (lastPts ?: 0L) - (firstPts ?: 0L) + frameUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        }
                    }
                }
                encodeDone = drain(if (decodeDone) TIMEOUT_US else 0L)
            }
        }

        /** An encoder input buffer, draining its output while it has none free (so they can't wait on each other). */
        private fun inputIndex(): Int {
            while (true) {
                if (cancelled()) throw ModelJobCancelled()
                val i = encoder.dequeueInputBuffer(TIMEOUT_US)
                if (i >= 0) return i
                drain(0L)
            }
        }

        /** Writes what the encoder produced; true once it has ended. */
        private fun drain(timeoutUs: Long): Boolean {
            while (true) {
                val o = encoder.dequeueOutputBuffer(info, timeoutUs)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                    }
                    o >= 0 -> {
                        val buf = encoder.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            if (muxTrack < 0) fail("the encoder sent frames before its format.")
                            muxer.writeSampleData(muxTrack, buf, info)
                        }
                        encoder.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                    }
                    else -> return false
                }
            }
        }

        private fun writeFrame(src: Image, pts: Long) {
            if (src.format != ImageFormat.YUV_420_888) fail("the decoder gives frames in format ${src.format}, not 8-bit YUV.")
            val alpha = analyse(src)
            shareSum += alpha.average()
            if (firstPts == null) firstPts = pts
            lastPts = pts
            frames++
            val idx = inputIndex()
            val dst = encoder.getInputImage(idx) ?: fail("the encoder gave no input picture.")
            YuvPack.write(src, dst, size, rotation, alpha, analysisW, analysisH)
            encoder.queueInputBuffer(idx, 0, size.codedWidth * size.codedHeight * 3 / 2, pts - firstPts!!, 0)
        }

        private var analysisW = 0
        private var analysisH = 0

        /** The frame upright and small, through the segmenter: subject alpha, row by row, [analysisW] × [analysisH]. */
        private fun analyse(src: Image): FloatArray {
            val crop = src.cropRect
            val (uw, uh) = PackedAlphaMath.uprightSize(crop.width(), crop.height(), rotation)
            val (aw, ah) = PackedAlphaMath.analysisSize(uw, uh)
            val bmp = analysis?.takeIf { it.width == aw && it.height == ah } ?: Bitmap.createBitmap(aw, ah, Bitmap.Config.ARGB_8888).also {
                analysis?.recycle()
                analysis = it
                pixels = IntArray(aw * ah)
            }
            YuvPack.uprightRgb(src, rotation, aw, ah, pixels)
            bmp.setPixels(pixels, 0, aw, 0, 0, aw, ah)
            val a = segment(bmp)
            if (a.size != aw * ah) fail("the segmenter returned ${a.size} values for a ${aw}×$ah picture.")
            // Refined at the stored picture's upright size, at most WORK_SIDE on the longer side.
            val (pw, ph) = PackedAlphaMath.uprightSize(size.pictureWidth, size.pictureHeight, rotation)
            val (gw, gh) = PackedAlphaMath.analysisSize(pw, ph, MatteRefiner.WORK_SIDE)
            if (guide.size != gw * gh) guide = FloatArray(gw * gh)
            YuvPack.uprightLuma(src, rotation, gw, gh, guide)
            analysisW = gw
            analysisH = gh
            return refiner.refine(a, aw, ah, guide, gw, gh)
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val READ_PAST_US = 500_000L
    }
}

/** Reading and writing 8-bit YUV 4:2:0 [Image]s for the video cut-out (AI-06). */
internal object YuvPack {
    /**
     * Fills [out] (ARGB, [w] × [h]) with the upright frame of [src] turned by [rotation], sampled at the nearest pixel,
     * converted with the BT.709 limited-range matrix.
     */
    fun uprightRgb(src: Image, rotation: Int, w: Int, h: Int, out: IntArray) {
        val crop = src.cropRect
        val (yp, up, vp) = src.planes
        val cw = crop.width()
        val ch = crop.height()
        for (y in 0 until h) for (x in 0 until w) {
            val (cx, cy) = PackedAlphaMath.uprightToCoded((x + 0.5) / w, (y + 0.5) / h, rotation)
            val px = crop.left + (cx * cw).toInt().coerceIn(0, cw - 1)
            val py = crop.top + (cy * ch).toInt().coerceIn(0, ch - 1)
            val yy = (yp.buffer.get(py * yp.rowStride + px * yp.pixelStride).toInt() and 0xFF) - 16
            val u = (up.buffer.get((py / 2) * up.rowStride + (px / 2) * up.pixelStride).toInt() and 0xFF) - 128
            val v = (vp.buffer.get((py / 2) * vp.rowStride + (px / 2) * vp.pixelStride).toInt() and 0xFF) - 128
            val l = 1.1644 * yy
            val r = (l + 1.7927 * v).toInt().coerceIn(0, 255)
            val g = (l - 0.2132 * u - 0.5329 * v).toInt().coerceIn(0, 255)
            val b = (l + 2.1124 * u).toInt().coerceIn(0, 255)
            out[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** Fills [out] ([w] × [h]) with the upright frame's luma, 0..1 (limited range), sampled at the nearest pixel. */
    fun uprightLuma(src: Image, rotation: Int, w: Int, h: Int, out: FloatArray) {
        val crop = src.cropRect
        val yp = src.planes[0]
        val buf = yp.buffer
        val cw = crop.width()
        val ch = crop.height()
        val r = ((rotation % 360) + 360) % 360
        for (y in 0 until h) {
            val uy = (y + 0.5) / h
            for (x in 0 until w) {
                val ux = (x + 0.5) / w
                // As PackedAlphaMath.uprightToCoded, without a Pair per pixel.
                val cx = when (r) { 90 -> uy; 180 -> 1 - ux; 270 -> 1 - uy; else -> ux }
                val cy = when (r) { 90 -> 1 - ux; 180 -> 1 - uy; 270 -> ux; else -> uy }
                val px = crop.left + (cx * cw).toInt().coerceIn(0, cw - 1)
                val py = crop.top + (cy * ch).toInt().coerceIn(0, ch - 1)
                val l = (buf.get(py * yp.rowStride + px * yp.pixelStride).toInt() and 0xFF) - 16
                out[y * w + x] = (l / 219f).coerceIn(0f, 1f)
            }
        }
    }

    /**
     * Writes one packed frame into [dst]: the picture part is [src]'s visible frame (scaled to [size] at the nearest
     * pixel when smaller), the alpha part is [alpha] (upright, [aw] × [ah]) turned back to the stored orientation and
     * sampled bilinearly, as grey.
     */
    fun write(src: Image, dst: Image, size: PackedSize, rotation: Int, alpha: FloatArray, aw: Int, ah: Int) {
        val crop = src.cropRect
        val sw = crop.width()
        val sh = crop.height()
        val pw = size.pictureWidth
        val ph = size.pictureHeight
        val (sy, su, sv) = src.planes
        val (dy, du, dv) = dst.planes
        val mx = if (size.layout == PackedAlpha.RIGHT) pw else 0
        val my = if (size.layout == PackedAlpha.BELOW) ph else 0
        // Picture: luma, then chroma at half size.
        val row = ByteArray(pw)
        for (y in 0 until ph) {
            val srcY = crop.top + (if (ph == sh) y else (y.toLong() * sh / ph).toInt())
            if (pw == sw && sy.pixelStride == 1 && dy.pixelStride == 1) {
                val b = sy.buffer.duplicate()
                b.position(srcY * sy.rowStride + crop.left)
                b.get(row, 0, pw)
                val d = dy.buffer.duplicate()
                d.position(y * dy.rowStride)
                d.put(row, 0, pw)
            } else {
                for (x in 0 until pw) {
                    val srcX = crop.left + (x.toLong() * sw / pw).toInt()
                    dy.buffer.put(y * dy.rowStride + x * dy.pixelStride, sy.buffer.get(srcY * sy.rowStride + srcX * sy.pixelStride))
                }
            }
        }
        for (y in 0 until ph / 2) {
            val srcY = crop.top / 2 + (y.toLong() * sh / ph).toInt()
            for (x in 0 until pw / 2) {
                val srcX = crop.left / 2 + (x.toLong() * sw / pw).toInt()
                du.buffer.put(y * du.rowStride + x * du.pixelStride, su.buffer.get(srcY * su.rowStride + srcX * su.pixelStride))
                dv.buffer.put(y * dv.rowStride + x * dv.pixelStride, sv.buffer.get(srcY * sv.rowStride + srcX * sv.pixelStride))
            }
        }
        // Alpha: grey luma, neutral chroma.
        for (y in 0 until ph) {
            for (x in 0 until pw) {
                val (ux, uy) = PackedAlphaMath.codedToUpright((x + 0.5) / pw, (y + 0.5) / ph, rotation)
                val l = PackedAlphaMath.lumaOf(PackedAlphaMath.sample(alpha, aw, ah, ux, uy))
                dy.buffer.put((my + y) * dy.rowStride + (mx + x) * dy.pixelStride, l.toByte())
            }
        }
        val neutral = 128.toByte()
        for (y in 0 until ph / 2) for (x in 0 until pw / 2) {
            du.buffer.put((my / 2 + y) * du.rowStride + (mx / 2 + x) * du.pixelStride, neutral)
            dv.buffer.put((my / 2 + y) * dv.rowStride + (mx / 2 + x) * dv.pixelStride, neutral)
        }
    }
}
