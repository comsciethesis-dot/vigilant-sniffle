package com.vedit.core.model

import kotlinx.serialization.Serializable

/** Output frame size in pixels. */
@Serializable
data class Resolution(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "Resolution must be positive: ${width}x$height" }
    }

    val label: String get() = "${width}×$height"

    /** The shorter side, which is what "1080p" refers to. */
    val shortSide: Int get() = minOf(width, height)

    companion object {
        /** Short-side presets offered for new projects ("720p", "1080p", "1440p", "2160p"). */
        val SHORT_SIDE_PRESETS: List<Int> = listOf(720, 1080, 1440, 2160)

        /**
         * The frame size for [aspect] whose short side is [shortSide].
         * The long side is rounded to the nearest even number, as video encoders require even sizes.
         */
        fun forAspect(aspect: AspectRatio, shortSide: Int): Resolution {
            require(shortSide > 0 && shortSide % 2 == 0) { "Short side must be positive and even: $shortSide" }
            val landscape = aspect.width >= aspect.height
            val longTerm = if (landscape) aspect.width else aspect.height
            val shortTerm = if (landscape) aspect.height else aspect.width
            val longSide = roundToEven(shortSide.toLong() * longTerm, shortTerm.toLong())
            return if (landscape) Resolution(longSide, shortSide) else Resolution(shortSide, longSide)
        }

        private fun roundToEven(numerator: Long, denominator: Long): Int {
            // Round numerator/denominator to the nearest multiple of 2 using integer maths only.
            val doubled = denominator * 2
            return (((numerator + denominator) / doubled) * 2).toInt()
        }

        fun shortSideLabel(shortSide: Int): String = "${shortSide}p"
    }
}
