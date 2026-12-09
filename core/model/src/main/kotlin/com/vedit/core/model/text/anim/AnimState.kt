package com.vedit.core.model.text.anim

/**
 * How one piece of text (the whole text, a line, a word or a letter) differs from its normal look at one
 * moment of an animation (TXT-07). Every field at its default is the normal look. Lengths are in text
 * reference units (TextStyle.REFERENCE_SHORT_SIDE); angles in degrees; the pivot is a fraction of the
 * piece's own box. Pure data: the compositor turns it into a matrix and shader settings.
 */
data class AnimState(
    val tx: Double = 0.0,
    val ty: Double = 0.0,
    val sx: Double = 1.0,
    val sy: Double = 1.0,
    /** Clockwise on screen. */
    val rot: Double = 0.0,
    /** Tilt about the horizontal axis with perspective (flips). */
    val rx: Double = 0.0,
    /** Turn about the vertical axis with perspective (flips, swings). */
    val ry: Double = 0.0,
    val skew: Double = 0.0,
    val px: Double = 0.5,
    val py: Double = 0.5,
    val opacity: Double = 1.0,
    /** Blur radius in reference units. */
    val blur: Double = 0.0,
    /** Brightness factor on the colours (1 = normal). */
    val mul: Double = 1.0,
    /** Mix towards white, 0..1. */
    val whiten: Double = 0.0,
    /** A tinted, blurred copy drawn under the piece (glow or shadow). */
    val echo: Echo? = null,
    /** Only this part of the piece shows. */
    val mask: Mask? = null,
    val blinds: Blinds? = null,
    /** Captions: how much of the highlight colour shows (0..1), from the left up to [wipe] of the piece. */
    val highlight: Double = 0.0,
    val wipe: Double = 1.0,
    /** Captions: opacity of the highlight box behind the word. */
    val hbox: Double = 0.0,
    /** Drawing order among pieces: larger is nearer the viewer (Donut). */
    val depth: Double = 0.0,
) {
    /** True if this is the normal look (the pivot doesn't matter then). */
    fun isNormal(): Boolean = this.copy(px = 0.5, py = 0.5) == NORMAL

    /** True if this moves the piece (its matrix is not the identity). */
    val moves: Boolean get() = tx != 0.0 || ty != 0.0 || sx != 1.0 || sy != 1.0 || rot != 0.0 || rx != 0.0 || ry != 0.0 || skew != 0.0

    companion object {
        val NORMAL = AnimState()
    }
}

/** A copy of the piece's letters in black or white, blurred and moved, drawn under it. */
data class Echo(val opacity: Double, val blur: Double, val dx: Double, val dy: Double, val white: Boolean)

/**
 * The visible part of a piece, as fractions of its box (x0..x1, y0..y1); [soft] is the width of the fading
 * edge as a fraction of the box, inside the bounds (0 = a hard edge).
 */
data class Mask(val x0: Double, val y0: Double, val x1: Double, val y1: Double, val soft: Double = 0.0) {
    fun intersect(o: Mask): Mask = Mask(maxOf(x0, o.x0), maxOf(y0, o.y0), minOf(x1, o.x1), minOf(y1, o.y1), maxOf(soft, o.soft))

    companion object {
        const val OPEN = 1e6
        val ALL = Mask(-OPEN, -OPEN, OPEN, OPEN)
    }
}

/** [count] stripes across the box (horizontal stripes unless [vertical]); each shows its first [amount]. */
data class Blinds(val count: Int, val amount: Double, val vertical: Boolean = false)
