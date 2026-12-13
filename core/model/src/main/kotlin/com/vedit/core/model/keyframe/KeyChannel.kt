package com.vedit.core.model.keyframe

import kotlinx.serialization.Serializable

/**
 * What a keyframe can key, each animated on its own (KF-11, Alight Motion-style): a keyframe holds some of these, and each
 * one moves between the keyframes that hold it, with its own easing. New values go at the end: the manifest stores them
 * by name.
 */
@Serializable
enum class KeyChannel(val label: String) {
    POSITION("Position"), SCALE("Scale"), ROTATION("Rotation"), OPACITY("Opacity"), CROP("Crop"), VOLUME("Volume"), SETTINGS("Settings");

    /** True if [a] and [b] differ in this channel's values. */
    fun differs(a: KeyValues, b: KeyValues): Boolean = when (this) {
        POSITION -> a.x != b.x || a.y != b.y
        SCALE -> a.scale != b.scale || a.scaleX != b.scaleX || a.scaleY != b.scaleY
        ROTATION -> a.rotation != b.rotation
        OPACITY -> a.opacity != b.opacity
        CROP -> a.crop != b.crop
        VOLUME -> a.volume != b.volume
        SETTINGS -> a.params != b.params
    }

    /** [into] with this channel's values taken from [from]. */
    fun copy(from: KeyValues, into: KeyValues): KeyValues = when (this) {
        POSITION -> into.copy(x = from.x, y = from.y)
        SCALE -> into.copy(scale = from.scale, scaleX = from.scaleX, scaleY = from.scaleY)
        ROTATION -> into.copy(rotation = from.rotation)
        OPACITY -> into.copy(opacity = from.opacity)
        CROP -> into.copy(crop = from.crop)
        VOLUME -> into.copy(volume = from.volume)
        SETTINGS -> into.copy(params = from.params)
    }

    companion object {
        /** The channels of a picture's look (videos, photos, text). */
        val LOOK: Set<KeyChannel> = setOf(POSITION, SCALE, ROTATION, OPACITY, CROP)

        /** The channels in which [a] and [b] differ. */
        fun changed(a: KeyValues, b: KeyValues): Set<KeyChannel> = entries.filterTo(LinkedHashSet()) { it.differs(a, b) }
    }
}

/** One channel's own easing on a keyframe (KF-11): [curve] is used with [Easing.CUSTOM]. */
@Serializable
data class ChannelEasing(val easing: Easing, val curve: BezierCurve? = null) {
    val timing: BezierCurve get() = easing.curve(curve)
}
