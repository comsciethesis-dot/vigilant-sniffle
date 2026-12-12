package com.vedit.engine.audio.mix

import com.vedit.core.model.MediaItem
import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.timeline.Clip
import com.vedit.engine.audio.dsp.ClipChain
import com.vedit.engine.audio.dsp.PitchShifter
import com.vedit.engine.audio.dsp.SoundRing
import kotlin.math.exp

/** One audible clip in the mix program: where it sounds, how long its effects ring on, and whether it ducks the others. */
class MixEntry(
    val clip: Clip,
    val item: MediaItem,
    /** A new voice (and reader) whenever the clip's place in its source or on the timeline changes. */
    val key: String,
    val startFrame: Long,
    val endFrame: Long,
    /** Frames the clip's echo and reverb keep sounding after it ends. */
    val tailFrames: Int,
    /** Frames of input its effects need to reach the state they would have had from the clip's start. */
    val memoryFrames: Int,
) {
    val effects: AudioEffects get() = clip.effects
    val ducks: Boolean get() = clip.effects.ducking
    val activeTo: Long get() = endFrame + tailFrames
}

/**
 * One clip's sound inside the mixer (M4 Part B): its input by frame number ([SoundRing]) with its channel mode
 * applied, then the pitch stage, the tone stages ([ClipChain.tone]), the volume, fades and keyframes, then the space
 * stages ([ClipChain.space]) whose tails ring on after the clip ends. Blocks are rendered in order; state carries from
 * block to block. A clip that ducks also measures its own level here (AUD-11). Voices are pooled by the mixer, so
 * steady-state rendering allocates nothing.
 */
internal class Voice(private val opener: ClipSourceOpener) : AutoCloseable {
    lateinit var entry: MixEntry
    private val ring = SoundRing()
    private var source: ClipSource? = null
    private val chain = ClipChain()
    private var chainUsed = false
    /** The next frame this voice will render. */
    var nextFrame = 0L
        private set
    /** Marks voices still in the program during a mix pass. */
    var seen = false
    private var fill = FloatArray(0)
    private var temp = FloatArray(0)
    // Ducking detector (AUD-11): mean square of the voice as heard (before its echo and reverb), and how long it
    // still counts as speaking.
    private var duckMs = 0.0
    private var holdLeft = 0

    /** Starts this (pooled) voice for [e] at frame [firstFrame]. */
    fun start(e: MixEntry, firstFrame: Long, blockFrames: Int) {
        entry = e
        ring.reset(firstFrame)
        nextFrame = firstFrame
        if (chainUsed) { chain.reset(); chainUsed = false }
        duckMs = 0.0
        holdLeft = 0
        ensure(blockFrames)
    }

    /**
     * Renders frames [from] … `from + frames` into [out] (from frame 0, overwriting; at most the block size given to
     * [start]). A clip that ducks lowers [duckTarget] (dB by frame) to its ducking amount wherever it is speaking.
     */
    fun render(from: Long, frames: Int, out: FloatArray, duckTarget: FloatArray?) {
        check(from == nextFrame) { "voice ${entry.key} renders out of order" }
        val e = entry
        val fx = e.effects
        val useChain = !fx.isNeutral || chainUsed
        if (useChain) { chain.configure(fx); chainUsed = true }
        val inClip = from < e.endFrame && from + frames > e.startFrame
        if (inClip || (useChain && chain.pitch.active && from + frames + PitchShifter.READ_AHEAD > e.startFrame && from < e.endFrame)) {
            fillUntil(from + frames + if (useChain && chain.pitch.active) PitchShifter.READ_AHEAD else 0)
        }
        if (inClip) {
            if (useChain && chain.pitch.active) {
                chain.pitch.process(ring, e.startFrame, from - e.startFrame, out, 0, frames)
            } else {
                for (k in 0 until frames) { out[k * 2] = ring.left(from + k); out[k * 2 + 1] = ring.right(from + k) }
            }
            // Outside the clip there is no dry sound, only the tails.
            val a = (e.startFrame - from).coerceIn(0, frames.toLong()).toInt()
            val b = (e.endFrame - from).coerceIn(0, frames.toLong()).toInt()
            if (a > 0) java.util.Arrays.fill(out, 0, a * 2, 0f)
            if (b < frames) java.util.Arrays.fill(out, b * 2, frames * 2, 0f)
            if (useChain) chain.tone(out, frames, from - e.startFrame)
            applyGain(e.clip, from, frames, out)
        } else {
            java.util.Arrays.fill(out, 0, frames * 2, 0f)
        }
        if (e.ducks) detect(out, frames, duckTarget, fx.duckingDb.toFloat())
        if (useChain) chain.space(out, frames)
        nextFrame = from + frames
    }

