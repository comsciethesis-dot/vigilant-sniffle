package com.vedit.engine.audio.mix

import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.transition.TransitionAudio
import com.vedit.engine.audio.dsp.ClipChain
import com.vedit.engine.audio.dsp.MasterLimiter
import java.io.IOException
import kotlin.math.exp
import kotlin.math.pow

/** A clip's sound failed; the mixer has dropped it for this playback or export. */
class ClipFailure(val mediaId: String, val displayName: String, val reason: String)

/**
 * The mixer's core (AUD-01, M4 Part B), the one place the timeline's sound is made, for preview and export alike
 * (CLAUDE.md "Audio"). Pure Kotlin; clip sound comes from a [ClipSourceOpener].
 *
 * For each block it renders every audible clip ([AudioMixPlan.Rules]) through its own effect chain ([Voice]), lowers
 * the other sounds under clips that duck (AUD-11), applies the master gain (export loudness, AUD-10) and the master
 * limiter (AUD-09, −1 dBFS). The limiter looks [MasterLimiter.LOOKAHEAD] frames ahead, so the program is made that
 * far ahead of what is returned. Echo and reverb tails ring on after their clip ends.
 *
 * Seeking (any block that doesn't follow the previous one): every state is rebuilt by pre-rolling, so playback
 * started in the middle sounds as the export does at that moment. The whole program is pre-rolled [PREROLL]
 * (limiter, ducking), and each clip already sounding is pre-rolled further by its effects' memory.
 *
 * With [measure], the master gain and the limiter are left out and nothing is delayed: the program as it is, for
 * measuring loudness. Not thread-safe: one thread mixes. After its voices are warm, mixing allocates nothing.
 */
class MixEngine(private val opener: ClipSourceOpener, private val measure: Boolean = false) : AutoCloseable {
    private val limiter = MasterLimiter()
    private val probe = ClipChain()
    private var program: Array<MixEntry> = emptyArray()
    private var programFor: Timeline? = null
    private var programUnavailable: Set<String>? = null
    private var programSkip: Set<String>? = null
    private var programDucks = false
    private val voices = ArrayList<Voice>()
    private val pool = ArrayList<Voice>()
    private var nextOut = Long.MIN_VALUE
    /** Next program frame to render (`nextOut + delay`). */
    private var pos = 0L
    private val delay = if (measure) 0 else MasterLimiter.LOOKAHEAD
    private val bus = FloatArray(CHUNK * 2)
    private val ducked = FloatArray(CHUNK * 2)
    private val voiceOut = FloatArray(CHUNK * 2)
    private val duckTarget = FloatArray(CHUNK)
    private val discard = FloatArray(CHUNK * 2)
    private var duckDb = 0.0
    private var failed: MutableSet<String>? = null
    private var failures: MutableList<ClipFailure>? = null

    /**
     * Writes the mix of [timeline] for [frames] frames starting at 48 kHz frame [firstSample] into [out] (from frame
     * 0, overwriting). Media in [unavailable] or [skip] is left out. Returns the clips that failed in this block.
     */
    fun mix(
        timeline: Timeline,
        media: Map<String, MediaItem>,
        unavailable: Set<String>,
        masterGainDb: Double,
        firstSample: Long,
        frames: Int,
        out: FloatArray,
        skip: Set<String> = emptySet(),
    ): List<ClipFailure> {
        failures = null
        updateProgram(timeline, media, unavailable, skip)
        if (firstSample != nextOut) seek(firstSample)
        val gain = if (measure) 1f else 10.0.pow(masterGainDb / 20).toFloat()
        var done = 0
        while (done < frames) {
            val n = minOf(CHUNK, frames - done)
            renderProgram(n, gain)
            if (measure) System.arraycopy(bus, 0, out, done * 2, n * 2)
            else limiter.process(bus, 0, out, done, n)
            done += n
        }
        nextOut = firstSample + frames
        return failures ?: emptyList()
    }

