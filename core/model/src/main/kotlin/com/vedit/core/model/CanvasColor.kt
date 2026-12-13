package com.vedit.core.model

/**
 * The project's canvas colour (PRJ-22) as an opaque ARGB [Int]: the swatch library and the hex and RGB conversions
 * the new-project sheet and project settings use. Pure Kotlin, so it is tested on the JVM.
 */
object CanvasColor {
    /** Opaque black: the canvas of every project before PRJ-22. */
    const val BLACK: Int = 0xFF000000.toInt()

    /** [argb] with full alpha: the canvas is always opaque (exports have no alpha). */
    fun opaque(argb: Int): Int = argb or 0xFF000000.toInt()

    fun red(argb: Int): Int = (argb shr 16) and 0xFF
    fun green(argb: Int): Int = (argb shr 8) and 0xFF
    fun blue(argb: Int): Int = argb and 0xFF

    /** An opaque colour from 0..255 channels; values outside are clamped. */
    fun rgb(r: Int, g: Int, b: Int): Int =
        0xFF000000.toInt() or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** "#RRGGBB", upper case. */
    fun toHex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

    /**
     * Parses "#RRGGBB", "RRGGBB", "#RGB" or "RGB" (spaces ignored, any case) into an opaque colour, or null if it
     * isn't one of those.
     */
    fun parseHex(text: String): Int? {
        val t = text.trim().removePrefix("#")
        if (t.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
        val six = when (t.length) {
            6 -> t
            3 -> buildString { t.forEach { append(it).append(it) } }
            else -> return null
        }
        return opaque(six.toInt(16))
    }

    /** One named swatch. */
    data class Swatch(val name: String, val argb: Int)

    private fun s(name: String, rgb: Int) = Swatch(name, opaque(rgb))

    /** The swatch library, in rows of related colours: neutrals, then hues light to dark, then pastels. */
    val SWATCHES: List<Swatch> = listOf(
        s("Black", 0x000000), s("Charcoal", 0x1C1C1E), s("Dark grey", 0x3A3A3C), s("Grey", 0x8E8E93),
        s("Light grey", 0xC7C7CC), s("Off-white", 0xF2F2F7), s("White", 0xFFFFFF), s("Cream", 0xFFF8E7),
        s("Red", 0xFF3B30), s("Crimson", 0xC62828), s("Maroon", 0x6D1B1B), s("Coral", 0xFF7F6E),
        s("Orange", 0xFF9500), s("Burnt orange", 0xD9530F), s("Peach", 0xFFC8A2), s("Brown", 0x7B4A2B),
        s("Yellow", 0xFFCC00), s("Mustard", 0xD4A017), s("Lemon", 0xFFF176), s("Olive", 0x6B7A2A),
        s("Green", 0x34C759), s("Emerald", 0x1B8A5A), s("Forest", 0x1E4D2B), s("Mint", 0xA8E6CF),
        s("Teal", 0x00A3A3), s("Turquoise", 0x30D5C8), s("Cyan", 0x32ADE6), s("Sky blue", 0x87CEEB),
        s("Blue", 0x007AFF), s("Royal blue", 0x2A4BD7), s("Navy", 0x0B1F4B), s("Baby blue", 0xBFDFFF),
        s("Indigo", 0x5856D6), s("Purple", 0x8E44AD), s("Violet", 0xAF52DE), s("Lavender", 0xD6C8F5),
        s("Pink", 0xFF2D55), s("Hot pink", 0xFF4FA3), s("Magenta", 0xD81B60), s("Blush", 0xF8C8DC),
    )
}
