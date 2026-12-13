package com.vedit.core.model.ai

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * MediaPipe's 33 body points (FX-16), in the order the Pose Landmarker reports them. "Left" and "right" are the
 * person's own sides.
 */
object PoseLandmarks {
    const val COUNT = 33
    const val NOSE = 0
    const val LEFT_EYE = 2
    const val RIGHT_EYE = 5
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13
    const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15
    const val RIGHT_WRIST = 16
    const val LEFT_INDEX = 19
    const val RIGHT_INDEX = 20
    const val LEFT_HIP = 23
    const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25
    const val RIGHT_KNEE = 26
    const val LEFT_ANKLE = 27
    const val RIGHT_ANKLE = 28
    const val LEFT_FOOT = 31
    const val RIGHT_FOOT = 32
}

/**
 * Where the person's 33 body points are in each analysed frame of a video (FX-16), tracked once by the Pose Landmarker
 * when a pose effect is applied and kept in a file next to the project's other generated files. Times are the
 * source video's times in microseconds, ascending. Points are fractions of the upright picture (0..1, y down; a point
 * may lie a little outside when a hand leaves the frame), stored in ten-thousandths; visibility is 0..100. A frame
 * where nobody was found is not stored. Pure and immutable after construction.
 */
class PoseTrack(
    val timesUs: LongArray,
    /** x of point k in frame i at `i * 33 + k`, in ten-thousandths of the picture's width. */
    val xs: ShortArray,
    val ys: ShortArray,
    /** Visibility (how sure the model is that the point is seen), 0..100. */
    val visibility: ByteArray,
) {
    init {
        val n = timesUs.size * PoseLandmarks.COUNT
        require(xs.size == n && ys.size == n && visibility.size == n) { "Pose track sizes don't match ${timesUs.size} frames" }
        for (i in 1 until timesUs.size) require(timesUs[i] > timesUs[i - 1]) { "Pose track times must ascend" }
    }

    val frames: Int get() = timesUs.size

    /**
     * Fills [out] (`33 × 3`: x, y as fractions of the picture, visibility 0..1) with the pose at source time [sourceUs]:
     * between two analysed frames at most [MAX_GAP_US] apart it is blended, near one frame (within [HOLD_US]) it is
     * that frame. Returns false, leaving [out] alone, where no person was tracked: pose effects draw nothing there.
     */
    fun at(sourceUs: Long, out: FloatArray): Boolean {
        require(out.size >= PoseLandmarks.COUNT * 3)
        val n = timesUs.size
        if (n == 0) return false
        var lo = 0
        var hi = n - 1
        // The last frame at or before sourceUs.
        if (sourceUs < timesUs[0]) hi = -1 else {
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (timesUs[mid] <= sourceUs) lo = mid else hi = mid - 1
            }
        }
        val a = hi
        val b = a + 1
        if (a >= 0 && b < n && timesUs[b] - timesUs[a] <= MAX_GAP_US) {
            val f = ((sourceUs - timesUs[a]).toDouble() / (timesUs[b] - timesUs[a])).toFloat()
            for (k in 0 until PoseLandmarks.COUNT) {
                val i = a * PoseLandmarks.COUNT + k
                val j = b * PoseLandmarks.COUNT + k
                out[k * 3] = (xs[i] + (xs[j] - xs[i]) * f) / SCALE
                out[k * 3 + 1] = (ys[i] + (ys[j] - ys[i]) * f) / SCALE
                out[k * 3 + 2] = (visibility[i] + (visibility[j] - visibility[i]) * f) / 100f
            }
            return true
        }
        val near = when {
            a >= 0 && sourceUs - timesUs[a] <= HOLD_US -> a
            b < n && timesUs[b] - sourceUs <= HOLD_US -> b
            else -> return false
        }
        for (k in 0 until PoseLandmarks.COUNT) {
            val i = near * PoseLandmarks.COUNT + k
            out[k * 3] = xs[i] / SCALE
            out[k * 3 + 1] = ys[i] / SCALE
            out[k * 3 + 2] = visibility[i] / 100f
        }
        return true
    }

    companion object {
        const val SCALE = 10_000f
        /** Two analysed frames further apart than this are not blended (the person was lost in between). */
        const val MAX_GAP_US = 150_000L
        /** How far from an analysed frame its pose still shows, at the ends of a tracked stretch. */
        const val HOLD_US = 50_000L

        /** A point as stored: fractions to ten-thousandths, kept within the range a Short holds. */
        fun quantize(v: Float): Short = Math.round(v * SCALE).coerceIn(-32_000, 32_000).toShort()
    }
}

/**
 * The file format of a [PoseTrack] (FX-16): "VPOS", version 1, the point count (33), the frame count, then for each
 * frame its time and its points (x, y as shorts, visibility as a byte). Big-endian. [decode] refuses anything else
 * with an [IOException] whose message says why.
 */
object PoseTrackCodec {
    private const val MAGIC = 0x56504F53 // "VPOS"
    private const val VERSION = 1

    fun encode(t: PoseTrack): ByteArray {
        val bytes = ByteArrayOutputStream(16 + t.frames * (8 + PoseLandmarks.COUNT * 5))
        DataOutputStream(bytes).use { o ->
            o.writeInt(MAGIC)
            o.writeInt(VERSION)
            o.writeInt(PoseLandmarks.COUNT)
            o.writeInt(t.frames)
            for (f in 0 until t.frames) {
                o.writeLong(t.timesUs[f])
                for (k in 0 until PoseLandmarks.COUNT) {
                    val i = f * PoseLandmarks.COUNT + k
                    o.writeShort(t.xs[i].toInt())
                    o.writeShort(t.ys[i].toInt())
                    o.writeByte(t.visibility[i].toInt())
                }
            }
        }
        return bytes.toByteArray()
    }

    fun decode(data: ByteArray): PoseTrack {
        val i = DataInputStream(data.inputStream())
        try {
            if (i.readInt() != MAGIC) throw IOException("not a pose track file")
            val version = i.readInt()
            if (version != VERSION) throw IOException("pose track version $version is not supported")
            val points = i.readInt()
            if (points != PoseLandmarks.COUNT) throw IOException("pose track has $points points, expected ${PoseLandmarks.COUNT}")
            val frames = i.readInt()
            val need = 16L + frames.toLong() * (8 + PoseLandmarks.COUNT * 5)
            if (frames < 0 || need != data.size.toLong()) throw IOException("pose track is ${data.size} bytes, expected $need")
            val times = LongArray(frames)
            val n = frames * PoseLandmarks.COUNT
            val xs = ShortArray(n)
            val ys = ShortArray(n)
            val vis = ByteArray(n)
            for (f in 0 until frames) {
                times[f] = i.readLong()
                for (k in 0 until PoseLandmarks.COUNT) {
                    val j = f * PoseLandmarks.COUNT + k
                    xs[j] = i.readShort()
                    ys[j] = i.readShort()
                    vis[j] = i.readByte()
                }
            }
            return try {
                PoseTrack(times, xs, ys, vis)
            } catch (e: IllegalArgumentException) {
                throw IOException(e.message ?: "pose track is damaged")
            }
        } catch (e: java.io.EOFException) {
            throw IOException("pose track file is cut short")
        }
    }
}