    private fun seek(firstSample: Long) {
        for (i in voices.indices) release(voices[i])
        voices.clear()
        limiter.reset()
        duckDb = 0.0
        val pre = if (programDucks) DUCK_PREROLL else PREROLL
        pos = firstSample + delay - pre
        // Clips already sounding at the pre-roll's start begin earlier still, by their own memory.
        for (e in program) if (e.startFrame < pos && e.activeTo > pos && e.item.id !in (failed ?: emptySet())) startVoice(e, pos)
        while (pos < firstSample + delay) {
            val n = minOf(CHUNK.toLong(), firstSample + delay - pos).toInt()
            renderProgram(n, 1f)
            if (!measure) limiter.process(bus, 0, discard, 0, n)
        }
    }

    /** Renders program frames `pos … pos + n` into [bus], times [gain], and advances [pos]. */
    private fun renderProgram(n: Int, gain: Float) {
        val from = pos
        // Voices for clips that start sounding in this chunk; ended or removed voices go back to the pool.
        for (e in program) {
            if (e.startFrame < from + n && e.activeTo > from && findVoice(e.key) == null && !isFailed(e)) startVoice(e, from)
        }
        var i = voices.size - 1
        while (i >= 0) {
            val v = voices[i]
            if (!v.seen || v.entry.activeTo <= from) { release(v); voices.removeAt(i) }
            i--
        }
        java.util.Arrays.fill(bus, 0, n * 2, 0f)
        java.util.Arrays.fill(ducked, 0, n * 2, 0f)
        java.util.Arrays.fill(duckTarget, 0, n, 0f)
        // Clips that duck first: they set how far the others go down, and are never ducked themselves.
        var anyOther = false
        for (i in voices.indices) {
            val v = voices[i]
            if (!v.entry.ducks) { anyOther = true; continue }
            if (renderVoice(v, from, n, duckTarget)) addInto(bus, voiceOut, n)
        }
        if (anyOther) {
            for (i in voices.indices) {
                val v = voices[i]
                if (!v.entry.ducks && renderVoice(v, from, n, null)) addInto(ducked, voiceOut, n)
            }
        }
        if (programDucks || duckDb != 0.0) {
            for (k in 0 until n) {
                val target = duckTarget[k].toDouble()
                duckDb += (target - duckDb) * if (target < duckDb) DUCK_ATTACK else DUCK_RELEASE
                if (duckDb > -0.001 && target == 0.0) duckDb = 0.0
                val g = if (duckDb == 0.0) 1f else 10.0.pow(duckDb / 20).toFloat()
                bus[k * 2] += ducked[k * 2] * g
                bus[k * 2 + 1] += ducked[k * 2 + 1] * g
            }
        } else {
            addInto(bus, ducked, n)
        }
        if (gain != 1f) for (k in 0 until n * 2) bus[k] *= gain
        for (k in 0 until n * 2) if (bus[k].isNaN()) bus[k] = 0f
        pos = from + n
        for (i in voices.indices) voices[i].seen = false
        markProgramVoices()
    }

    private fun renderVoice(v: Voice, from: Long, n: Int, target: FloatArray?): Boolean = try {
        v.render(from, n, voiceOut, target)
        true
    } catch (e: IOException) {
        fail(v.entry, e.message ?: "It could not be decoded.")
        v.seen = false
        false
    }

    private fun addInto(dst: FloatArray, src: FloatArray, n: Int) { for (k in 0 until n * 2) dst[k] += src[k] }

    /**
     * A new voice for [e], ready to render frame [at]. A clip already under way is pre-rolled from up to its effects'
     * memory before [at] (output dropped), so its echo, reverb, Even out and filters are as they would be.
     */
    private fun startVoice(e: MixEntry, at: Long) {
        val v = if (pool.isEmpty()) Voice(opener) else pool.removeAt(pool.size - 1)
        val begin = if (e.startFrame >= at) at else maxOf(e.startFrame, at - e.memoryFrames)
        v.start(e, begin, CHUNK)
        v.seen = true
        try {
            var p = begin
            while (p < at) {
                val n = minOf(CHUNK.toLong(), at - p).toInt()
                v.render(p, n, voiceOut, null)
                p += n
            }
        } catch (ex: IOException) {
            fail(e, ex.message ?: "It could not be decoded.")
            release(v)
            return
        }
        voices += v
    }

