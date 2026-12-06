package com.vedit.core.model

import kotlinx.serialization.Serializable

/** Project aspect ratio as a reduced integer ratio, for example 16:9. */
@Serializable
data class AspectRatio(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "Aspect ratio terms must be positive: $width:$height" }
    }

    val label: String get() = "$width:$height"

    companion object {
        val LANDSCAPE_16_9 = AspectRatio(16, 9)
        val PORTRAIT_9_16 = AspectRatio(9, 16)
        val SQUARE_1_1 = AspectRatio(1, 1)
        val PORTRAIT_4_5 = AspectRatio(4, 5)
        val STANDARD_4_3 = AspectRatio(4, 3)
        val CINEMA_21_9 = AspectRatio(21, 9)

        val PRESETS: List<AspectRatio> =
            listOf(LANDSCAPE_16_9, PORTRAIT_9_16, SQUARE_1_1, PORTRAIT_4_5, STANDARD_4_3, CINEMA_21_9)
    }
}
