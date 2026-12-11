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
 */
@Serializable
data class Keyframe(
    val offsetUs: Long,
    val values: KeyValues,
    val easing: Easing = Easing.LINEAR,
    val curve: BezierCurve? = null,
) {
    val timing: BezierCurve get() = easing.curve(curve)
}

/** Keyframe interpolation (KF-01), pure and shared by preview and export through `Clip.visualAt`. */
object Keyframes {

    /**
     * The animated values at [localUs] (time since the clip's start) for [keyframes] sorted by offset, or
     * null when there are none. Exactly a keyframe's values at its offset; held before the first and after
     * the last; between two keyframes, the first one's easing gives the progress and every value moves by
     * that progress. Rotation moves by its raw values (M3 Part C2): 0 to 1080 is three full turns, CapCut-style.
     */
    fun valuesAt(keyframes: List<Keyframe>, localUs: Long): KeyValues? {
        if (keyframes.isEmpty()) return null
        val first = keyframes.first()
        if (localUs <= first.offsetUs) return first.values
        val last = keyframes.last()
        if (localUs >= last.offsetUs) return last.values
        val i = keyframes.indexOfLast { it.offsetUs <= localUs }
        val a = keyframes[i]
        val b = keyframes[i + 1]
        if (localUs == a.offsetUs) return a.values
        val f = (localUs - a.offsetUs).toDouble() / (b.offsetUs - a.offsetUs)
        return lerp(a.values, b.values, a.timing.progress(f))
    }

    /**
     * Only the volume of [valuesAt] (KF-04), without building the other values: the mixer calls this every 64 samples
     * on the audio thread, where nothing may be allocated (M4 Part B).
     */
    fun volumeAt(keyframes: List<Keyframe>, localUs: Long): Double {
        val first = keyframes.first()
        if (localUs <= first.offsetUs) return first.values.volume
        val last = keyframes.last()
        if (localUs >= last.offsetUs) return last.values.volume
        var i = keyframes.size - 1
        while (keyframes[i].offsetUs > localUs) i--
        val a = keyframes[i]
        val b = keyframes[i + 1]
        if (localUs == a.offsetUs) return a.values.volume
        val f = (localUs - a.offsetUs).toDouble() / (b.offsetUs - a.offsetUs)
        return AudioGain.lerpDb(a.values.volume, b.values.volume, a.timing.progress(f))
    }

    /** Values [p] of the way from [a] to [b]; the volume in decibels ([AudioGain.lerpDb]). */
    fun lerp(a: KeyValues, b: KeyValues, p: Double): KeyValues {
        if (p <= 0.0) return a
        if (p >= 1.0) return b
        fun l(u: Double, v: Double) = u + (v - u) * p
        return KeyValues(
            x = l(a.x, b.x), y = l(a.y, b.y), scale = l(a.scale, b.scale), scaleX = l(a.scaleX, b.scaleX), scaleY = l(a.scaleY, b.scaleY),
            rotation = l(a.rotation, b.rotation),
            opacity = l(a.opacity, b.opacity),
            crop = CropRect(l(a.crop.left, b.crop.left), l(a.crop.top, b.crop.top), l(a.crop.right, b.crop.right), l(a.crop.bottom, b.crop.bottom)),
            // Volume moves evenly in decibels, so a fade by keyframes sounds smooth and reaches true silence at 0% (KF-04).
            volume = AudioGain.lerpDb(a.volume, b.volume, p),
            params = KeyValues.lerpParams(a.params, b.params, p),
        )
    }

    /**
     * Cuts [keyframes] at [atUs] (time since the clip's start) into the part before and the part after, each
     * with a keyframe exactly at the cut holding the values there, and the eased segment that crosses the cut
     * split into two curves that together trace the same motion ([BezierCurve.part]). The second list's
     * offsets are measured from the cut.
     */
    fun cut(keyframes: List<Keyframe>, atUs: Long): Pair<List<Keyframe>, List<Keyframe>> {
        if (keyframes.isEmpty()) return emptyList<Keyframe>() to emptyList()
        val values = valuesAt(keyframes, atUs)!!
        val before = keyframes.filter { it.offsetUs < atUs }.toMutableList()
        val after = keyframes.filter { it.offsetUs > atUs }.map { it.copy(offsetUs = it.offsetUs - atUs) }
        val exact = keyframes.firstOrNull { it.offsetUs == atUs }
        val i = before.lastIndex
        // The cut keyframe of the second part carries on with the motion that was under way.
        var boundaryAfter = exact?.copy(offsetUs = 0) ?: Keyframe(0, values)
        if (exact == null && i >= 0 && after.isNotEmpty()) {
            val a = before[i]
            val nextOffset = after.first().offsetUs + atUs
            val f = (atUs - a.offsetUs).toDouble() / (nextOffset - a.offsetUs)
            val timing = a.timing
            if (!timing.isLinear) {
                before[i] = a.withCurve(timing.part(f, first = true))
                boundaryAfter = boundaryAfter.withCurve(timing.part(f, first = false))
            }
        }
        val boundaryBefore = (exact ?: Keyframe(atUs, values)).copy(offsetUs = atUs, easing = Easing.LINEAR, curve = null)
        return (before + boundaryBefore) to (listOf(boundaryAfter) + after)
    }

    private fun Keyframe.withCurve(c: BezierCurve?): Keyframe =
        if (c == null || c.isLinear) copy(easing = Easing.LINEAR, curve = null) else copy(easing = Easing.CUSTOM, curve = c)
}
