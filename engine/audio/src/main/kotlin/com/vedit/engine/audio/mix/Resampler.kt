package com.vedit.engine.audio.mix

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoder PCM to float (AUD-01). Encodings use the values of `android.media.AudioFormat`. */
object Pcm {
    const val ENCODING_PCM_16BIT = 2
    const val ENCODING_PCM_8BIT = 3
    const val ENCODING_PCM_FLOAT = 4
    const val ENCODING_PCM_24BIT_PACKED = 21
    const val ENCODING_PCM_32BIT = 22

    fun bytesPerSample(encoding: Int): Int = when (encoding) {
        ENCODING_PCM_8BIT -> 1
        ENCODING_PCM_16BIT -> 2
        ENCODING_PCM_24BIT_PACKED -> 3
        ENCODING_PCM_FLOAT, ENCODING_PCM_32BIT -> 4
        else -> throw IllegalArgumentException("PCM encoding $encoding is not supported")
    }

    /** Reads every whole sample left in [src] into [dst] as floats in -1..1. Returns the sample count. */
    fun toFloat(src: ByteBuffer, encoding: Int, dst: FloatArray): Int {
        val b = src.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val n = minOf(b.remaining() / bytesPerSample(encoding), dst.size)
        for (i in 0 until n) {
            dst[i] = when (encoding) {
                ENCODING_PCM_16BIT -> b.short / 32768f
                ENCODING_PCM_8BIT -> ((b.get().toInt() and 0xFF) - 128) / 128f
                ENCODING_PCM_FLOAT -> b.float
                ENCODING_PCM_32BIT -> (b.int / 2147483648.0).toFloat()
                else -> {
                    val v = (b.get().toInt() and 0xFF) or ((b.get().toInt() and 0xFF) shl 8) or (b.get().toInt() shl 16)
                    v / 8388608f
                }
            }
        }
        return n
    }
}

/** Streaming conversion of decoded PCM (any rate, any channel count) to 48 kHz stereo float. */
interface StereoResampler {
    /** Adds [count] interleaved input frames from [input]. */
    fun push(input: FloatArray, count: Int)

    /** Writes up to [max] 48 kHz stereo frames into [out] from frame [outFrame]. Returns how many. */
    fun pull(out: FloatArray, outFrame: Int, max: Int): Int

    /** No more input: lets the last input frames come out (a filter's tail). */
    fun endOfInput() = Unit
}

/**
 * Folds input frame [i] of [input] ([channels] interleaved, Android's channel order) to stereo (AUD-06): mono to
 * both sides at full level, stereo as it is, and more channels by the standard ITU-R BS.775 / ATSC A/52 downmix
 * ([Downmix]): front left and right as they are, centre and surrounds at −3 dB to their side(s), LFE left out.
 */
internal inline fun foldToStereo(input: FloatArray, i: Int, channels: Int, write: (Float, Float) -> Unit) {
    val base = i * channels
    when (channels) {
        1 -> write(input[base], input[base])
        2 -> write(input[base], input[base + 1])
        else -> {
            val m = Downmix.matrix(channels)
            var l = 0f
            var r = 0f
            for (c in 0 until minOf(channels, m.left.size)) {
                val v = input[base + c]
                l += v * m.left[c]
                r += v * m.right[c]
            }
            write(l, r)
        }
    }
}

internal const val CENTRE_GAIN = 0.70710677f

/**
 * Multichannel to stereo (AUD-06). Channel order by count is Android's (`AudioFormat` channel masks, which
 * MediaCodec decoders follow): 3 = L R C, 4 = L R Ls Rs (quad), 5 = L R C Ls Rs, 6 = 5.1 (L R C LFE Ls Rs),
 * 7 = 6.1 (+ back centre), 8 = 7.1 (L R C LFE Ls Rs Lss Rss). Coefficients are the ITU-R BS.775 / ATSC A/52
 * defaults with centre and surround levels of −3 dB: Lo = L + 0.707 C + 0.707 Ls (+ 0.707 Lss + 0.5 Cs), and the
 * same for Ro; LFE is dropped. A signal in one front speaker keeps its level; the centre comes out at −3 dB in each
 * side, which keeps its power. The sum is not scaled down; the mixer's clipper catches the rare over (Part B adds a
 * limiter). Channels past the eighth are left out.
 */
