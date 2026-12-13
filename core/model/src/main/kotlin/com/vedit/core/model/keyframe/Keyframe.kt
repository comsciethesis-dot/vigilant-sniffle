package com.vedit.core.model.keyframe

import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect
import kotlinx.serialization.Serializable

/**
 * The animatable part of a clip's look (KF-03): position, scale, scale X/Y, rotation, opacity and crop, and
 * of its sound: [volume] (KF-04, schema v8). Flip, fit, background and blend are not animated; they stay on
 * [ClipVisual]. Picture clips use the look values and audio clips the volume; each ignores the other.
 */
@Serializable
data class KeyValues(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val scale: Double = 1.0,
    val scaleX: Double = 1.0,
    val scaleY: Double = 1.0,
    val rotation: Double = 0.0,
    val opacity: Double = 1.0,
    val crop: CropRect = CropRect.FULL,
    /** Sound volume, 1.0 = 100% (AUD-04); interpolated in decibels. Schema v8. */
    val volume: Double = 1.0,
    /**
     * An effect clip's settings (KF-05), by storage key (`EffectSetting.keys`): blended with the keyframe's easing,
     * except choices (keys ending in `#`), which hold until the next keyframe. Empty for other clips. Schema v10.
     */
    val params: Map<String, Double> = emptyMap(),
) {
    /** [v] with these values in place of its animatable ones. */
    fun applyTo(v: ClipVisual): ClipVisual =
        v.copy(x = x, y = y, scale = scale, scaleX = scaleX, scaleY = scaleY, rotation = rotation, opacity = opacity, crop = crop)

    companion object {
        fun of(v: ClipVisual, volume: Double = 1.0, params: Map<String, Double> = emptyMap()): KeyValues =
            KeyValues(v.x, v.y, v.scale, v.scaleX, v.scaleY, v.rotation, v.opacity, v.crop, volume, params)

        /** Effect settings [p] of the way from [a] to [b] (KF-05): numbers, angles, colours and points blend; choices hold. */
        fun lerpParams(a: Map<String, Double>, b: Map<String, Double>, p: Double): Map<String, Double> {
            if (a.isEmpty() && b.isEmpty()) return a
            val out = LinkedHashMap<String, Double>()
            for (k in a.keys + b.keys) {
                val u = a[k]
                val v = b[k]
                out[k] = when {
                    u == null -> v!!
                    v == null -> u
                    com.vedit.core.model.effect.EffectSetting.isStepKey(k) -> u
                    else -> u + (v - u) * p
                }
            }
            return out
        }
    }
}

/**
 * One keyframe of a clip (KF-01). [offsetUs] is measured from the clip's start and is always the start of
 * a frame counted from there (see `Keyframes.canonical`), so it can be compared with frame times exactly.
 * It may lie outside the clip's visible range after a trim; such keyframes still shape the motion.
 * [easing] (and [curve] for [Easing.CUSTOM]) shapes the motion from this keyframe to the next one.
 *
 * Per-property keyframes (KF-11, schema v20, Alight Motion-style): [only] lists the channels this keyframe keys, null for
 * all of them (every keyframe before schema v20). Each channel moves between the keyframes that key it, so position and
 * rotation can have their keyframes at different times; [values] of channels it doesn't key are ignored (they hold the
 * animation's values when the keyframe was made). [channelEasing] gives a channel its own easing out of this keyframe;
 * a channel without an entry uses [easing].
 */
@Serializable
data class Keyframe(
    val offsetUs: Long,
    val values: KeyValues,
    val easing: Easing = Easing.LINEAR,
    val curve: BezierCurve? = null,
    val only: Set<KeyChannel>? = null,
    val channelEasing: Map<KeyChannel, ChannelEasing> = emptyMap(),
) {
    val timing: BezierCurve get() = easing.curve(curve)

    /** True if this keyframe keys [c]. */
    fun keys(c: KeyChannel): Boolean = only == null || c in only

    /** The channels this keyframe keys. */
    val channels: Set<KeyChannel> get() = only ?: KeyChannel.entries.toSet()

    /** The easing [c] leaves this keyframe with, and its curve. */
    fun easingFor(c: KeyChannel): ChannelEasing = channelEasing[c] ?: ChannelEasing(easing, curve)
    fun timingFor(c: KeyChannel): BezierCurve = channelEasing[c]?.timing ?: timing

    /** This keyframe also keying [add], with their values from [from]. */
    fun withChannels(add: Set<KeyChannel>, from: KeyValues): Keyframe {
        var v = values
        for (c in add) v = c.copy(from, v)
        val o = only?.let { it + add }?.takeIf { it.size < KeyChannel.entries.size }
        return copy(values = v, only = o)
    }

    /**
     * The same keyframe written simply: channel easings equal to [easing] dropped, and when every channel it keys has
     * the same own easing, that becomes [easing]. The motion is unchanged.
     */
    fun normalized(): Keyframe {
        if (channelEasing.isEmpty()) return this
        val chs = channels
        val all = chs.map { channelEasing[it] }
        val first = all.first()
        val k = if (first != null && all.all { it == first }) copy(easing = first.easing, curve = first.curve, channelEasing = emptyMap()) else this
        val general = ChannelEasing(k.easing, k.curve)
        return k.copy(channelEasing = k.channelEasing.filter { (c, e) -> c in chs && e.timing != general.timing })
    }

    /** This keyframe without [c], or null when it keyed nothing else. */
    fun without(c: KeyChannel): Keyframe? {
        val rest = channels - c
        return if (rest.isEmpty()) null else copy(only = rest, channelEasing = channelEasing - c)
    }
}

