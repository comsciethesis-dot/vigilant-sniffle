package com.vedit.core.model.animation

import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect
import com.vedit.core.model.keyframe.Keyframe as StoredKeyframe

/**
 * A layer's transform at one moment (KF-09). [scale] is the uniform scale and [scaleX], [scaleY] the extra stretch on
 * top of it, as stored in `ClipVisual`; [effectiveScaleX] and [effectiveScaleY] are what the picture is drawn at.
 * [translationX], [translationY] are in canvas widths and heights from the centre, [rotation] in degrees, [alpha] 0..1.
 */
data class TransformState(
    val translationX: Double = 0.0,
    val translationY: Double = 0.0,
    val scale: Double = 1.0,
    val scaleX: Double = 1.0,
    val scaleY: Double = 1.0,
    val rotation: Double = 0.0,
    val alpha: Double = 1.0,
) {
    val effectiveScaleX: Double get() = scale * scaleX
    val effectiveScaleY: Double get() = scale * scaleY
}

/** The layer's [TransformState] at a time, from one [PropertyTrack] per [PropertyType] (KF-09). */
object LayerAnimator {

    /**
     * The transform at [timeUs] (µs from the layer's start). A property without keyframes takes [base]'s value. An
     * overshooting easing may carry a value past its keyframes; the result is kept valid: alpha in 0..1 and every scale
     * at least [ClipVisual.MIN_SCALE] (no flip through zero). Position and rotation overshoot freely.
     */
    fun stateAt(
        tracks: Map<PropertyType, PropertyTrack>,
        timeUs: Long,
        base: TransformState = TransformState(),
        clampToLimits: Boolean = true,
    ): TransformState {
        fun v(p: PropertyType, d: Double) = tracks[p]?.let { TrackEvaluator.valueAt(it, timeUs) } ?: d
        fun scale(d: Double) = if (clampToLimits) d.coerceAtLeast(ClipVisual.MIN_SCALE) else d
        return TransformState(
            translationX = v(PropertyType.TRANSLATION_X, base.translationX),
            translationY = v(PropertyType.TRANSLATION_Y, base.translationY),
            scale = scale(v(PropertyType.SCALE, base.scale)),
            scaleX = scale(v(PropertyType.SCALE_X, base.scaleX)),
            scaleY = scale(v(PropertyType.SCALE_Y, base.scaleY)),
            rotation = v(PropertyType.ROTATION, base.rotation),
            alpha = v(PropertyType.ALPHA, base.alpha).let { if (clampToLimits) it.coerceIn(0.0, 1.0) else it },
        )
    }
}

/**
 * A clip's stored keyframes (KF-01..KF-05) seen as the engine's property tracks (KF-09). The manifest keeps one keyframe
 * list per clip, each keyframe holding every value; here each transform property gets its own track, evaluated by
 * [LayerAnimator], so preview and export animate through the same engine. Crop, volume and effect settings are not
 * transform properties: they blend with the same eased progress, overshoot included. While the progress is in 0..1 the
 * values are exactly the old interpolation; outside it each result is kept within its limits (crop inside the picture,
 * volume 0..1000%; effect settings are clamped to their ranges where the effect reads them).
 *
 * Built once per clip ([com.vedit.core.model.timeline.Clip.motion]), not per frame.
 */
class LayerTracks private constructor(val stored: List<StoredKeyframe>, val tracks: Map<PropertyType, PropertyTrack>) {

    /**
     * The animated values at [localUs] (µs from the clip's start), or null when there are no keyframes. [clampToLimits]
     * false gives the raw values an overshoot passes through (for cutting a motion in two, `Keyframes.cut`).
     */
    fun valuesAt(localUs: Long, clampToLimits: Boolean = true): KeyValues? {
        val k = stored
        if (k.isEmpty()) return null
        val i = TrackEvaluator.segmentStart(k.size, localUs) { k[it].offsetUs }
        if (i < 0) return k.first().values
        val a = k[i]
        if (i == k.lastIndex || localUs == a.offsetUs) return a.values
        val b = k[i + 1]
        val f = TrackEvaluator.fraction(a.offsetUs, b.offsetUs, localUs)
        val p = a.timing.progress(f)
        val s = LayerAnimator.stateAt(tracks, localUs, clampToLimits = clampToLimits)
        fun l(u: Double, v: Double) = u + (v - u) * p
        val ca = a.values.crop
        val cb = b.values.crop
        val crop = CropRect(l(ca.left, cb.left), l(ca.top, cb.top), l(ca.right, cb.right), l(ca.bottom, cb.bottom))
        val inside = p in 0.0..1.0
        return KeyValues(
            x = s.translationX, y = s.translationY, scale = s.scale, scaleX = s.scaleX, scaleY = s.scaleY, rotation = s.rotation, opacity = s.alpha,
            crop = if (inside || !clampToLimits) crop else crop.clamped(),
            // Volume moves evenly in decibels, so a fade by keyframes sounds smooth and reaches true silence at 0% (KF-04).
            volume = AudioGain.lerpDbOver(a.values.volume, b.values.volume, p),
            params = KeyValues.lerpParams(a.values.params, b.values.params, p),
        )
    }

    companion object {
        /** [stored] (sorted by offset, as a clip keeps them) as one track per transform property. */
        fun of(stored: List<StoredKeyframe>): LayerTracks {
            if (stored.isEmpty()) return LayerTracks(stored, emptyMap())
            val tracks = PropertyType.entries.associateWith { type ->
                PropertyTrack(type, stored.map { Keyframe(it.offsetUs.toString(), it.offsetUs, valueOf(it.values, type), it.timing) })
            }
            return LayerTracks(stored, tracks)
        }

        fun valueOf(v: KeyValues, type: PropertyType): Double = when (type) {
            PropertyType.TRANSLATION_X -> v.x
            PropertyType.TRANSLATION_Y -> v.y
            PropertyType.SCALE -> v.scale
            PropertyType.SCALE_X -> v.scaleX
            PropertyType.SCALE_Y -> v.scaleY
            PropertyType.ROTATION -> v.rotation
            PropertyType.ALPHA -> v.opacity
        }
    }
}
