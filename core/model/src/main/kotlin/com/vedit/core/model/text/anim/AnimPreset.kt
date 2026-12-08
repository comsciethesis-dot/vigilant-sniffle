package com.vedit.core.model.text.anim

import java.util.Locale

/** The four kinds of text animation, in the panel's order (TXT-07). */
enum class AnimTab(val label: String, val idPrefix: String) {
    IN("In", "in"), OUT("Out", "out"), LOOP("Loop", "loop"), CAPTIONS("Captions", "cap"),
}

/** Where a piece starts in a staggered In or Out: in reading order, reversed, or a seeded shuffle. */
enum class Order { FORWARD, BACKWARD, RANDOM }

/** What a preset's shape function sees for one piece of its unit. */
class AnimCtx internal constructor(
    val pieces: TextPieces,
    /** The piece's box at the preset's unit (letter, word, line or the whole block). */
    val box: Box,
    /** Index and count of the preset's unit (letter i of n, word i of n…). */
    val index: Int,
    val count: Int,
    val seed: Int,
    /** In and Out: the piece's own progress 0..1 before easing. */
    val q: Double,
    /** Loop: real seconds since the text started, and the speed factor. */
    val seconds: Double,
    val speed: Double,
) {
    val em: Double get() = pieces.em
    val block: Box get() = pieces.block

    /** Seeded number in [-1, 1) for this piece. */
    fun rand(salt: Int): Double = AnimRandom.signed(seed, index, salt)
}

/** What a caption preset sees for one piece (TXT-07 Captions). Times are microseconds from the text's start. */
class CaptionCtx internal constructor(
    val pieces: TextPieces,
    val box: Box,
    val word: Int,
    val line: Int,
    /** Letter index inside its word and the word's letter count (letter pieces; 0 and 1 for words). */
    val letterInWord: Int,
    val lettersInWord: Int,
    val nowUs: Long,
    val wordStartUs: Long,
    val wordEndUs: Long,
    val lineStartUs: Long,
    val lineEndUs: Long,
    val durationUs: Long,
    /** True if the word has letters to see (not only spaces). */
    val visibleWord: Boolean,
) {
    val em: Double get() = pieces.em
    val block: Box get() = pieces.block
    val speaking: Boolean get() = nowUs >= wordStartUs && nowUs < wordEndUs
}

/** How a preset moves. */
sealed interface Motion {
    /**
     * In and Out: [shape] gets the displacement k (0 = the normal look, 1 = fully away) for one piece. In
     * uses k = 1 − ease(q) and Out k = ease(q), where q is the piece's progress; pieces start one after
     * another across [window] of the duration in [order] (window 0: one step per piece, typewriter-style).
     */
    class Transition(val ease: Ease, val window: Double, val order: Order, val shape: (Double, AnimCtx) -> AnimState) : Motion

    /** Loop: [shape] gets seconds × speed since the text started, and runs for its whole duration. */
    class Cycle(val shape: (Double, AnimCtx) -> AnimState) : Motion

    /** Captions: [shape] gets the word's timing. */
    class Caption(val shape: (CaptionCtx) -> AnimState) : Motion
}

/** A text animation preset (TXT-07): one tile in the Animations panel. */
class AnimPreset internal constructor(
    val tab: AnimTab,
    val name: String,
    /** The finest piece it moves: the whole text, lines, words or letters. */
    val unit: PieceUnit,
    /** One line for docs/TEXT_ANIMATIONS.md. */
    val description: String,
    internal val motion: Motion,
) {
    val id: String = tab.idPrefix + "." + slug(name)

    /** Caption presets that use the highlight colour. */
    val usesHighlight: Boolean get() = id in HIGHLIGHT_IDS

    override fun toString(): String = id

    companion object {
        fun slug(name: String): String = name.lowercase(Locale.ROOT).replace("&", "and").replace(Regex("[^a-z0-9]+"), "_").trim('_')
        internal val HIGHLIGHT_IDS = setOf("cap.highlight_box", "cap.simple_karaoke", "cap.word_highlight")
    }
}

/** Builds a tab's presets in order. */
internal class PresetList(private val tab: AnimTab) {
    val list = ArrayList<AnimPreset>()

    fun t(name: String, unit: PieceUnit, ease: Ease, desc: String, window: Double = 1.0, order: Order = Order.FORWARD, shape: (Double, AnimCtx) -> AnimState) {
        list += AnimPreset(tab, name, unit, desc, Motion.Transition(ease, window, order, shape))
    }

    fun loop(name: String, unit: PieceUnit, desc: String, shape: (Double, AnimCtx) -> AnimState) {
        list += AnimPreset(tab, name, unit, desc, Motion.Cycle(shape))
    }

    fun caption(name: String, unit: PieceUnit, desc: String, shape: (CaptionCtx) -> AnimState) {
        list += AnimPreset(tab, name, unit, desc, Motion.Caption(shape))
    }
}
