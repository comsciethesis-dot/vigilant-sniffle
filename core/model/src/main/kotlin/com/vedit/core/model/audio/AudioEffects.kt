package com.vedit.core.model.audio

import kotlinx.serialization.Serializable

/**
 * Voice effects (M4 Part B, AUD-17): one preset per clip, with a strength. Each is a fixed recipe of the same
 * building blocks as the other effects (pitch, filters, drive, modulation, echo, reverb), scaled by the strength;
 * the recipes are in `:engine:audio` (`VoicePresets`) and DECISIONS.md.
 */
@Serializable
enum class VoicePreset(val label: String) {
    CHIPMUNK("Chipmunk"),
    DEEP("Deep Voice"),
    MONSTER("Monster"),
    ROBOT("Robot"),
    TELEPHONE("Telephone"),
    MEGAPHONE("Megaphone"),
    OLD_RADIO("Old Radio"),
    UNDERWATER("Underwater"),
    ECHO("Echo"),
    SMALL_ROOM("Small Room"),
    HALL("Hall"),
    CAVE("Cave"),
}

/** The reverb's space (AUD-12). */
@Serializable
enum class ReverbRoom(val label: String) { ROOM("Room"), HALL("Hall"), CHURCH("Church") }

/** Equalizer presets (AUD-08): Bass, Middle and Treble in dB. */
enum class EqPreset(val label: String, val bassDb: Double, val middleDb: Double, val trebleDb: Double) {
    FLAT("Flat", 0.0, 0.0, 0.0),
    BASS_BOOST("Bass boost", 6.0, 0.0, 0.0),
    CLEAR_VOICE("Clear voice", -4.0, 3.0, 2.0),
    PODCAST("Podcast", -2.0, 2.0, 3.0),
    TREBLE_BOOST("Treble boost", 0.0, 0.0, 6.0);

    /** True if [e]'s equalizer is exactly this preset. */
    fun matches(e: AudioEffects): Boolean = e.bassDb == bassDb && e.middleDb == middleDb && e.trebleDb == trebleDb
}

/**
 * A clip's sound effects (M4 Part B: AUD-08 to AUD-13 and voice effects), stored in the manifest (schema v9). All
 * zero / off is no effect at all, and the clip sounds exactly as in schema v8. The mixer applies them in one fixed
 * order (DECISIONS.md): Channels → Pitch → Equalizer → Even out → Voice effect (tone) → Volume, fades and keyframes
 * → Voice effect (space) → Echo → Reverb; then ducking and the master stage on the whole mix.
 */