/** Keyframe interpolation (KF-01), pure and shared by preview and export through `Clip.visualAt`. */
object Keyframes {

    /**
     * The animated values at [localUs] (time since the clip's start) for [keyframes] sorted by offset, or
     * null when there are none. Each channel is exactly its keyframe's value at that keyframe; held before its first
     * and after its last; between two keyframes that key it, the first one's easing for it gives the progress. A channel
     * no keyframe keys takes [base]'s value. Rotation moves by its raw values (M3 Part C2): 0 to 1080 is three full turns.
     * Evaluated by the animation engine (KF-09, [com.vedit.core.model.animation.LayerTracks]); a clip keeps its tracks
     * built ([com.vedit.core.model.timeline.Clip.motion]), so drawing a frame doesn't rebuild them.
     */
    fun valuesAt(keyframes: List<Keyframe>, localUs: Long, base: KeyValues = KeyValues()): KeyValues? =
        com.vedit.core.model.animation.LayerTracks.of(keyframes, base).valuesAt(localUs)

    /**
     * Only the volume of [valuesAt] (KF-04), without building the other values: the mixer calls this every 64 samples
     * on the audio thread, where nothing may be allocated (M4 Part B). [base] is the volume when no keyframe keys it.
     */
    fun volumeAt(keyframes: List<Keyframe>, localUs: Long, base: Double = 1.0): Double {
        var a: Keyframe? = null
        var b: Keyframe? = null
        for (k in keyframes) {
            if (!k.keys(KeyChannel.VOLUME)) continue
            if (k.offsetUs <= localUs) a = k else { b = k; break }
        }
        if (a == null) return b?.values?.volume ?: base
        if (b == null || localUs == a.offsetUs) return a.values.volume
        val f = (localUs - a.offsetUs).toDouble() / (b.offsetUs - a.offsetUs)
        // The same progress as the picture's, overshoot included (KF-09); allocation-free.
        return AudioGain.lerpDbOver(a.values.volume, b.values.volume, a.timingFor(KeyChannel.VOLUME).progress(f))
    }

    /**
     * Cuts [keyframes] at [atUs] (time since the clip's start) into the part before and the part after, each with a
     * keyframe exactly at the cut holding the values there for every channel the keyframes key, and each channel's eased
     * segment that crosses the cut split into two curves that together trace the same motion ([BezierCurve.part]), kept as
     * that channel's own easing. The second list's offsets are measured from the cut.
     */
    fun cut(keyframes: List<Keyframe>, atUs: Long): Pair<List<Keyframe>, List<Keyframe>> {
        if (keyframes.isEmpty()) return emptyList<Keyframe>() to emptyList()
        // Unclamped: with an overshooting curve the cut keyframe holds the value the motion passes through, even past
        // a limit, so both halves trace exactly the same motion (the limits apply when drawing).
        val values = com.vedit.core.model.animation.LayerTracks.of(keyframes).valuesAt(atUs, clampToLimits = false)!!
        val before = keyframes.filter { it.offsetUs < atUs }.toMutableList()
        val after = keyframes.filter { it.offsetUs > atUs }.map { it.copy(offsetUs = it.offsetUs - atUs) }
        val exact = keyframes.firstOrNull { it.offsetUs == atUs }
        val present = KeyChannel.entries.filter { c -> keyframes.any { it.keys(c) } }
        val afterEasing = LinkedHashMap<KeyChannel, ChannelEasing>()
        for (c in present) {
            if (exact != null && exact.keys(c)) { afterEasing[c] = exact.easingFor(c); continue }
            // The channel's segment across the cut: its last keyframe before and its first after.
            val i = before.indexOfLast { it.keys(c) }
            val next = keyframes.firstOrNull { it.offsetUs > atUs && it.keys(c) }
            if (i < 0 || next == null) continue
            val a = before[i]
            val timing = a.timingFor(c)
            if (timing.isLinear) continue
            val f = (atUs - a.offsetUs).toDouble() / (next.offsetUs - a.offsetUs)
            before[i] = a.copy(channelEasing = a.channelEasing + (c to easingOf(timing.part(f, first = true)))).normalized()
            afterEasing[c] = easingOf(timing.part(f, first = false))
        }
        val only = present.toSet().takeIf { it.size < KeyChannel.entries.size }
        val boundaryBefore = Keyframe(atUs, values, only = only)
        val boundaryAfter = Keyframe(0, values, only = only, channelEasing = afterEasing).normalized()
        return (before + boundaryBefore) to (listOf(boundaryAfter) + after)
    }

    private fun easingOf(c: BezierCurve?): ChannelEasing =
        if (c == null || c.isLinear) ChannelEasing(Easing.LINEAR) else ChannelEasing(Easing.CUSTOM, c)
}
