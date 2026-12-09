package com.vedit.engine.audio.decode

import android.content.ContentResolver
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.vedit.engine.audio.mix.ClipSource
import com.vedit.engine.audio.mix.Pcm
import com.vedit.engine.audio.mix.SincResampler
import com.vedit.engine.audio.mix.StereoResampler
import java.io.IOException

/**
 * Streams one clip's sound as 48 kHz stereo float (AUD-01): MediaExtractor feeds a MediaCodec decoder
 * (the file's audio track, also for videos), the PCM is converted to float and resampled. Starts at
 * source time [startSourceUs], sample-exact; after the end of the file it returns silence.
 * Nothing is ever loaded whole: the decoder streams a few buffers at a time.
 */
class AudioClipReader(
    resolver: ContentResolver,
    uri: Uri,
    startSourceUs: Long,
    /** The windowed sinc ([SincResampler]) for preview and export (M4 Part A). */
    private val resamplerFor: (rate: Int, channels: Int) -> StereoResampler = ::SincResampler,
) : ClipSource {
    private val pfd: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("The file could not be opened.")
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private var resampler: StereoResampler? = null
    private var flushed = false
    private var encoding = Pcm.ENCODING_PCM_16BIT
    private var channels = 0
    private var sampleRate = 0
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false
    /** Source time before which decoded audio is dropped, to start exactly at the requested time. */
    private var skipUntilUs = startSourceUs
    private var scratch = FloatArray(16_384)

    init {
        try {
            extractor.setDataSource(pfd.fileDescriptor)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("The file has no audio track.")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format)
                ?: throw IOException("This device has no decoder for ${format.getString(MediaFormat.KEY_MIME)}.")
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            codec = MediaCodec.createByCodecName(name)
            codec.configure(format, null, null, 0)
            codec.start()
            extractor.seekTo(startSourceUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        } catch (e: Exception) {
            extractor.release()
            pfd.close()
            throw if (e is IOException) e else IOException(e.message ?: e.javaClass.simpleName, e)
        }
    }

    /** Fills [frames] stereo frames of [out] from frame [offset] (adding to what is there, for mixing). */
    override fun mixInto(out: FloatArray, offset: Int, frames: Int, temp: FloatArray) {
        var done = 0
        val deadline = System.nanoTime() + STALL_LIMIT_NS
        while (done < frames) {
            val r = resampler
            val got = r?.pull(temp, 0, frames - done) ?: 0
            for (i in 0 until got * 2) out[(offset + done) * 2 + i] += temp[i]
            done += got
            if (done >= frames) break
            if (outputDone) {
                // Let the resampler's tail out once; after that the rest stays silent.
                if (!flushed) { flushed = true; r?.endOfInput(); continue }
                break
            }
            decodeSome()
            if (System.nanoTime() > deadline) throw IOException("The audio decoder stopped producing sound.")
        }
    }

    private fun decodeSome() {
        if (!inputDone) {
            val index = codec.dequeueInputBuffer(TIMEOUT_US)
            if (index >= 0) {
                val buffer = codec.getInputBuffer(index)!!
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) {
                    codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }
        }
        val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
        when {
            index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                val f = codec.outputFormat
                sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                encoding = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) f.getInteger(MediaFormat.KEY_PCM_ENCODING) else Pcm.ENCODING_PCM_16BIT
                resampler = null
            }
            index >= 0 -> {
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                if (info.size > 0) {
                    val buffer = codec.getOutputBuffer(index)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val samples = info.size / Pcm.bytesPerSample(encoding)
                    if (scratch.size < samples) scratch = FloatArray(samples)
                    Pcm.toFloat(buffer, encoding, scratch)
                    var firstFrame = 0
                    val totalFrames = samples / channels
                    if (info.presentationTimeUs < skipUntilUs) {
                        val skip = (skipUntilUs - info.presentationTimeUs) * sampleRate / 1_000_000
                        firstFrame = skip.coerceAtMost(totalFrames.toLong()).toInt()
                    }
                    if (firstFrame < totalFrames) {
                        val r = resampler ?: resamplerFor(sampleRate, channels).also { resampler = it }
                        val chunk = if (firstFrame == 0) scratch else scratch.copyOfRange(firstFrame * channels, totalFrames * channels)
                        r.push(chunk, totalFrames - firstFrame)
                        skipUntilUs = Long.MIN_VALUE
                    }
                }
                codec.releaseOutputBuffer(index, false)
            }
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { extractor.release() }
        runCatching { pfd.close() }
    }

    private companion object {
        const val TIMEOUT_US = 2_000L
        const val STALL_LIMIT_NS = 2_000_000_000L
    }
}
