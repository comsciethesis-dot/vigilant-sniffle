package com.vedit.core.model.text

import kotlinx.serialization.Serializable

/** Paragraph alignment inside a text box (TXT-03). */
@Serializable
enum class TextAlign(val label: String) { LEFT("Left"), CENTER("Centre"), RIGHT("Right") }

/**
 * How text looks (TXT-03, TXT-04, TXT-09): stored with each text clip, and once per subtitle track.
 * Sizes are in pixels of a reference canvas whose short side is [REFERENCE_SHORT_SIDE] pixels, so text
 * keeps its proportions at every project and export resolution; the other lengths are fractions of the
 * font size. Colours are ARGB. Floating point is fine: these are picture sizes, never timeline times.
 */
@Serializable
data class TextStyle(
    /** A bundled font ([BundledFonts]) or an imported one ("u-" + checksum prefix). */
    val fontId: String = BundledFonts.DEFAULT,
    val size: Double = 72.0,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val color: Long = 0xFFFFFFFF,
    val align: TextAlign = TextAlign.CENTER,
    /** Extra space between letters, in ems (0 = the font's own). */
    val letterSpacing: Double = 0.0,
    /** Line height as a multiple of the font's own (1 = normal). */
    val lineSpacing: Double = 1.0,
    val strokeColor: Long = 0xFF000000,
    /** Outline width as a fraction of the size; 0 = no outline. */
    val strokeWidth: Double = 0.0,
    val shadow: Boolean = false,
    val shadowColor: Long = 0xB0000000,
    /** Shadow blur radius as a fraction of the size. */
    val shadowBlur: Double = 0.08,
    /** Shadow offset (down and right) as a fraction of the size. */
    val shadowOffset: Double = 0.05,
    /** A rounded box behind the text. */
    val box: Boolean = false,
    val boxColor: Long = 0xFF000000,
    val boxOpacity: Double = 0.6,
    /** Corner radius as a fraction of the size. */
    val boxRadius: Double = 0.2,
) {
    /** Values kept in their valid ranges. */
    fun clamped(): TextStyle = copy(
        size = size.coerceIn(MIN_SIZE, MAX_SIZE),
        letterSpacing = letterSpacing.coerceIn(-0.2, 1.0),
        lineSpacing = lineSpacing.coerceIn(0.5, 3.0),
        strokeWidth = strokeWidth.coerceIn(0.0, MAX_STROKE),
        shadowBlur = shadowBlur.coerceIn(0.0, 0.5),
        shadowOffset = shadowOffset.coerceIn(0.0, 0.5),
        boxOpacity = boxOpacity.coerceIn(0.0, 1.0),
        boxRadius = boxRadius.coerceIn(0.0, 1.0),
    )

    companion object {
        const val REFERENCE_SHORT_SIDE = 1080
        const val MIN_SIZE = 8.0
        const val MAX_SIZE = 400.0
        const val MAX_STROKE = 0.25
        /** Space between the text and the edge of its box, as a fraction of the size. */
        const val BOX_PADDING = 0.3
        val SUBTITLE_DEFAULT = TextStyle(size = 52.0, box = true, boxOpacity = 0.55, boxRadius = 0.15)
    }
}

/** The fonts that ship with the app (TXT-02). All SIL Open Font License 1.1; see DEPENDENCIES.md. */
object BundledFonts {
    const val DEFAULT = "lato"

    /** Id, name shown to the owner, asset file of the regular face, asset file of the bold face (or null: synthetic bold). */
    data class Font(val id: String, val name: String, val regular: String, val bold: String?)

    val ALL: List<Font> = listOf(
        Font("lato", "Lato", "Lato-Regular.ttf", "Lato-Bold.ttf"),
        Font("anton", "Anton", "Anton-Regular.ttf", null),
        Font("bebas", "Bebas Neue", "BebasNeue-Regular.ttf", null),
        Font("abril", "Abril Fatface", "AbrilFatface-Regular.ttf", null),
        Font("pacifico", "Pacifico", "Pacifico-Regular.ttf", null),
        Font("spacemono", "Space Mono", "SpaceMono-Regular.ttf", "SpaceMono-Bold.ttf"),
    )

    fun byId(id: String): Font? = ALL.firstOrNull { it.id == id }

    fun isImported(id: String): Boolean = id.startsWith(IMPORTED_PREFIX)

    const val IMPORTED_PREFIX = "u-"
}

/** Ready-made looks (TXT-06): applied as a whole, keeping the font size and alignment. */
object TextPresets {
    val ALL: List<Pair<String, TextStyle>> = listOf(
        "Plain" to TextStyle(),
        "Outline" to TextStyle(strokeWidth = 0.12, strokeColor = 0xFF000000),
        "Shadow" to TextStyle(shadow = true, shadowBlur = 0.12, shadowOffset = 0.06),
        "Label" to TextStyle(box = true, boxColor = 0xFF000000, boxOpacity = 0.7),
        "Yellow caption" to TextStyle(color = 0xFFFFEB3B, strokeWidth = 0.1, strokeColor = 0xFF000000, bold = true),
        "Headline" to TextStyle(fontId = "anton", color = 0xFFFFFFFF, shadow = true),
        "Neon" to TextStyle(fontId = "pacifico", color = 0xFFFF4FD8, shadow = true, shadowColor = 0xFFFF4FD8, shadowBlur = 0.25, shadowOffset = 0.0),
        "Sticker" to TextStyle(fontId = "bebas", color = 0xFF000000, box = true, boxColor = 0xFFFFFFFF, boxOpacity = 1.0, boxRadius = 0.35),
    )

    /** [preset] applied to [current]: everything but the size and alignment comes from the preset. */
    fun apply(current: TextStyle, preset: TextStyle): TextStyle = preset.copy(size = current.size, align = current.align)
}

/**
 * A font the owner imported (TXT-02), as the project records it (schema v4): the file itself is copied
 * into app storage as `fonts/<id>.<extension>`, so the project keeps working after the original is gone.
 */
@Serializable
data class ProjectFont(
    /** "u-" and the first 16 hex digits of the file's SHA-256. */
    val id: String,
    /** The name shown in the font list: the file's name without its extension. */
    val name: String,
    val sha256: String,
    /** "ttf" or "otf". */
    val extension: String,
)