object Downmix {
    class Matrix(val left: FloatArray, val right: FloatArray)

    private const val H = CENTRE_GAIN
    private const val B = 0.5f
    private val tables: Map<Int, Matrix> = mapOf(
        3 to Matrix(floatArrayOf(1f, 0f, H), floatArrayOf(0f, 1f, H)),
        4 to Matrix(floatArrayOf(1f, 0f, H, 0f), floatArrayOf(0f, 1f, 0f, H)),
        5 to Matrix(floatArrayOf(1f, 0f, H, H, 0f), floatArrayOf(0f, 1f, H, 0f, H)),
        6 to Matrix(floatArrayOf(1f, 0f, H, 0f, H, 0f), floatArrayOf(0f, 1f, H, 0f, 0f, H)),
        7 to Matrix(floatArrayOf(1f, 0f, H, 0f, H, 0f, B), floatArrayOf(0f, 1f, H, 0f, 0f, H, B)),
        8 to Matrix(floatArrayOf(1f, 0f, H, 0f, H, 0f, H, 0f), floatArrayOf(0f, 1f, H, 0f, 0f, H, 0f, H)),
    )

    fun matrix(channels: Int): Matrix = tables[channels.coerceAtMost(8)] ?: tables.getValue(8)
}

/**
 * Linear-interpolation resampler (AUD-01). Since M4 Part A both preview and export use [SincResampler]; this
 * one is kept for varispeed tests and as a cheap reference. Channels are folded to stereo by [foldToStereo].
 */
class Resampler(private val inputRate: Int, private val inputChannels: Int) : StereoResampler {
    init {
        require(inputRate > 0 && inputChannels > 0) { "Bad input format: $inputRate Hz, $inputChannels channels" }
    }

    private val step = inputRate.toDouble() / AudioTime.SAMPLE_RATE
    private var buffer = FloatArray(8192) // stereo frames waiting to be read
    private var frames = 0
    private var pos = 0.0 // read position in [buffer] frames

    /** Frames of input that can still be read as output. */
    val pendingOutputFrames: Int
        get() {
            var n = 0
            var p = pos
            while (canRead(p)) { n++; p += step }
            return n
        }

    override fun push(input: FloatArray, count: Int) {
        ensure(frames + count)
        for (i in 0 until count) {
            val o = (frames + i) * 2
            foldToStereo(input, i, inputChannels) { l, r -> buffer[o] = l; buffer[o + 1] = r }
        }
        frames += count
    }

    override fun pull(out: FloatArray, outFrame: Int, max: Int): Int {
        var n = 0
        while (n < max && canRead(pos)) {
            val i = pos.toInt()
            val frac = (pos - i).toFloat()
            val o = (outFrame + n) * 2
            if (frac == 0f) {
                out[o] = buffer[i * 2]
                out[o + 1] = buffer[i * 2 + 1]
            } else {
                out[o] = buffer[i * 2] + (buffer[i * 2 + 2] - buffer[i * 2]) * frac
                out[o + 1] = buffer[i * 2 + 1] + (buffer[i * 2 + 3] - buffer[i * 2 + 1]) * frac
            }
            n++
            pos += step
        }
        compact()
        return n
    }

    private fun canRead(p: Double): Boolean {
        val i = p.toInt()
        return if (p == i.toDouble()) i < frames else i + 1 < frames
    }

    /** Drops frames that have been fully read, so the buffer doesn't grow during long playback. */
    private fun compact() {
        val drop = minOf(pos.toInt(), frames)
        if (drop <= 0) return
        System.arraycopy(buffer, drop * 2, buffer, 0, (frames - drop) * 2)
        frames -= drop
        pos -= drop
    }

    private fun ensure(capacityFrames: Int) {
        if (capacityFrames * 2 <= buffer.size) return
        buffer = buffer.copyOf(maxOf(capacityFrames * 2, buffer.size * 2))
    }
}
