package com.vedit.core.model.animation

/** The animatable transform properties of a layer (KF-09), each with its own track. */
enum class PropertyType {
    /** Centre offset from the canvas centre, in canvas widths (`ClipVisual.x`). */
    TRANSLATION_X,
    /** Centre offset from the canvas centre, in canvas heights (`ClipVisual.y`). */
    TRANSLATION_Y,
    /** Uniform scale (`ClipVisual.scale`). */
    SCALE,
    /** Extra stretch of the width (`ClipVisual.scaleX`). */
    SCALE_X,
    /** Extra stretch of the height (`ClipVisual.scaleY`). */
    SCALE_Y,
    /** Degrees, clockwise, unbounded (`ClipVisual.rotation`). */
    ROTATION,
    /** Opacity 0..1 (`ClipVisual.opacity`). */
    ALPHA,
}

/**
 * One keyframe of one property (KF-09). [timeUs] follows the repository's time rule: Long microseconds from the
 * layer's start. [easing] shapes the motion from this keyframe to the next one on the same track.
 */
data class Keyframe(val id: String, val timeUs: Long, val value: Double, val easing: CubicBezier = CubicBezier.LINEAR)

/**
 * The keyframes of one property, sorted by time, at most one per time (KF-09). Immutable: every helper returns a new
 * track. Built from a clip's stored keyframes by [LayerTracks]; the helpers are the engine's own edit operations.
 */
data class PropertyTrack(val propertyType: PropertyType, val keyframes: List<Keyframe> = emptyList()) {

    init {
        require(keyframes.zipWithNext().all { (a, b) -> a.timeUs < b.timeUs }) { "keyframes must be sorted by time, one per time" }
    }

    fun byId(id: String): Keyframe? = keyframes.firstOrNull { it.id == id }

    /** [k] added; a keyframe already at its time is replaced. */
    fun add(k: Keyframe): PropertyTrack = PropertyTrack(propertyType, (keyframes.filter { it.timeUs != k.timeUs && it.id != k.id } + k).sortedBy { it.timeUs })

    /** The keyframe [id] changed by [change]; a new time replaces any keyframe already there. Unknown ids change nothing. */
    fun update(id: String, change: (Keyframe) -> Keyframe): PropertyTrack {
        val old = byId(id) ?: return this
        val new = change(old).copy(id = id)
        return PropertyTrack(propertyType, (keyframes.filter { it.id != id && it.timeUs != new.timeUs } + new).sortedBy { it.timeUs })
    }

    /** The keyframe [id] moved to [toUs], replacing any keyframe already there. */
    fun move(id: String, toUs: Long): PropertyTrack = update(id) { it.copy(timeUs = toUs) }

    /** The keyframe [id] removed. */
    fun delete(id: String): PropertyTrack = PropertyTrack(propertyType, keyframes.filter { it.id != id })
}
