package com.vedit.engine.render.plan

import com.vedit.core.model.perf.Heat
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.perf.ThermalPolicy

/**
 * Adaptive preview resolution (PRV-07). During playback with [PreviewResolution.AUTO], when the preview drops frames
 * and composing (not decoding) is what takes the time, frames are composed one step smaller ([LEVELS]); after
 * [RAISE_AFTER_NANOS] without dropping, one step larger again. Decoding-bound playback is not helped by a smaller
 * canvas, so it doesn't lower the size (proxies help there, PRV-08). Paused frames are always composed at full size
 * in Auto. Heat caps the size during playback ([ThermalPolicy.previewScaleCap]). Pure; times are monotonic nanoseconds.
 */
class AdaptiveScale {
    private var index = 0
    private var lastChange = Long.MIN_VALUE / 2
    private var lastTrouble = Long.MIN_VALUE / 2

    /** The automatic level now, 1 down to the smallest of [LEVELS]. */
    val level: Float get() = LEVELS[index]

    /**
     * One frame of playback was drawn. [behind]: the preview is dropping frames ([KeepUpMeter.behind]); [composeNanos]:
     * time spent drawing the frame apart from waiting for decoders; [frameNanos]: the time one frame has.
     */
    fun onFrame(now: Long, behind: Boolean, composeNanos: Long, frameNanos: Long) {
        if (behind) lastTrouble = now
        val composing = composeNanos > frameNanos * COMPOSE_SHARE
        if (behind && composing && index < LEVELS.lastIndex && now - lastChange >= STEP_NANOS) {
            index++
            lastChange = now
        } else if (!behind && index > 0 && now - lastTrouble >= RAISE_AFTER_NANOS && now - lastChange >= RAISE_AFTER_NANOS) {
            index--
            lastChange = now
        }
    }

    /** Back to full size (a new project). */
    fun reset() {
        index = 0
        lastChange = Long.MIN_VALUE / 2
        lastTrouble = Long.MIN_VALUE / 2
    }

    /** The share of the preview size the next frame is composed at. */
    fun scale(setting: PreviewResolution, heat: Heat, playing: Boolean): Float {
        val base = setting.fixedScale ?: if (playing) level else 1f
        return if (playing) minOf(base, ThermalPolicy.previewScaleCap(heat)) else base
    }

    companion object {
        val LEVELS = floatArrayOf(1f, 0.75f, 0.5f, 0.35f)
        /** Composing must take more than this share of a frame's time for a smaller canvas to help. */
        const val COMPOSE_SHARE = 0.6
        const val STEP_NANOS = 1_000_000_000L
        const val RAISE_AFTER_NANOS = 4_000_000_000L
    }
}
