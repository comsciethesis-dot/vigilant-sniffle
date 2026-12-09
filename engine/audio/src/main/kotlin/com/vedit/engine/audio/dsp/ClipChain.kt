package com.vedit.engine.audio.dsp

import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.ReverbRoom

/**
 * One clip's effect chain (M4 Part B) inside the shared mixer, in the order of DECISIONS.md:
 * Channels → Pitch → Equalizer → Even out → Voice effect (tone) → Volume, fades and keyframes → Voice effect
 * (space) → Echo → Reverb. The pitch stage reads the clip's input from its [SoundRing] ([pitch]); [tone] runs the
 * stages before the volume and [space] those after it. Coefficients change in place when the settings change, so a
 * ruler drag during playback doesn't reset the reverb. Nothing here allocates after construction.
 */
class ClipChain {
    val pitch = PitchShifter()
    private val bass = Biquad()
    private val middle = Biquad()
    private val treble = Biquad()
    private val evenOut = EvenOut()
    private val voiceTone = VoiceTone()
    private val voiceEcho = Echo()
    private val voiceReverb = Reverb()
    private val echo = Echo()
    private val reverb = Reverb()
    private var dry = FloatArray(0)
    private var configured: AudioEffects? = null

    /** True if any stage changes the sound. */
    var active = false
        private set

    /** Frames the effects keep sounding after the clip's input ends (echo and reverb tails). */
    var tailFrames = 0
        private set

    /** Frames of input the chain needs to reach the state it would have had from the clip's start. */
    var memoryFrames = 0
        private set

    fun configure(fx: AudioEffects) {
        if (fx == configured) return
        configured = fx
        bass.lowShelf(BASS_HZ, fx.bassDb)
        middle.peak(MIDDLE_HZ, fx.middleDb, MIDDLE_Q)
        treble.highShelf(TREBLE_HZ, fx.trebleDb)
        evenOut.setAmount(fx.evenOut)
        var pitchSemis = fx.pitchSemitones
        val voice = fx.voice
        if (voice != null && fx.voiceStrength > 0) {
            val recipe = VoicePresets.apply(voice, fx.voiceStrength, voiceTone)
            pitchSemis += recipe.pitch
            recipe.echo?.let { voiceEcho.set(it.delayMs, it.feedback, it.wet, it.damp) } ?: voiceEcho.set(1.0, 0.0, 0.0)
            recipe.reverb?.let { voiceReverb.set(it.space, it.wet) } ?: voiceReverb.set(Reverb.SMALL, 0.0)
        } else {
            voiceTone.clear()
            voiceEcho.set(1.0, 0.0, 0.0)
            voiceReverb.set(Reverb.SMALL, 0.0)
        }
        pitch.setSemitones(pitchSemis.coerceIn(-24.0, 24.0))
        // Echo: the more of it, the more repeats.
        echo.set(fx.echoDelayMs, 0.2 + 0.45 * fx.echoAmount, fx.echoAmount)
        reverb.set(spaceOf(fx.reverbRoom), fx.reverbAmount)
        active = pitch.active || !bass.isFlat || !middle.isFlat || !treble.isFlat || evenOut.active || voiceTone.active ||
            voiceEcho.active || voiceReverb.active || echo.active || reverb.active
        tailFrames = maxOf(echo.tailFrames, reverb.tailFrames, voiceEcho.tailFrames, voiceReverb.tailFrames)
        memoryFrames = tailFrames + (if (evenOut.active) EvenOut.MEMORY else 0) + (if (pitch.active) PitchShifter.WINDOW else 0) + FILTER_MEMORY
    }

    fun reset() {
        bass.reset(); middle.reset(); treble.reset(); evenOut.reset(); voiceTone.reset()
        voiceEcho.reset(); voiceReverb.reset(); echo.reset(); reverb.reset()
    }

    /** Equalizer, Even out and the voice tone on [frames] frames of [buf] (after the pitch stage), in place. */
    fun tone(buf: FloatArray, frames: Int, clipFrame: Long) {
        if (!bass.isFlat) bass.process(buf, 0, frames)
        if (!middle.isFlat) middle.process(buf, 0, frames)
        if (!treble.isFlat) treble.process(buf, 0, frames)
        if (evenOut.active) evenOut.process(buf, 0, frames)
        if (voiceTone.active) {
            if (dry.size < frames * 2) dry = FloatArray(frames * 2)
            System.arraycopy(buf, 0, dry, 0, frames * 2)
            voiceTone.process(buf, 0, frames, clipFrame)
            voiceTone.blend(dry, buf, 0, frames)
        }
    }

    /** The voice effect's space, then Echo, then Reverb, on [frames] frames of [buf] (after the volume), in place. */
    fun space(buf: FloatArray, frames: Int) {
        if (voiceEcho.active) voiceEcho.process(buf, 0, frames)
        if (voiceReverb.active) voiceReverb.process(buf, 0, frames)
        if (echo.active) echo.process(buf, 0, frames)
        if (reverb.active) reverb.process(buf, 0, frames)
    }

    /** Makes room for blocks of [frames] frames (called when the mixer's block size grows, not per block). */
    fun ensureBlock(frames: Int) { if (dry.size < frames * 2) dry = FloatArray(frames * 2) }

    companion object {
        const val BASS_HZ = 180.0
        const val MIDDLE_HZ = 1_000.0
        const val MIDDLE_Q = 0.7
        const val TREBLE_HZ = 3_500.0
        private const val FILTER_MEMORY = 4_800

        fun spaceOf(room: ReverbRoom): Reverb.Space = when (room) {
            ReverbRoom.ROOM -> Reverb.ROOM
            ReverbRoom.HALL -> Reverb.HALL
            ReverbRoom.CHURCH -> Reverb.CHURCH
        }
    }
}
