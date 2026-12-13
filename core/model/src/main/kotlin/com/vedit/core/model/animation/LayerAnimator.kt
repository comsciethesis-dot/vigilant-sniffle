package com.vedit.core.model.animation

import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.keyframe.KeyChannel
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
 * list per clip; each keyframe keys some channels (KF-11, all of them before schema v20). Here each transform property
 * gets its own track of the keyframes that key its channel, with that channel's easing, evaluated by [LayerAnimator], so
 * preview and export animate through the same engine. Crop, volume and effect settings are not transform properties:
 * each blends between the keyframes that key it, by the same kind of eased progress, overshoot included. While the
 * progress is in 0..1 the values are exactly the plain interpolation; outside it each result is kept within its limits
 * (crop inside the picture, volume 0..1000%; effect settings are clamped to their ranges where the effect reads them).
 * A channel no keyframe keys takes [base]'s value (the clip's own look, volume and settings).
 *
 * Built once per clip ([com.vedit.core.model.timeline.Clip.motion]), not per frame.
 */
class LayerTracks private constructor(
    val stored: List<StoredKeyframe>,
    val tracks: Map<PropertyType, PropertyTrack>,
    private val base: KeyValues,
    private val crop: List<StoredKeyframe>,
    private val volume: List<StoredKeyframe>,
    private val settings: List<StoredKeyframe>,
) {

    /**
     * The animated values at [localUs] (µs from the clip's start), or null when there are no keyframes. [clampToLimits]
     * false gives the raw values an overshoot passes through (for cutting a motion in two, `Keyframes.cut`).
     */
    fun valuesAt(localUs: Long, clampToLimits: Boolean = true): KeyValues? {
        if (stored.isEmpty()) return null
        val s = LayerAnimator.stateAt(tracks, localUs, baseState, clampToLimits)
        return KeyValues(
            x = s.translationX, y = s.translationY, scale = s.scale, scaleX = s.scaleX, scaleY = s.scaleY, rotation = s.rotation, opacity = s.alpha,
            crop = blend(crop, KeyChannel.CROP, localUs, base.crop) { a, b, p ->
                fun l(u: Double, v: Double) = u + (v - u) * p
                val c = CropRect(l(a.crop.left, b.crop.left), l(a.crop.top, b.crop.top), l(a.crop.right, b.crop.right), l(a.crop.bottom, b.crop.bottom))
                if (p in 0.0..1.0 || !clampToLimits) c else c.clamped()
            },
            // Volume moves evenly in decibels, so a fade by keyframes sounds smooth and reaches true silence at 0% (KF-04).
            volume = blend(volume, KeyChannel.VOLUME, localUs, base.volume) { a, b, p -> AudioGain.lerpDbOver(a.volume, b.volume, p) },
            params = blend(settings, KeyChannel.SETTINGS, localUs, base.params) { a, b, p -> KeyValues.lerpParams(a.params, b.params, p) },
        )
    }

    private val baseState = TransformState(base.x, base.y, base.scale, base.scaleX, base.scaleY, base.rotation, base.opacity)

    private inline fun <T> blend(k: List<StoredKeyframe>, c: KeyChannel, t: Long, none: T, mix: (KeyValues, KeyValues, Double) -> T): T {
        if (k.isEmpty()) return none
        val i = TrackEvaluator.segmentStart(k.size, t) { k[it].offsetUs }
        val a = k[maxOf(i, 0)]
        if (i < 0 || i == k.lastIndex || t == a.offsetUs) return mix(a.values, a.values, 0.0)
        val b = k[i + 1]
        return mix(a.values, b.values, a.timingFor(c).progress(TrackEvaluator.fraction(a.offsetUs, b.offsetUs, t)))
    }

    companion object {
        /** [stored] (sorted by offset, as a clip keeps them) as one track per transform property; [base] for unkeyed channels. */
        fun of(stored: List<StoredKeyframe>, base: KeyValues = KeyValues()): LayerTracks {
            if (stored.isEmpty()) return LayerTracks(stored, emptyMap(), base, emptyList(), emptyList(), emptyList())
            val tracks = LinkedHashMap<PropertyType, PropertyTrack>()
            for (type in PropertyType.entries) {
                val c = channelOf(type)
                val keyed = stored.filter { it.keys(c) }
                if (keyed.isNotEmpty()) tracks[type] = PropertyTrack(type, keyed.map { Keyframe(it.offsetUs.toString(), it.offsetUs, valueOf(it.values, type), it.timingFor(c)) })
            }
            return LayerTracks(
                stored, tracks, base,
                stored.filter { it.keys(KeyChannel.CROP) }, stored.filter { it.keys(KeyChannel.VOLUME) }, stored.filter { it.keys(KeyChannel.SETTINGS) },
            )
        }

        /** The stored channel a transform property belongs to. */
        fun channelOf(type: PropertyType): KeyChannel = when (type) {
            PropertyType.TRANSLATION_X, PropertyType.TRANSLATION_Y -> KeyChannel.POSITION
            PropertyType.SCALE, PropertyType.SCALE_X, PropertyType.SCALE_Y -> KeyChannel.SCALE
            PropertyType.ROTATION -> KeyChannel.ROTATION
            PropertyType.ALPHA -> KeyChannel.OPACITY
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
