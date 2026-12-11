package com.vedit.core.model.perf

/**
 * Preview resolution (SET-05, PRV-07): how large the preview's frames are composed before they are shown.
 * [AUTO] composes at full size and lowers it during playback only while the preview can't keep up; the others
 * fix a share of the preview area's size. Export always composes at the export size.
 */
enum class PreviewResolution(val label: String, val fixedScale: Float?) {
    AUTO("Auto", null),
    FULL("Full", 1f),
    HALF("Half", 0.5f),
    THIRD("Third", 1f / 3),
}

/** How hot the phone is, from PowerManager's thermal status and headroom forecast (DEV-06). */
enum class Heat(val label: String) {
    NORMAL("Normal"),
    WARM("Warm"),
    HOT("Hot"),
    CRITICAL("Critical"),
}

/**
 * What the app does under heat (DEV-06). Pure, with PowerManager's values: status NONE 0, LIGHT 1, MODERATE 2,
 * SEVERE 3, CRITICAL 4, EMERGENCY 5, SHUTDOWN 6; headroom is the 10-second forecast where 1.0 means the phone
 * will throttle severely.
 *
 * - Warm (MODERATE, or a forecast of [WARM_HEADROOM] or more): preview frames are composed at most at 75%, export
 *   and proxy jobs rest [WARM_REST_SHARE] of their working time between frames.
 * - Hot (SEVERE): the preview at most at 50%; export and proxy jobs pause until the phone is back to MODERATE
 *   ([com.vedit.engine.export.plan.ThermalGate]).
 * - Critical (CRITICAL or above): as hot, and the editor stops playback.
 */
object ThermalPolicy {
    const val MODERATE = 2
    const val SEVERE = 3
    const val CRITICAL = 4
    const val WARM_HEADROOM = 0.95f
    const val WARM_REST_SHARE = 0.25

    fun heat(status: Int, headroom: Float?): Heat = when {
        status >= CRITICAL -> Heat.CRITICAL
        status >= SEVERE -> Heat.HOT
        status >= MODERATE || (headroom != null && !headroom.isNaN() && headroom >= WARM_HEADROOM) -> Heat.WARM
        else -> Heat.NORMAL
    }

    /** The largest share of the preview size frames are composed at during playback. */
    fun previewScaleCap(heat: Heat): Float = when (heat) {
        Heat.NORMAL -> 1f
        Heat.WARM -> 0.75f
        Heat.HOT, Heat.CRITICAL -> 0.5f
    }

    /** How long a job rests after a frame that took [workNanos], so it runs slower while the phone is warm. */
    fun restNanos(heat: Heat, workNanos: Long): Long = if (heat == Heat.WARM) (workNanos * WARM_REST_SHARE).toLong() else 0L

    /** Whether playback stops (the phone is close to shutting things down itself). */
    fun stopsPlayback(heat: Heat): Boolean = heat == Heat.CRITICAL

    /** What the owner is told, or null when nothing changes. */
    fun message(heat: Heat): String? = when (heat) {
        Heat.NORMAL -> null
        Heat.WARM -> "The phone is warm: preview quality is lowered and exports run slower."
        Heat.HOT -> "The phone is hot: preview quality is lowered and exports pause until it cools down."
        Heat.CRITICAL -> "The phone is very hot: playback stopped and exports pause until it cools down."
    }
}

/**
 * Settings › Preview › Hardware acceleration (SET-05). On (the default), the platform's choice, hardware first. Off,
 * only software (CPU) decoders and encoders are used for video; a file or export size no software codec supports is
 * then refused with that reason, never quietly handed to hardware. Set from the settings when the app starts and
 * whenever the owner changes it.
 */
object CodecPreference {
    @Volatile var hardware: Boolean = true

    /** Put before a "no decoder/encoder" reason while hardware acceleration is off. */
    fun prefix(): String = if (hardware) "" else "Hardware acceleration is off (Settings › Preview). "
}