@Serializable
data class AudioEffects(
    /** Voice effect, or null for None. */
    val voice: VoicePreset? = null,
    /** Strength of [voice], 0..1. */
    val voiceStrength: Double = 1.0,
    /** Equalizer (AUD-08), each −12..+12 dB: low shelf, mid peak, high shelf. */
    val bassDb: Double = 0.0,
    val middleDb: Double = 0.0,
    val trebleDb: Double = 0.0,
    /** Pitch (AUD-13), −12..+12 semitones; the speed and length stay the same. */
    val pitchSemitones: Double = 0.0,
    /** Reverb (AUD-12): the space and how much of it is heard, 0..1 (0 = off). */
    val reverbRoom: ReverbRoom = ReverbRoom.ROOM,
    val reverbAmount: Double = 0.0,
    /** Echo (AUD-12): time between repeats in milliseconds and how much is heard, 0..1 (0 = off). */
    val echoDelayMs: Double = DEFAULT_ECHO_MS,
    val echoAmount: Double = 0.0,
    /** Even out (AUD-09 compressor), 0..1: quiet and loud parts closer together, with automatic make-up gain. */
    val evenOut: Double = 0.0,
    /** Ducking (AUD-11): lower other sounds while this one plays, by [duckingDb] (−24..−3 dB). */
    val ducking: Boolean = false,
    val duckingDb: Double = DEFAULT_DUCKING_DB,
) {
    /** True if nothing changes the sound (ducking only changes the other clips). */
    val isNeutral: Boolean
        get() = (voice == null || voiceStrength <= 0.0) && bassDb == 0.0 && middleDb == 0.0 && trebleDb == 0.0 &&
            pitchSemitones == 0.0 && reverbAmount <= 0.0 && echoAmount <= 0.0 && evenOut <= 0.0

    /** Every value inside its range. */
    fun clamped(): AudioEffects = copy(
        voiceStrength = clamp(voiceStrength, 0.0, 1.0, 1.0),
        bassDb = clamp(bassDb, -EQ_LIMIT_DB, EQ_LIMIT_DB, 0.0),
        middleDb = clamp(middleDb, -EQ_LIMIT_DB, EQ_LIMIT_DB, 0.0),
        trebleDb = clamp(trebleDb, -EQ_LIMIT_DB, EQ_LIMIT_DB, 0.0),
        pitchSemitones = clamp(pitchSemitones, -PITCH_LIMIT, PITCH_LIMIT, 0.0),
        reverbAmount = clamp(reverbAmount, 0.0, 1.0, 0.0),
        echoDelayMs = clamp(echoDelayMs, ECHO_MIN_MS, ECHO_MAX_MS, DEFAULT_ECHO_MS),
        echoAmount = clamp(echoAmount, 0.0, 1.0, 0.0),
        evenOut = clamp(evenOut, 0.0, 1.0, 0.0),
        duckingDb = clamp(duckingDb, DUCKING_MAX_DB, DUCKING_MIN_DB, DEFAULT_DUCKING_DB),
    )

    companion object {
        val NONE = AudioEffects()
        /** What a new voiceover take starts with: ducking on (owner, M4 Part B). */
        val VOICEOVER = AudioEffects(ducking = true)
        const val EQ_LIMIT_DB = 12.0
        const val PITCH_LIMIT = 12.0
        const val ECHO_MIN_MS = 50.0
        const val ECHO_MAX_MS = 1000.0
        const val DEFAULT_ECHO_MS = 300.0
        /** Ducking amount range: −3 dB (a little) to −24 dB (a lot). */
        const val DUCKING_MIN_DB = -3.0
        const val DUCKING_MAX_DB = -24.0
        const val DEFAULT_DUCKING_DB = -12.0

        private fun clamp(v: Double, lo: Double, hi: Double, fallback: Double) = if (v.isNaN()) fallback else v.coerceIn(lo, hi)
    }
}

/** Export loudness (AUD-10): Off, or the integrated loudness the whole mix is brought to (ITU-R BS.1770). */
@Serializable
enum class LoudnessTarget(val label: String, val lufs: Double?) {
    OFF("Off", null),
    SOCIAL("Social media (−14 LUFS)", -14.0),
    BROADCAST("Broadcast (−23 LUFS)", -23.0),
}

/**
 * The project's master sound (AUD-10), schema v9: the export Loudness choice and the integrated loudness of the
 * whole mix measured at the last export with loudness on. The master gain, `target − measured`, is applied in the
 * export and, once measured, in the preview too, so both sound the same.
 */
@Serializable
data class MasterSound(
    val loudness: LoudnessTarget = LoudnessTarget.OFF,
    /** Integrated loudness of the mix before the master gain, LUFS; null until measured (or silent). */
    val measuredLufs: Double? = null,
) {
    /** The master gain in dB: 0 when loudness is off or not measured yet. */
    val gainDb: Double
        get() {
            val target = loudness.lufs ?: return 0.0
            val m = measuredLufs ?: return 0.0
            return (target - m).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        }

    companion object {
        val DEFAULT = MasterSound()
        /** The master gain never goes beyond ±30 dB (a nearly silent mix isn't raised into noise). */
        const val MAX_GAIN_DB = 30.0
    }
}