    /** Appends the clip's input to the ring up to frame [until]: silence outside the clip, its source inside. */
    private fun fillUntil(until: Long) {
        val e = entry
        while (ring.to < until) {
            val p = ring.to
            val n = minOf(until - p, (fill.size / 2).toLong()).toInt()
            java.util.Arrays.fill(fill, 0, n * 2, 0f)
            val a = maxOf(p, e.startFrame)
            val b = minOf(p + n, e.endFrame)
            if (a < b) {
                val at = AudioTime.timeOf(a).coerceAtLeast(e.clip.startUs)
                val src = source ?: opener.open(e.item, e.clip.sourceTimeAt(at), SoundSpeed.of(e.clip, at - e.clip.startUs), e.clip.keepPitch)
                    .also { source = it }
                src.mixInto(fill, (a - p).toInt(), (b - a).toInt(), temp)
                val mode = e.clip.channels
                for (k in (a - p).toInt() until (b - p).toInt()) {
                    mode.map(fill[k * 2], fill[k * 2 + 1]) { l, r -> fill[k * 2] = l; fill[k * 2 + 1] = r }
                }
            }
            ring.append(fill, n)
        }
    }

    /**
     * Volume, volume keyframes and fades ([Clip.gainAt]) at every [STEP]th frame of the timeline, in a straight line
     * between (as in Part A), so the result doesn't depend on how the sound is cut into blocks.
     */
    private fun applyGain(clip: Clip, from: Long, frames: Int, out: FloatArray) {
        var k = 0
        while (k < frames) {
            val f = from + k
            val stepStart = Math.floorDiv(f, STEP.toLong()) * STEP
            val n = minOf(frames - k, (stepStart + STEP - f).toInt())
            val g0 = clip.gainAt(AudioTime.timeOf(stepStart))
            val g1 = clip.gainAt(AudioTime.timeOf(stepStart + STEP))
            if (g0 == 1.0 && g1 == 1.0) { k += n; continue }
            for (j in 0 until n) {
                val g = (g0 + (g1 - g0) * (f + j - stepStart) / STEP).toFloat()
                out[(k + j) * 2] *= g
                out[(k + j) * 2 + 1] *= g
            }
            k += n
        }
    }

    private fun detect(out: FloatArray, frames: Int, duckTarget: FloatArray?, amountDb: Float) {
        for (k in 0 until frames) {
            val l = out[k * 2].toDouble(); val r = out[k * 2 + 1].toDouble()
            duckMs += (0.5 * (l * l + r * r) - duckMs) * DETECT
            if (duckMs > SPEAKING_MS) holdLeft = HOLD_FRAMES else if (holdLeft > 0) holdLeft--
            if (holdLeft > 0 && duckTarget != null && amountDb < duckTarget[k]) duckTarget[k] = amountDb
        }
    }

    private fun ensure(frames: Int) {
        if (fill.size >= frames * 2) return
        fill = FloatArray(frames * 2)
        temp = FloatArray(frames * 2)
        chain.ensureBlock(frames)
    }

    /** Ends the voice: closes its reader. The voice can be started again. */
    override fun close() {
        source?.close()
        source = null
    }

    companion object {
        const val STEP = 64
        /** A ducking voice counts as speaking above −45 dBFS (mean square over 15 ms), and for [HOLD_FRAMES] after. */
        private const val SPEAKING_MS = 3.1623e-5
        /** 600 ms: short pauses between words keep the music down; longer ones let it come back. */
        const val HOLD_FRAMES = 28_800
        private val DETECT = 1 - exp(-1.0 / (0.015 * 48_000))
    }
}
