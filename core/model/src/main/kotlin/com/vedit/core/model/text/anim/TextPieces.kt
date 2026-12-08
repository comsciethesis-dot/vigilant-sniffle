package com.vedit.core.model.text.anim

/** A rectangle in text reference units (x right, y down). */
data class Box(val x: Double, val y: Double, val w: Double, val h: Double) {
    val cx: Double get() = x + w / 2
    val cy: Double get() = y + h / 2
    val right: Double get() = x + w
    val bottom: Double get() = y + h

    fun union(o: Box): Box {
        val l = minOf(x, o.x); val t = minOf(y, o.y)
        return Box(l, t, maxOf(right, o.right) - l, maxOf(bottom, o.bottom) - t)
    }

    fun grow(dx: Double, dy: Double): Box = Box(x - dx, y - dy, w + 2 * dx, h + 2 * dy)
}

/** How finely a text is cut for an animation: coarse to fine. */
enum class PieceUnit { WHOLE, LINE, WORD, LETTER }

/**
 * One piece of a laid-out text (M3 Part D): a grapheme cluster, a word, a line or the whole text, so an emoji
 * or a letter with combining marks is never cut apart. [box] is its place in the text block (the letter's
 * advance across its line's height); [cell] is that box with room around it for outline, shadow, glow and
 * blur, which is what is drawn. [start]..[end] are the characters it holds.
 */
data class Piece(
    val index: Int,
    val start: Int,
    val end: Int,
    val box: Box,
    val cell: Box,
    /** Index of its letter, word and line (−1 where the unit is coarser). */
    val letter: Int,
    val word: Int,
    val line: Int,
    /** A space or other blank grapheme (nothing to see unless underlined). */
    val blank: Boolean = false,
)

/**
 * A text laid out and cut into pieces of [unit] (pure geometry; built by the renderer from Android's text
 * layout, or by tests). [block] is the whole drawn block; [words] and [lines] are the boxes of each word and
 * line; [wordWeights] the number of visible characters in each word (caption timing); [em] the font size.
 * [canvasW] and [canvasH] are the canvas in reference units, for presets that fly in from off screen.
 */
data class TextPieces(
    val unit: PieceUnit,
    val pieces: List<Piece>,
    val block: Box,
    val lines: List<Box>,
    val words: List<Box>,
    /** Line of each word. */
    val wordLines: List<Int>,
    val wordWeights: List<Int>,
    /** Number of letters (graphemes) in each word, and the letter index where each word starts. */
    val wordLetterCounts: List<Int>,
    val wordFirstLetter: List<Int>,
    val letterCount: Int,
    val em: Double,
    val canvasW: Double,
    val canvasH: Double,
) {
    val wordCount: Int get() = words.size
    val lineCount: Int get() = lines.size

    companion object {
        /**
         * A text cut into graphemes with a monospace advance of 0.6 em and a line height of 1.2 em, centred
         * lines: used by tests and wherever no real layout is needed. Graphemes are code points here.
         */
        fun monospace(text: String, unit: PieceUnit, em: Double = 72.0, margin: Double = 10.0, canvasW: Double = 1080.0, canvasH: Double = 1920.0): TextPieces {
            val lines = text.split('\n')
            val adv = 0.6 * em
            val lh = 1.2 * em
            val width = lines.maxOf { it.codePointCount(0, it.length) } * adv
            val glyphs = ArrayList<Glyph>()
            var offset = 0
            lines.forEachIndexed { li, line ->
                val n = line.codePointCount(0, line.length)
                val x0 = margin + (width - n * adv) / 2
                var i = 0; var k = 0
                while (i < line.length) {
                    val cp = line.codePointAt(i)
                    val len = Character.charCount(cp)
                    glyphs += Glyph(offset + i, offset + i + len, Box(x0 + k * adv, margin + li * lh, adv, lh), li, Character.isWhitespace(cp))
                    i += len; k++
                }
                offset += line.length + 1
            }
            val block = Box(0.0, 0.0, width + 2 * margin, lines.size * lh + 2 * margin)
            return build(unit, glyphs, block, em, margin, canvasW, canvasH)
        }

        /** A grapheme with its box and line, for [build]. */
        data class Glyph(val start: Int, val end: Int, val box: Box, val line: Int, val blank: Boolean)

        /**
         * Pieces of [unit] from graphemes in reading order. Words are runs of non-blank graphemes on a line;
         * a blank belongs to the word before it on its line (so it appears with it). Cells are boxes grown by
         * [cellMargin] on every side.
         */
        fun build(unit: PieceUnit, glyphs: List<Glyph>, block: Box, em: Double, cellMargin: Double, canvasW: Double, canvasH: Double): TextPieces {
            val wordOf = IntArray(glyphs.size)
            val wordBoxes = ArrayList<Box?>()
            val wordLines = ArrayList<Int>()
            val weights = ArrayList<Int>()
            val counts = ArrayList<Int>()
            val firsts = ArrayList<Int>()
            var current = -1
            var prevBlank = true
            var prevLine = -1
            glyphs.forEachIndexed { i, g ->
                if (current < 0 || g.line != prevLine || (!g.blank && prevBlank)) {
                    current++; wordBoxes += null; wordLines += g.line; weights += 0; counts += 0; firsts += i
                }
                wordOf[i] = current
                counts[current] = counts[current] + 1
                if (!g.blank) {
                    weights[current] = weights[current] + 1
                    wordBoxes[current] = wordBoxes[current]?.union(g.box) ?: g.box
                }
                prevBlank = g.blank
                prevLine = g.line
            }
            // A run of blanks alone (for example a line of spaces) is a word with no letters to see.
            val words = wordBoxes.mapIndexed { w, b -> b ?: glyphs[firsts[w]].box }
            val lineCount = (glyphs.maxOfOrNull { it.line } ?: -1) + 1
            val lines = (0 until lineCount).map { l ->
                glyphs.filter { it.line == l && !it.blank }.map { it.box }.reduceOrNull(Box::union)
                    ?: glyphs.firstOrNull { it.line == l }?.box ?: block
            }
            fun cell(b: Box) = b.grow(cellMargin, cellMargin)
            val pieces = when (unit) {
                PieceUnit.WHOLE -> listOf(Piece(0, 0, glyphs.lastOrNull()?.end ?: 0, block, cell(block), -1, -1, -1))
                PieceUnit.LETTER -> glyphs.mapIndexed { i, g -> Piece(i, g.start, g.end, g.box, cell(g.box), i, wordOf[i], g.line, g.blank) }
                PieceUnit.WORD -> words.indices.map { w ->
                    val gs = glyphs.indices.filter { wordOf[it] == w }
                    Piece(w, glyphs[gs.first()].start, glyphs[gs.last()].end, words[w], cell(words[w]), -1, w, wordLines[w], weights[w] == 0)
                }
                PieceUnit.LINE -> lines.indices.mapNotNull { l ->
                    val gs = glyphs.filter { it.line == l }
                    if (gs.isEmpty()) null else Piece(l, gs.first().start, gs.last().end, lines[l], cell(lines[l]), -1, -1, l, gs.all { it.blank })
                }.mapIndexed { i, p -> p.copy(index = i) }
            }
            return TextPieces(unit, pieces, block, lines, words, wordLines, weights, counts, firsts, glyphs.size, em, canvasW, canvasH)
        }
    }
}
