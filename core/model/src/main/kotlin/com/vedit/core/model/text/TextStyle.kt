package com.vedit.core.model.text

import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Paragraph alignment inside a text box (TXT-03). */
@Serializable
enum class TextAlign(val label: String) { LEFT("Left"), CENTER("Centre"), RIGHT("Right") }

/**
 * Letter case applied when the text is laid out (M3 Part B2); the words the owner typed are kept as typed.
 * Locale-independent ([Locale.ROOT]), so a layout never depends on the phone's language.
 */
@Serializable
enum class TextCase(val label: String) {
    AS_TYPED("As typed"), UPPER("UPPER"), LOWER("lower"), TITLE("Title");

    fun apply(text: String): String = when (this) {
        AS_TYPED -> text
        UPPER -> text.uppercase(Locale.ROOT)
        LOWER -> text.lowercase(Locale.ROOT)
        TITLE -> title(text)
    }

    private fun title(text: String): String {
        val out = StringBuilder(text.length)
        var startOfWord = true
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val s = String(Character.toChars(cp))
            out.append(if (startOfWord) s.uppercase(Locale.ROOT) else s.lowercase(Locale.ROOT))
            startOfWord = Character.isWhitespace(cp)
            i += Character.charCount(cp)
        }
        return out.toString()
    }
}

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
    /** The shadow's colour; its alpha is multiplied by [shadowOpacity]. */
    val shadowColor: Long = 0xFF000000,
    /** Shadow blur radius as a fraction of the size. */
    val shadowBlur: Double = 0.08,
    /** Shadow distance as a fraction of the size, in the direction [shadowAngle]. Schema v5: was the offset down and to the right. */
    val shadowOffset: Double = 0.07,
    /** A rounded box behind the text. */
    val box: Boolean = false,
    val boxColor: Long = 0xFF000000,
    val boxOpacity: Double = 0.6,
    /** Corner radius as a fraction of the size. */
    val boxRadius: Double = 0.2,
    /** Opacity of the letters' fill (M3 Part B2, schema v5). */
    val textOpacity: Double = 1.0,
    /** Underlined letters (schema v5). */
    val underline: Boolean = false,
    /** Letter case used for layout (schema v5). */
    val textCase: TextCase = TextCase.AS_TYPED,
    /** Shadow opacity, multiplied with [shadowColor]'s alpha (schema v5). */
    val shadowOpacity: Double = 0.7,
    /** Direction the shadow falls, in degrees clockwise from "to the right" (45 = down and right; schema v5). */
    val shadowAngle: Double = 45.0,
    /** Space between the text and the edge of its box, as a fraction of the size (schema v5; was fixed at 0.3). */
    val boxPadding: Double = BOX_PADDING,
    /** A soft coloured light behind the letters (schema v5). */
    val glow: Boolean = false,
    val glowColor: Long = 0xFFFFEB3B,
    /** Strength of the glow, 0..1. */
    val glowIntensity: Double = 0.7,
    /** Glow radius as a fraction of the size. */
    val glowSize: Double = 0.2,
) {
    /** The shadow's offset in reference units (x right, y down). */
    fun shadowDx(): Double = shadowOffset * size * cos(Math.toRadians(shadowAngle))
    fun shadowDy(): Double = shadowOffset * size * sin(Math.toRadians(shadowAngle))

    /** Values kept in their valid ranges. */
    fun clamped(): TextStyle = copy(
        size = size.coerceIn(MIN_SIZE, MAX_SIZE),
        letterSpacing = letterSpacing.coerceIn(-0.2, 1.0),
        lineSpacing = lineSpacing.coerceIn(0.5, 3.0),
        strokeWidth = strokeWidth.coerceIn(0.0, MAX_STROKE),
        shadowBlur = shadowBlur.coerceIn(0.0, 0.5),
        shadowOffset = shadowOffset.coerceIn(0.0, MAX_SHADOW_DISTANCE),
        boxOpacity = boxOpacity.coerceIn(0.0, 1.0),
        boxRadius = boxRadius.coerceIn(0.0, 1.0),
        textOpacity = textOpacity.coerceIn(0.0, 1.0),
        shadowOpacity = shadowOpacity.coerceIn(0.0, 1.0),
        shadowAngle = ((shadowAngle % 360.0) + 360.0) % 360.0,
        boxPadding = boxPadding.coerceIn(0.0, MAX_BOX_PADDING),
        glowIntensity = glowIntensity.coerceIn(0.0, 1.0),
        glowSize = glowSize.coerceIn(0.0, MAX_GLOW_SIZE),
    )

    companion object {
        const val REFERENCE_SHORT_SIDE = 1080
        const val MIN_SIZE = 8.0
        const val MAX_SIZE = 400.0
        const val MAX_STROKE = 0.25
        /** Default space between the text and the edge of its box, as a fraction of the size. */
        const val BOX_PADDING = 0.3
        const val MAX_BOX_PADDING = 1.0
        /** Longest shadow distance (v4's longest diagonal offset, 0.5 × √2, fits). */
        const val MAX_SHADOW_DISTANCE = 0.75
        const val MAX_GLOW_SIZE = 0.6
        val SUBTITLE_DEFAULT = TextStyle(size = 52.0, box = true, boxOpacity = 0.55, boxRadius = 0.15)
    }
}

