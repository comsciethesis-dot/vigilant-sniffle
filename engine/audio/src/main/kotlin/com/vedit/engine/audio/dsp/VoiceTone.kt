package com.vedit.engine.audio.dsp

import com.vedit.core.model.audio.VoicePreset
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tanh

/**
 * The tone part of a voice effect (M4 Part B): filters, drive, ring modulation, tremolo, vibrato and noise, blended
 * with the dry sound by [mix]. Every moving part (oscillators, noise) is a function of the frame number within the
 * clip, so the effect sounds the same wherever playback starts. The recipes are in [VoicePresets].
 */
class VoiceTone {
    private val filters = Array(4) { Biquad() }
    private var filterCount = 0
    private var drive = 0.0
    private var ringHz = 0.0
    private var ringMix = 0.0
    private var tremoloHz = 0.0
    private var tremoloDepth = 0.0
    private var vibratoHz = 0.0
    private var vibratoFrames = 0.0
    private var noise = 0.0
    private var mix = 0.0
    private var outGain = 1.0
    private val vib = FloatArray(VIB_SIZE * 2)
    private var vibPos = 0

    val active: Boolean get() = mix > 0.0

    /** Clears every part; then [addFilter] and the setters build a recipe. */
    fun clear() {
        filterCount = 0; drive = 0.0; ringHz = 0.0; ringMix = 0.0; tremoloHz = 0.0; tremoloDepth = 0.0
        vibratoHz = 0.0; vibratoFrames = 0.0; noise = 0.0; mix = 0.0; outGain = 1.0
    }

    fun addFilter(): Biquad = filters[filterCount++]
    fun drive(amount: Double) { drive = amount }
    fun ring(hz: Double, mix: Double) { ringHz = hz; ringMix = mix }
    fun tremolo(hz: Double, depth: Double) { tremoloHz = hz; tremoloDepth = depth }
    fun vibrato(hz: Double, depthMs: Double) { vibratoHz = hz; vibratoFrames = depthMs * 48 }
    fun noise(level: Double) { noise = level }
    fun mix(wet: Double, gain: Double = 1.0) { mix = wet.coerceIn(0.0, 1.0); outGain = gain }

    fun reset() {
        for (f in filters) f.reset()
        vib.fill(0f); vibPos = 0
    }

    /**
     * Processes [frames] frames of [buf] from [offset] in place into the fully wet sound; [blend] then mixes in the
     * dry sound. [clipFrame] is the first frame's number in the clip.
     */
    fun process(buf: FloatArray, offset: Int, frames: Int, clipFrame: Long) {
        for (k in 0 until frames) {
            val i = (offset + k) * 2
            val n = clipFrame + k
            val dryL = buf[i].toDouble()
            val dryR = buf[i + 1].toDouble()
            var l = dryL
            var r = dryR
            if (vibratoFrames > 0) {
                vib[vibPos * 2] = l.toFloat(); vib[vibPos * 2 + 1] = r.toFloat()
                val d = 1 + vibratoFrames * (1 + sin(2 * PI * vibratoHz * n / 48_000)) // 1 .. 1 + 2·depth frames late
                val pos = vibPos - d
                val i0 = floor(pos).toInt()
                val t = pos - i0
                val a = ((i0 % VIB_SIZE) + VIB_SIZE) % VIB_SIZE
                val b = (a + 1) % VIB_SIZE
                l = vib[a * 2] * (1 - t) + vib[b * 2] * t
                r = vib[a * 2 + 1] * (1 - t) + vib[b * 2 + 1] * t
                vibPos = (vibPos + 1) % VIB_SIZE
            }
            if (ringMix > 0) {
                val m = sin(2 * PI * ringHz * n / 48_000)
                l = l * (1 - ringMix) + l * m * ringMix * 2
                r = r * (1 - ringMix) + r * m * ringMix * 2
            }
            if (drive > 0) {
                val g = 1 + drive
                val norm = 1 / tanh(g)
                l = tanh(l * g) * norm
                r = tanh(r * g) * norm
            }
            if (noise > 0) {
                // Hiss plus a sparse crackle.
                val v = noise * (hash(n) + if (hash(n xor 0x5555L) > 0.9993) 8.0 else 0.0)
                l += v; r += v
            }
            if (tremoloDepth > 0) {
                val g = 1 - tremoloDepth * (0.5 + 0.5 * sin(2 * PI * tremoloHz * n / 48_000))
                l *= g; r *= g
            }
            buf[i] = l.toFloat(); buf[i + 1] = r.toFloat()
        }
        for (f in 0 until filterCount) filters[f].process(buf, offset, frames)
    }

    /** Wet [buf] blended with [dry] (same frames) by [mix], times the recipe's output gain. */
    fun blend(dry: FloatArray, buf: FloatArray, offset: Int, frames: Int) {
        val w = mix * outGain
        val d = 1 - mix
        for (i in offset * 2 until (offset + frames) * 2) buf[i] = (dry[i] * d + buf[i] * w).toFloat()
    }

