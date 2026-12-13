package com.vedit.core.model.keyframe

import kotlinx.serialization.Serializable

/**
 * How the motion leaves a keyframe towards the next one (KF-01, KF-02). The first four presets are the CSS
 * cubic-bezier curves; [OVERSHOOT] (schema v19, KF-09) passes the next keyframe and settles back; [CUSTOM] uses the
 * keyframe's own [BezierCurve]. New values go at the end: the manifest stores them by name.
 */
@Serializable
enum class Easing(val label: String) {
    LINEAR("Linear"), EASE_IN("Ease in"), EASE_OUT("Ease out"), EASE_IN_OUT("Ease in-out"), CUSTOM("Custom"), OVERSHOOT("Overshoot");

    /** The curve this easing follows; [CUSTOM] takes [custom] (linear when missing). */
    fun curve(custom: BezierCurve?): BezierCurve = when (this) {
        LINEAR -> BezierCurve.LINEAR
        EASE_IN -> BezierCurve.EASE_IN
        EASE_OUT -> BezierCurve.EASE_OUT
        EASE_IN_OUT -> BezierCurve.EASE_IN_OUT
        OVERSHOOT -> BezierCurve.OVERSHOOT
        CUSTOM -> custom ?: BezierCurve.LINEAR
    }

    companion object {
        /** The presets offered for keyframes, in toolbar order. */
        val PRESETS: List<Easing> = listOf(LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, OVERSHOOT)
    }
}

/**
 * The keyframe timing curve (KF-02): the shared [CubicBezier] solver of the animation engine (backlog item 2), under
 * the name the rest of the editor has always used. One class, one solver, for preview and export.
 */
typealias BezierCurve = com.vedit.core.model.animation.CubicBezier