/** The fonts that ship with the app (TXT-02). All SIL Open Font License 1.1; see DEPENDENCIES.md. */
object BundledFonts {
    const val DEFAULT = "lato"

    /** Groups shown as chips in the Fonts tab (M3 Part B2). */
    enum class Category(val label: String) { SANS("Sans"), SERIF("Serif"), HANDWRITING("Handwriting"), DISPLAY("Display"), MONO("Mono") }

    /** Id, name shown to the owner, asset file of the regular face, asset file of the bold face (or null: synthetic bold), group. */
    data class Font(val id: String, val name: String, val regular: String, val bold: String?, val category: Category)

    val ALL: List<Font> = listOf(
        Font("lato", "Lato", "Lato-Regular.ttf", "Lato-Bold.ttf", Category.SANS),
        Font("anton", "Anton", "Anton-Regular.ttf", null, Category.DISPLAY),
        Font("bebas", "Bebas Neue", "BebasNeue-Regular.ttf", null, Category.DISPLAY),
        Font("abril", "Abril Fatface", "AbrilFatface-Regular.ttf", null, Category.SERIF),
        Font("pacifico", "Pacifico", "Pacifico-Regular.ttf", null, Category.HANDWRITING),
        Font("spacemono", "Space Mono", "SpaceMono-Regular.ttf", "SpaceMono-Bold.ttf", Category.MONO),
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
        "Shadow" to TextStyle(shadow = true, shadowBlur = 0.12, shadowOffset = 0.085),
        "Label" to TextStyle(box = true, boxColor = 0xFF000000, boxOpacity = 0.7),
        "Yellow caption" to TextStyle(color = 0xFFFFEB3B, strokeWidth = 0.1, strokeColor = 0xFF000000, bold = true),
        "Headline" to TextStyle(fontId = "anton", color = 0xFFFFFFFF, shadow = true),
        "Neon" to TextStyle(fontId = "pacifico", color = 0xFFFFFFFF, glow = true, glowColor = 0xFFFF4FD8, glowIntensity = 0.9, glowSize = 0.25),
        "Sticker" to TextStyle(fontId = "bebas", color = 0xFF000000, box = true, boxColor = 0xFFFFFFFF, boxOpacity = 1.0, boxRadius = 0.35),
        "Glow" to TextStyle(color = 0xFFFFFFFF, glow = true, glowColor = 0xFFFFEB3B, glowIntensity = 0.8, glowSize = 0.2, bold = true),
        "Title" to TextStyle(fontId = "bebas", textCase = TextCase.UPPER, letterSpacing = 0.1, shadow = true, shadowOpacity = 0.5),
        "Link" to TextStyle(color = 0xFF64B5F6, underline = true),
        "Pill" to TextStyle(bold = true, color = 0xFF000000, box = true, boxColor = 0xFFFFEB3B, boxOpacity = 1.0, boxRadius = 1.0, boxPadding = 0.45),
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
