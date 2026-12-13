package com.vedit.core.model.text

/**
 * The fonts that ship with the app (TXT-02, TXT-15): the owner's 150 fonts in ten groups, in the owner's order
 * ([BUNDLED_FONT_LIST]). Every file is unmodified from google/fonts under the SIL Open Font License 1.1 or the
 * Apache License 2.0 (DEPENDENCIES.md, docs/FONTS.md). Impact, Arial and Helvetica can't be redistributed, so open
 * look-alikes stand in for them and say so in their names ([Font.standsFor]).
 */
object BundledFonts {
    const val DEFAULT = "lato"
    const val IMPORTED_PREFIX = "u-"

    /** The owner's ten groups (2026-12-13), in their order. */
    enum class Category(val label: String) {
        MODERN_CLEAN("Modern & Clean"),
        BOLD_STRONG("Bold & Strong"),
        CINEMATIC_ELEGANT("Cinematic & Elegant"),
        AESTHETIC_MINIMALIST("Aesthetic & Minimalist"),
        HANDWRITTEN_SIGNATURE("Handwritten & Signature"),
        GAMING_FUTURISTIC("Gaming & Futuristic"),
        RETRO_VINTAGE("Retro & Vintage"),
        SUBTITLE_READABILITY("Subtitle & Readability"),
        SERIF_EDITORIAL("Serif & Editorial"),
        DECORATIVE_CREATIVE("Decorative & Creative"),
    }

    enum class Licence(val title: String) { OFL_1_1("SIL Open Font License 1.1"), APACHE_2_0("Apache License 2.0") }

    /**
     * A bundled font: its id (stored in projects, never changed), the name shown, the asset file of its upright face,
     * the asset file of a separate bold face (or null), the weight range of a variable font's `wght` axis (or null
     * for a static font), its group, the proprietary font it stands in for (or null) and its licence.
     */
    data class Font(
        val id: String,
        val name: String,
        val regular: String,
        val bold: String?,
        val weights: IntRange?,
        val category: Category,
        val standsFor: String?,
        val licence: Licence,
    ) {
        /** The asset file holding this font's licence text. */
        val licenceFile: String get() = (if (licence == Licence.APACHE_2_0) "Apache-" else "OFL-") + "$id.txt"
    }

    val ALL: List<Font> = BUNDLED_FONT_LIST

    private val byIdMap: Map<String, Font> = ALL.associateBy { it.id }

    fun byId(id: String): Font? = byIdMap[id]

    fun isImported(id: String): Boolean = id.startsWith(IMPORTED_PREFIX)

    fun inCategory(c: Category): List<Font> = ALL.filter { it.category == c }
}

/**
 * How a font is drawn at a style's weight (TXT-15): the `wght` axis value for a variable font, or for a static font
 * whether its bold file is used and whether bold must be drawn synthetically. [weight] is CSS-like (100..1000);
 * Bold adds 300, up to at least 700. Pure maths, shared by preview and export through the one renderer.
 */
data class FontFace(val useBoldFile: Boolean, val axisWeight: Int?, val syntheticBold: Boolean) {
    companion object {
        fun wanted(weight: Int, bold: Boolean): Int = if (bold) maxOf(700, minOf(1000, weight + 300)) else weight.coerceIn(1, 1000)

        fun of(font: BundledFonts.Font, weight: Int, bold: Boolean): FontFace {
            val w = wanted(weight, bold)
            font.weights?.let { r -> return FontFace(false, w.coerceIn(r.first, r.last), syntheticBold = w >= 600 && r.last < 600) }
            val heavy = w >= 600
            return FontFace(useBoldFile = heavy && font.bold != null, axisWeight = null, syntheticBold = heavy && font.bold == null)
        }

        /** An imported font: drawn as it is, with synthetic bold when a heavy weight is wanted. */
        fun imported(weight: Int, bold: Boolean): FontFace = FontFace(false, null, syntheticBold = wanted(weight, bold) >= 600)
    }
}