    companion object {
        private const val VIB_SIZE = 1_024
        /** Deterministic noise in −1..1 for frame [n] (SplitMix64 finaliser). */
        fun hash(n: Long): Double {
            var z = n * -0x61c8864680b583ebL
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            z = z xor (z ushr 31)
            return (z ushr 11).toDouble() / (1L shl 53) * 2 - 1
        }
    }
}

/**
 * The voice effect recipes (M4 Part B), at strength `s` (0..1). Pitch is added to the clip's own pitch; the "space"
 * (echo, reverb) runs after the volume so it rings out after the clip. DECISIONS.md lists them.
 */
object VoicePresets {
    class Recipe(val pitch: Double, val echo: EchoSpec?, val reverb: ReverbSpec?)
    class EchoSpec(val delayMs: Double, val feedback: Double, val wet: Double, val damp: Double = 0.3)
    class ReverbSpec(val space: Reverb.Space, val wet: Double)

    /** Sets [tone] for [preset] at [s] and returns its pitch and space. */
    fun apply(preset: VoicePreset, s: Double, tone: VoiceTone): Recipe {
        tone.clear()
        return when (preset) {
            VoicePreset.CHIPMUNK -> {
                tone.addFilter().highShelf(3_500.0, 3 * s); tone.addFilter().lowShelf(250.0, -4 * s); tone.mix(1.0)
                Recipe(8 * s, null, null)
            }
            VoicePreset.DEEP -> {
                tone.addFilter().lowShelf(180.0, 4 * s); tone.addFilter().highShelf(4_000.0, -3 * s); tone.mix(1.0)
                Recipe(-5 * s, null, null)
            }
            VoicePreset.MONSTER -> {
                tone.drive(3 * s); tone.ring(35.0, 0.25 * s); tone.addFilter().lowShelf(200.0, 5 * s); tone.addFilter().lowPass(3_500.0)
                tone.mix(s, 0.8)
                Recipe(-10 * s, null, ReverbSpec(Reverb.SMALL, 0.25 * s))
            }
            VoicePreset.ROBOT -> {
                tone.ring(90.0, 0.85); tone.addFilter().peak(1_200.0, 4.0, 1.2); tone.mix(s)
                Recipe(0.0, EchoSpec(9.0, 0.55, 0.6 * s, 0.0), null)
            }
            VoicePreset.TELEPHONE -> {
                tone.drive(1.5); tone.addFilter().highPass(400.0); tone.addFilter().highPass(400.0)
                tone.addFilter().lowPass(3_000.0); tone.addFilter().lowPass(3_000.0); tone.mix(s, 1.4)
                Recipe(0.0, null, null)
            }
            VoicePreset.MEGAPHONE -> {
                tone.drive(6.0); tone.addFilter().highPass(600.0); tone.addFilter().highPass(600.0)
                tone.addFilter().peak(1_600.0, 6.0, 1.0); tone.addFilter().lowPass(2_600.0); tone.mix(s, 0.9)
                Recipe(0.0, EchoSpec(70.0, 0.2, 0.15 * s), null)
            }
            VoicePreset.OLD_RADIO -> {
                tone.drive(2.0); tone.noise(0.012); tone.tremolo(0.7, 0.15)
                tone.addFilter().highPass(500.0); tone.addFilter().lowPass(2_800.0); tone.addFilter().lowPass(2_800.0)
                tone.addFilter().peak(1_000.0, 3.0, 0.8); tone.mix(s, 1.3)
                Recipe(0.0, null, null)
            }
            VoicePreset.UNDERWATER -> {
                tone.vibrato(1.1, 3.0); tone.tremolo(3.0, 0.2); tone.addFilter().lowPass(550.0, 1.2); tone.addFilter().lowPass(550.0)
                tone.mix(s, 1.6)
                Recipe(0.0, null, ReverbSpec(Reverb.SMALL, 0.35 * s))
            }
            VoicePreset.ECHO -> { tone.mix(0.0); Recipe(0.0, EchoSpec(280.0, 0.45, 0.6 * s), null) }
            VoicePreset.SMALL_ROOM -> { tone.mix(0.0); Recipe(0.0, null, ReverbSpec(Reverb.SMALL, 0.7 * s)) }
            VoicePreset.HALL -> { tone.mix(0.0); Recipe(0.0, null, ReverbSpec(Reverb.HALL, 0.8 * s)) }
            VoicePreset.CAVE -> {
                tone.addFilter().lowPass(4_000.0); tone.mix(s)
                Recipe(0.0, EchoSpec(170.0, 0.35, 0.35 * s, 0.5), ReverbSpec(Reverb.CAVE, 0.9 * s))
            }
        }
    }
}
