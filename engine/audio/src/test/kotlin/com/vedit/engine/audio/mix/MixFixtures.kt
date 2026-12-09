package com.vedit.engine.audio.mix

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.Timeline
import kotlin.math.PI
import kotlin.math.sin

/** A source whose frame `n` (48 kHz, from the source's start) is [signal]`(n)`, as (left, right). */
class FakeSource(private var frame: Long, private val signal: (Long) -> Pair<Float, Float>) : ClipSource {
    var closed = false
    override fun mixInto(out: FloatArray, offset: Int, frames: Int, temp: FloatArray) {
        for (k in 0 until frames) {
            val (l, r) = signal(frame + k)
            out[(offset + k) * 2] += l
            out[(offset + k) * 2 + 1] += r
        }
        frame += frames
    }
    override fun close() { closed = true }
}

/** Opens [FakeSource]s from [signals] by media id (speed 100% only). */
class FakeOpener(private val signals: Map<String, (Long) -> Pair<Float, Float>>) : ClipSourceOpener {
    val opened = mutableListOf<FakeSource>()
    override fun open(item: MediaItem, sourceUs: Long, speedPercent: Int, keepPitch: Boolean): ClipSource =
        FakeSource(AudioTime.sampleAt(sourceUs), signals.getValue(item.id)).also { opened += it }
}

object Signals {
    fun tone(hz: Double, amp: Double): (Long) -> Pair<Float, Float> = { n ->
        val v = (amp * sin(2 * PI * hz * n / 48_000)).toFloat(); v to v
    }
    fun constant(l: Float, r: Float): (Long) -> Pair<Float, Float> = { l to r }
    /** Deterministic white-ish noise at [amp]. */
    fun noise(amp: Double, seed: Long = 7): (Long) -> Pair<Float, Float> = { n ->
        var z = n * -7046029254386353131L + seed
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        val v = ((z ushr 11).toDouble() / (1L shl 53) * 2 - 1) * amp
        v.toFloat() to v.toFloat()
    }
    /** A spoken-like signal: 200 Hz with harmonics, amplitude-modulated at 3 Hz. */
    fun voice(amp: Double): (Long) -> Pair<Float, Float> = { n ->
        val t = n / 48_000.0
        val env = 0.6 + 0.4 * sin(2 * PI * 3 * t)
        var v = 0.0
        for (h in 1..8) v += sin(2 * PI * 200 * h * t) / h
        val s = (amp * env * v / 2.7).toFloat(); s to s
    }
}

fun mediaItem(id: String, type: MediaType = MediaType.AUDIO) = MediaItem(
    id = id, uri = "test://$id", displayName = id, type = type,
    metadata = MediaMetadata(container = "WAV", audioCodec = "audio/raw", durationUs = 600_000_000, sizeBytes = 0),
    fingerprint = Fingerprint(0, 600_000_000, "", ""), importedAtMs = 0,
)

/** Renders [frames] frames of [t] from frame [from] in blocks of [block]. */
fun MixEngine.render(
    t: Timeline,
    media: Map<String, MediaItem>,
    from: Long,
    frames: Int,
    block: Int = 1024,
    masterGainDb: Double = 0.0,
): FloatArray {
    val out = FloatArray(frames * 2)
    val buf = FloatArray(block * 2)
    var done = 0
    while (done < frames) {
        val n = minOf(block, frames - done)
        val f = mix(t, media, emptySet(), masterGainDb, from + done, n, buf)
        check(f.isEmpty()) { f.joinToString { it.reason } }
        System.arraycopy(buf, 0, out, done * 2, n * 2)
        done += n
    }
    return out
}
