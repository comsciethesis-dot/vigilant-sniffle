package com.vedit.core.model

import kotlinx.serialization.Serializable

/**
 * A frame rate as an exact rational number of frames per second, for example 30000/1001 for 29.97.
 * Timeline maths never uses floating point; [approximateFps] exists only for display.
 */
@Serializable
data class FrameRate(val numerator: Int, val denominator: Int) {
    init {
        require(numerator > 0) { "Frame rate numerator must be positive: $numerator" }
        require(denominator > 0) { "Frame rate denominator must be positive: $denominator" }
    }

    /** Display-only approximation. Never use for timeline positions. */
    val approximateFps: Double get() = numerator.toDouble() / denominator

    /** Human-readable label, for example "29.97" or "30". */
    val label: String
        get() = if (numerator % denominator == 0) {
            (numerator / denominator).toString()
        } else {
            val hundredths = (numerator.toLong() * 100 + denominator / 2) / denominator
            "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
        }

    /** Rational equality: 60/2 equals 30/1. */
    fun isEquivalentTo(other: FrameRate): Boolean =
        numerator.toLong() * other.denominator == other.numerator.toLong() * denominator

    companion object {
        val FPS_23_976 = FrameRate(24000, 1001)
        val FPS_24 = FrameRate(24, 1)
        val FPS_25 = FrameRate(25, 1)
        val FPS_29_97 = FrameRate(30000, 1001)
        val FPS_30 = FrameRate(30, 1)
        val FPS_50 = FrameRate(50, 1)
        val FPS_59_94 = FrameRate(60000, 1001)
        val FPS_60 = FrameRate(60, 1)

        /** Frame rates offered for new projects. */
        val PRESETS: List<FrameRate> =
            listOf(FPS_23_976, FPS_24, FPS_25, FPS_29_97, FPS_30, FPS_50, FPS_59_94, FPS_60)
    }
}