    private fun fail(e: MixEntry, reason: String) {
        (failed ?: HashSet<String>().also { failed = it }) += e.item.id
        (failures ?: ArrayList<ClipFailure>().also { failures = it }) += ClipFailure(e.item.id, e.item.displayName, reason)
        for (i in voices.indices) if (voices[i].entry.item.id == e.item.id) voices[i].seen = false
    }

    private fun isFailed(e: MixEntry) = failed?.contains(e.item.id) == true

    private fun release(v: Voice) { v.close(); pool += v }

    private fun findVoice(key: String): Voice? {
        for (i in voices.indices) if (voices[i].entry.key == key) return voices[i]
        return null
    }

    /** Points every voice at its clip's current entry (its effects may have changed); voices whose clip left lose [Voice.seen]. */
    private fun markProgramVoices() {
        for (i in voices.indices) {
            val v = voices[i]
            for (e in program) if (e.key == v.entry.key) { v.entry = e; v.seen = !isFailed(e); break }
        }
    }

    /** Rebuilds the list of audible clips when the timeline, its unavailable media or [skip] changed. */
    private fun updateProgram(t: Timeline, media: Map<String, MediaItem>, unavailable: Set<String>, skip: Set<String>) {
        if (t === programFor && unavailable === programUnavailable && (skip === programSkip || skip == programSkip)) return
        val rules = AudioMixPlan.Rules(t)
        val list = ArrayList<MixEntry>()
        // Transitions' sound crossfades (FX-09): linked sound runs past the cut with equal-power fades.
        for (track in TransitionAudio.apply(t).tracks) {
            if (!rules.trackAudible(track)) continue
            for (clip in track.clips) {
                if (clip.mediaId in unavailable || clip.mediaId in skip || !rules.clipAudible(clip)) continue
                val item = media[clip.mediaId] ?: continue
                val start = AudioTime.sampleAt(clip.startUs)
                val end = AudioTime.sampleAt(clip.endUs)
                if (end <= start) continue
                probe.configure(clip.effects)
                val tail = if (clip.effects.isNeutral) 0 else probe.tailFrames
                val memory = if (clip.effects.isNeutral) NEUTRAL_MEMORY else probe.memoryFrames
                val key = "${clip.id}|${clip.mediaId}|${clip.startUs}|${clip.sourceInUs}|${clip.speedPercent}|${clip.speedCurve}|${clip.keepPitch}"
                list += MixEntry(clip, item, key, start, end, tail, memory)
            }
        }
        program = list.toTypedArray()
        programDucks = program.any { it.ducks }
        programFor = t
        programUnavailable = unavailable
        programSkip = skip
        markProgramVoices()
    }

    override fun close() {
        for (i in voices.indices) voices[i].close()
        voices.clear()
        pool.clear()
        nextOut = Long.MIN_VALUE
    }

    companion object {
        /** Frames rendered at a time inside the mixer (21 ms). */
        const val CHUNK = 1024
        /** Pre-roll of the whole program on a seek: the limiter's release settles (0.5 s). */
        const val PREROLL = 24_000
        /** With ducking: the voice's hold and the music's release settle too (2 s). */
        const val DUCK_PREROLL = 96_000
        /** Clips without effects still warm up their decoder's resampler (100 ms). */
        const val NEUTRAL_MEMORY = 4_800
        /** Ducking (AUD-11): the music goes down over about 40 ms and comes back over about 200 ms. */
        private val DUCK_ATTACK = 1 - exp(-1.0 / (0.040 * 48_000))
        private val DUCK_RELEASE = 1 - exp(-1.0 / (0.200 * 48_000))
    }
}
