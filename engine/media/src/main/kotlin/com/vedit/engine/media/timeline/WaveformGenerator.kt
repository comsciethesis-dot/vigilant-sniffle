package com.vedit.engine.media.timeline

import android.content.ContentResolver
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.vedit.core.model.VLog
import java.io.IOException
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

/**
 * Decodes the first audio track of a file with [MediaExtractor] and [MediaCodec] and reduces it to
 * waveform peaks (MED-15). Audio is streamed buffer by buffer; the file is never loaded into memory.
 * Runs on the caller's thread: call it from a background dispatcher.
 */
class WaveformGenerator(private val resolver: ContentResolver) {

    /** Throws [IOException] with a readable reason if the audio cannot be decoded on this device. */
    fun generate(uri: Uri, isCancelled: () -> Boolean = { false }): Waveform {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val pfd = resolver.openFileDescriptor(uri, "r") ?: throw IOException("The file could not be opened.")
            pfd.use { extractor.setDataSource(it.fileDescriptor) }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("The file has no audio track.")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format)
                ?: throw IOException("This device has no decoder for $mime audio.")
            codec = MediaCodec.createByCodecName(name)
            codec.configure(format, null, null, 0)
            codec.start()
            val acc = WaveformAccumulator()
            acc.setFormat(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            decodeLoop(extractor, codec, acc, isCancelled)
            return acc.finish()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            VLog.w(TAG, "Waveform decode failed for $uri", e)
            throw IOException("The audio could not be decoded: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            extractor.release()
        }
    }

    private fun decodeLoop(extractor: MediaExtractor, codec: MediaCodec, acc: WaveformAccumulator, isCancelled: () -> Boolean) {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var floatPcm = false
        var shorts = ShortArray(0)
        var floats = FloatArray(0)
        var idleLoops = 0
        while (true) {
            if (isCancelled()) throw CancellationException("waveform cancelled")
            if (!inputDone) {
                val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val buffer = codec.getInputBuffer(inIndex)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime.coerceAtLeast(0), 0)
                        extractor.advance()
                    }
                }
            }
            val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    acc.setFormat(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                    floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                outIndex >= 0 -> {
                    idleLoops = 0
                    val buffer = codec.getOutputBuffer(outIndex)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val ordered = buffer.slice().order(ByteOrder.nativeOrder())
                    if (floatPcm) {
                        val fb = ordered.asFloatBuffer()
                        val n = fb.remaining()
                        if (floats.size < n) floats = FloatArray(n)
                        fb.get(floats, 0, n)
                        acc.addFloat(floats, n)
                    } else {
                        val sb = ordered.asShortBuffer()
                        val n = sb.remaining()
                        if (shorts.size < n) shorts = ShortArray(n)
                        sb.get(shorts, 0, n)
                        acc.addPcm16(shorts, n)
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                else -> if (inputDone && ++idleLoops > MAX_IDLE_LOOPS) {
                    throw IOException("The audio decoder stopped producing output before the end of the file.")
                }
            }
        }
    }

    private companion object {
        const val TAG = "Waveform"
        const val TIMEOUT_US = 10_000L
        const val MAX_IDLE_LOOPS = 500 // 5 s without output after the input ended
    }
}
