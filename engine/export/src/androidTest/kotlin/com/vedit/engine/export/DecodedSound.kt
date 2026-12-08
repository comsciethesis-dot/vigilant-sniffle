package com.vedit.engine.export

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteOrder
import kotlin.math.abs

/** Decodes an exported sound track the way a player does: stored timestamps, the platform decoder. */
object DecodedSound {
    /** Time in µs of the first decoded sample whose level passes [threshold], from the selected track of [ex]. */
    fun onsetUs(ex: MediaExtractor, format: MediaFormat, threshold: Float): Long {
        // The decoder lookup takes a copy without a frame rate (findDecoderForFormat refuses one). The
        // emulator crash of run 48050889439 / 48080049060 was here: setString(KEY_FRAME_RATE, null) left a
        // null string in the format, and MediaCodec.configure aborts the process on it in native code
        // ("GetStringUTFChars received NULL jstring"). Never put a null into a MediaFormat.
        val lookup = MediaFormat(format).apply { if (containsKey(MediaFormat.KEY_FRAME_RATE)) removeKey(MediaFormat.KEY_FRAME_RATE) }
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(lookup)
            ?: error("No decoder for ${format.getString(MediaFormat.KEY_MIME)} on this device")
        val codec = MediaCodec.createByCodecName(name)
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    val b = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    b.position(info.offset); b.limit(info.offset + info.size)
                    val s = b.asShortBuffer()
                    var frame = 0
                    while (s.remaining() >= channels) {
                        val v = s.get() / 32768f
                        repeat(channels - 1) { s.get() }
                        if (abs(v) > threshold) return info.presentationTimeUs + frame * 1_000_000L / rate
                        frame++
                    }
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(o, false)
                    if (end) error("No sound above $threshold in the export")
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
    }
}
