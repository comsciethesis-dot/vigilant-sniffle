package com.vedit.core.model.text.anim

import com.vedit.core.model.visual.Transform3D
import kotlin.math.max

/** A mask in a piece's cell coordinates (0..1 across the drawn quad); soft edges per axis. */
data class CellMask(val x0: Double, val y0: Double, val x1: Double, val y1: Double, val softX: Double, val softY: Double)

/** Blinds in a piece's cell: stripe coordinate = cell coordinate × [scale] + [offset] (in the unit's box). */
data class CellBlinds(val count: Int, val amount: Double, val vertical: Boolean, val scale: Double, val offset: Double)

/** How to draw one piece at one moment. [matrix] takes the cell's unit square to block reference units. */
class PieceFrame(
    val piece: Piece,
    val matrix: DoubleArray,
    val opacity: Double,
    val blur: Double,
    val mul: Double,
    val whiten: Double,
    val echo: Echo?,
    val mask: CellMask?,
    val blinds: CellBlinds?,
    /** Captions: highlight colour amount, shown where the cell's x ≤ [wipeU]. */
    val highlight: Double,
    val wipeU: Double,
    val depth: Double,
    /** TXT-13 picture effects (RGB split, pixels, glitch, wave, tint). */
    val fx: PieceFx = PieceFx.NONE,
)

/** A caption highlight box: [matrix] takes the unit square to block reference units. */
class HighlightBox(val matrix: DoubleArray, val opacity: Double)

/**
 * Everything to draw a text at one moment. [normal] means it looks exactly as without animation (the
 * compositor then draws the plain text). [box] is the background box, drawn on its own when the pieces are
 * finer than the whole text. [depthSorted] pieces are back to front and must each be drawn whole in turn.
 */
class AnimFrame(
    val pieces: List<PieceFrame>,
    val box: PieceFrame?,
    val highlightBoxes: List<HighlightBox>,
    val normal: Boolean,
    val depthSorted: Boolean,
    val usesHighlight: Boolean,
)

/**
 * Evaluates a text's animations at one moment (TXT-07): pure, shared by the preview, the export (both through
 * Compositor.renderFrame) and the tile previews. In plays from the start for its length, Out ends at the end,
 * Loop and Captions run for the whole duration; they combine on every piece:
 * - movements compose, finest unit first (letter, then word, line and the whole text, each about its own
 *   box); within a unit, Captions, then In, Loop and Out;
 * - opacities and brightness multiply, so a piece shows only where every animation shows it;
 * - blur takes the largest; masks intersect; the strongest glow or shadow copy wins;
 * - the highlight colour and box come only from Captions.
 */
object TextAnimator {
    /** The finest unit the active presets of [anim] need, or null if there is nothing to animate. */
    fun unitFor(anim: TextAnimation?): PieceUnit? {
        if (anim == null) return null
        val units = AnimTab.entries.mapNotNull { TextAnimPresets.byId(anim.idOf(it))?.takeIf { p -> p.tab == it }?.unit }
        return units.maxByOrNull { it.ordinal }
    }

    /** True if [anim] has at least one preset to play. */
    fun hasAny(anim: TextAnimation?): Boolean = unitFor(anim) != null

    /**
     * The frame at [localUs] from the start of a text [durationUs] long, for [pieces] cut at [unitFor]'s unit
     * (or finer). [seed] fixes the random-looking presets (the clip's id hash), so every run draws the same.
     */
    fun evaluate(
        anim: TextAnimation,
        pieces: TextPieces,
        localUs: Long,
        durationUs: Long,
        seed: Int,
        timing: WordTimingSource = EstimatedWordTiming,
    ): AnimFrame {
        val active = ArrayList<Active>()
        val (inUs, outUs) = anim.effectiveDurations(durationUs)
        var boxFade = 1.0
        val captionPreset = TextAnimPresets.byId(anim.captionId)?.takeIf { it.tab == AnimTab.CAPTIONS }
        // Order of composition within a unit: Captions, In, Loop, Out.
        if (captionPreset != null) active += captionEntry(captionPreset, pieces, localUs, durationUs, timing)
        TextAnimPresets.byId(anim.inId)?.takeIf { it.tab == AnimTab.IN && inUs > 0 && localUs < inUs }?.let { p ->
            val progress = localUs.toDouble() / inUs
            active += transitionEntry(p, pieces, progress, seed, isIn = true)
            if (p.unit != PieceUnit.WHOLE) boxFade *= clamp01(progress)
        }
        TextAnimPresets.byId(anim.loopId)?.takeIf { it.tab == AnimTab.LOOP }?.let { p ->
            active += loopEntry(p, pieces, localUs / 1e6, anim.loopSpeed, seed)
        }
        TextAnimPresets.byId(anim.outId)?.takeIf { it.tab == AnimTab.OUT && outUs > 0 && localUs >= durationUs - outUs }?.let { p ->
            val progress = (localUs - (durationUs - outUs)).toDouble() / outUs
            active += transitionEntry(p, pieces, progress, seed, isIn = false)
            if (p.unit != PieceUnit.WHOLE) boxFade *= 1 - clamp01(progress)
        }
        return compose(pieces, active, boxFade, captionPreset)
    }

    /**
     * One preset alone at an exact [progress] (In and Out) or time ([seconds], Loop; [localUs], Captions), through
     * the same composition as [evaluate]. For tests and the tile previews.
     */
    fun evaluatePreset(p: AnimPreset, pieces: TextPieces, progress: Double, seconds: Double, durationUs: Long, seed: Int, speed: Double = 1.0): AnimFrame {
        val entry = when (p.tab) {
            AnimTab.IN -> transitionEntry(p, pieces, progress, seed, isIn = true)
            AnimTab.OUT -> transitionEntry(p, pieces, progress, seed, isIn = false)
            AnimTab.LOOP -> loopEntry(p, pieces, seconds, speed, seed)
            AnimTab.CAPTIONS -> captionEntry(p, pieces, (seconds * 1e6).toLong(), durationUs, EstimatedWordTiming)
        }
        val fade = when {
            p.unit == PieceUnit.WHOLE -> 1.0
            p.tab == AnimTab.IN -> clamp01(progress)
            p.tab == AnimTab.OUT -> 1 - clamp01(progress)
            else -> 1.0
        }
        return compose(pieces, listOf(entry), fade, p.takeIf { it.tab == AnimTab.CAPTIONS })
    }

    private fun compose(pieces: TextPieces, active: List<Active>, boxFade: Double, captionPreset: AnimPreset?): AnimFrame {
        val levels = Levels(pieces, active)
        var normal = boxFade == 1.0
        val frames = pieces.pieces.map { piece ->
            val states = levels.statesFor(piece)
            if (states.any { !it.first.isNormal() }) normal = false
            frameOf(piece, states, piece.cell, 1.0)
        }
        val box = if (pieces.unit == PieceUnit.WHOLE) null else {
            val whole = levels.at(PieceUnit.WHOLE, 0)
            frameOf(Piece(-1, 0, 0, pieces.block, pieces.block, -1, -1, -1), whole, pieces.block, boxFade)
        }
        val hboxes = if (captionPreset == null) emptyList() else highlightBoxes(levels, pieces)
        val sorted = frames.any { it.depth != 0.0 }
        return AnimFrame(
            pieces = if (sorted) frames.sortedBy { it.depth } else frames,
            box = box,
            highlightBoxes = hboxes,
            normal = normal && hboxes.isEmpty(),
            depthSorted = sorted,
            usesHighlight = captionPreset?.usesHighlight == true,
        )
    }

    // ---- Entries --------------------------------------------------------------------------------------

    /** One active preset: its state for unit [index] of [count] with box [box]. */
    private class Active(val unit: PieceUnit, val stateOf: (index: Int, count: Int, box: Box, piece: Piece) -> AnimState)

    private fun transitionEntry(p: AnimPreset, pieces: TextPieces, progress: Double, seed: Int, isIn: Boolean): Active {
        val m = p.motion as Motion.Transition
        var randomOrder: IntArray? = null
        return Active(p.unit) { i, n, box, _ ->
            val pos = when (m.order) {
                Order.FORWARD -> i
                Order.BACKWARD -> n - 1 - i
                Order.RANDOM -> (randomOrder ?: AnimRandom.order(seed, n, p.id.hashCode()).also { randomOrder = it })[i]
            }
            val (start, window) = when {
                m.window <= 0.0 -> pos.toDouble() / n to 1.0 / n
                n <= 1 -> 0.0 to 1.0
                else -> pos.toDouble() / (n - 1) * (1 - m.window) to m.window
            }
            // At the very end every piece is exactly done (no rounding left over from the stagger).
            val q = if (progress >= 1.0) 1.0 else clamp01((progress - start) / window)
            val e = m.ease.of(q)
            val k = if (isIn) 1 - e else e
            if (k == 0.0) AnimState.NORMAL else m.shape(k, AnimCtx(pieces, box, i, n, seed, q, 0.0, 1.0))
        }
    }

    private fun loopEntry(p: AnimPreset, pieces: TextPieces, seconds: Double, speed: Double, seed: Int): Active {
        val m = p.motion as Motion.Cycle
        val sp = speed.coerceIn(TextAnimation.MIN_SPEED, TextAnimation.MAX_SPEED)
        return Active(p.unit) { i, n, box, _ -> m.shape(seconds * sp, AnimCtx(pieces, box, i, n, seed, 0.0, seconds, sp)) }
    }

    private fun captionEntry(p: AnimPreset, pieces: TextPieces, localUs: Long, durationUs: Long, timing: WordTimingSource): Active {
        val m = p.motion as Motion.Caption
        val times = timing.timings(pieces.wordWeights, durationUs)
        val lineStart = LongArray(pieces.lineCount) { Long.MAX_VALUE }
        times.forEachIndexed { w, t -> if (pieces.wordWeights[w] > 0) { val l = pieces.wordLines[w]; if (l in lineStart.indices) lineStart[l] = minOf(lineStart[l], t.startUs) } }
        for (l in lineStart.indices) if (lineStart[l] == Long.MAX_VALUE) lineStart[l] = if (l == 0) 0 else lineStart[l - 1]
        fun lineEnd(l: Int): Long = if (l + 1 < lineStart.size) lineStart[l + 1] else durationUs
        return Active(p.unit) { _, _, box, piece ->
            val w = piece.word.coerceIn(0, times.size - 1)
            val t = times.getOrNull(w) ?: WordTime(0, durationUs)
            val l = pieces.wordLines.getOrElse(w) { 0 }
            val inWord = if (p.unit == PieceUnit.LETTER) piece.letter - pieces.wordFirstLetter.getOrElse(w) { 0 } else 0
            val letters = if (p.unit == PieceUnit.LETTER) pieces.wordLetterCounts.getOrElse(w) { 1 } else 1
            m.shape(CaptionCtx(pieces, box, w, l, inWord, letters, localUs, t.startUs, t.endUs, lineStart.getOrElse(l) { 0 }, lineEnd(l), durationUs, pieces.wordWeights.getOrElse(w) { 0 } > 0))
        }
    }

    // ---- Levels -----------------------------------------------------------------------------------------

    /** States of the active presets per unit, cached for the frame. */
    private class Levels(val pieces: TextPieces, val active: List<Active>) {
        private val cache = HashMap<Long, List<Pair<AnimState, Box>>>()

        fun count(unit: PieceUnit): Int = when (unit) {
            PieceUnit.WHOLE -> 1
            PieceUnit.LINE -> pieces.lineCount
            PieceUnit.WORD -> pieces.wordCount
            PieceUnit.LETTER -> pieces.letterCount
        }

        fun box(unit: PieceUnit, index: Int, piece: Piece): Box = when (unit) {
            PieceUnit.WHOLE -> pieces.block
            PieceUnit.LINE -> pieces.lines.getOrElse(index) { piece.box }
            PieceUnit.WORD -> pieces.words.getOrElse(index) { piece.box }
            PieceUnit.LETTER -> piece.box
        }

        fun indexOf(unit: PieceUnit, piece: Piece): Int = when (unit) {
            PieceUnit.WHOLE -> 0
            PieceUnit.LINE -> piece.line
            PieceUnit.WORD -> piece.word
            PieceUnit.LETTER -> piece.letter
        }

        /** The states at [unit] for unit [index] (a representative piece supplies the letter box). */
        fun at(unit: PieceUnit, index: Int, piece: Piece? = null): List<Pair<AnimState, Box>> {
            val key = unit.ordinal.toLong() shl 32 or (index.toLong() and 0xFFFFFFFFL)
            cache[key]?.let { return it }
            val p = piece ?: representative(unit, index)
            val b = box(unit, index, p)
            val n = count(unit)
            val out = active.filter { it.unit == unit }.map { it.stateOf(index, n, b, p) to b }
            cache[key] = out
            return out
        }

        private fun representative(unit: PieceUnit, index: Int): Piece {
            val p = when (unit) {
                PieceUnit.WHOLE -> pieces.pieces.firstOrNull()
                PieceUnit.LINE -> pieces.pieces.firstOrNull { it.line == index }
                PieceUnit.WORD -> pieces.pieces.firstOrNull { it.word == index }
                PieceUnit.LETTER -> pieces.pieces.firstOrNull { it.letter == index }
            }
            return p ?: Piece(-1, 0, 0, pieces.block, pieces.block, -1, index, -1)
        }

        /** Every state that applies to [piece], finest unit first. */
        fun statesFor(piece: Piece): List<Pair<AnimState, Box>> {
            val out = ArrayList<Pair<AnimState, Box>>()
            for (unit in PieceUnit.entries.reversed()) {
                if (unit.ordinal > pieces.unit.ordinal) continue
                val i = indexOf(unit, piece)
                if (i < 0) continue
                out += at(unit, i, if (unit == PieceUnit.LETTER) piece else null)
            }
            return out
        }
    }

    private fun highlightBoxes(levels: Levels, pieces: TextPieces): List<HighlightBox> {
        if (pieces.unit.ordinal < PieceUnit.WORD.ordinal) return emptyList()
        val out = ArrayList<HighlightBox>()
        for (w in 0 until pieces.wordCount) {
            if (pieces.wordWeights[w] == 0) continue
            val line = pieces.wordLines[w]
            val states = levels.at(PieceUnit.WORD, w) + levels.at(PieceUnit.LINE, line).takeIf { pieces.unit.ordinal >= PieceUnit.LINE.ordinal }.orEmpty() + levels.at(PieceUnit.WHOLE, 0)
            val hbox = states.maxOfOrNull { it.first.hbox } ?: 0.0
            if (hbox <= 0.0) continue
            val r = pieces.words[w].grow(0.12 * pieces.em, 0.04 * pieces.em)
            var m = Transform3D.identity()
            for ((s, b) in states.asReversed()) m = Transform3D.multiply(m, matrixOf(s, b))
            val opacity = states.fold(1.0) { a, (s, _) -> a * clamp01(s.opacity) }
            out += HighlightBox(Transform3D.multiply(m, Transform3D.rectFromUnit(r.x, r.y, r.w, r.h)), hbox * opacity)
        }
        return out
    }

    // ---- Composition ---------------------------------------------------------------------------------

    /** [states] (finest first) composed for a piece drawn over [cell]. */
    private fun frameOf(piece: Piece, states: List<Pair<AnimState, Box>>, cell: Box, fade: Double): PieceFrame {
        var m = Transform3D.identity()
        var opacity = fade
        var blur = 0.0
        var mul = 1.0
        var keep = 1.0
        var echo: Echo? = null
        var mask: CellMask? = null
        var blinds: CellBlinds? = null
        var highlight = 0.0
        var wipeU = Mask.OPEN
        var depth = 0.0
        var fx = PieceFx.NONE
        // Coarsest applied last: M = whole · line · word · letter.
        for ((s, b) in states.asReversed()) m = Transform3D.multiply(m, matrixOf(s, b))
        for ((s, b) in states) {
            opacity *= clamp01(s.opacity)
            blur = max(blur, s.blur)
            mul *= s.mul
            keep *= 1 - clamp01(s.whiten)
            if (s.echo != null && (echo == null || s.echo.opacity > echo.opacity)) echo = s.echo
            s.mask?.let { mk ->
                val c = toCell(mk, b, cell)
                mask = mask?.let { CellMask(max(it.x0, c.x0), max(it.y0, c.y0), minOf(it.x1, c.x1), minOf(it.y1, c.y1), max(it.softX, c.softX), max(it.softY, c.softY)) } ?: c
            }
            if (blinds == null) s.blinds?.let { bl ->
                blinds = if (bl.vertical) CellBlinds(bl.count, bl.amount, true, cell.w / b.w, (cell.x - b.x) / b.w)
                else CellBlinds(bl.count, bl.amount, false, cell.h / b.h, (cell.y - b.y) / b.h)
            }
            if (s.highlight > highlight) {
                highlight = s.highlight
                wipeU = if (s.wipe >= 1.0) Mask.OPEN else (b.x + s.wipe * b.w - cell.x) / cell.w
            }
            depth += s.depth
            fx = fx.with(s)
        }
        return PieceFrame(piece, Transform3D.multiply(m, Transform3D.rectFromUnit(cell.x, cell.y, cell.w, cell.h)), opacity, blur, mul, 1 - keep, echo, mask, blinds, highlight, wipeU, depth, fx)
    }

    private fun toCell(m: Mask, unit: Box, cell: Box): CellMask {
        fun cx(f: Double) = if (kotlin.math.abs(f) >= Mask.OPEN) f else (unit.x + f * unit.w - cell.x) / cell.w
        fun cy(f: Double) = if (kotlin.math.abs(f) >= Mask.OPEN) f else (unit.y + f * unit.h - cell.y) / cell.h
        return CellMask(cx(m.x0), cy(m.y0), cx(m.x1), cy(m.y1), m.soft * unit.w / cell.w, m.soft * unit.h / cell.h)
    }

    /** The matrix of [s] about its pivot in [b] (block reference units). */
    fun matrixOf(s: AnimState, b: Box): DoubleArray {
        if (!s.moves) return Transform3D.identity()
        val px = b.x + s.px * b.w
        val py = b.y + s.py * b.h
        var m = Transform3D.translate(px + s.tx, py + s.ty)
        if (s.rx != 0.0 || s.ry != 0.0) {
            m = Transform3D.multiply(m, Transform3D.perspective(PERSPECTIVE * max(b.w, b.h)))
            if (s.rx != 0.0) m = Transform3D.multiply(m, Transform3D.rotateX(s.rx))
            if (s.ry != 0.0) m = Transform3D.multiply(m, Transform3D.rotateY(s.ry))
        }
        if (s.rot != 0.0) m = Transform3D.multiply(m, Transform3D.rotateZ(s.rot))
        if (s.skew != 0.0) m = Transform3D.multiply(m, Transform3D.skewX(s.skew))
        if (s.sx != 1.0 || s.sy != 1.0) m = Transform3D.multiply(m, Transform3D.scale(s.sx, s.sy))
        return Transform3D.multiply(m, Transform3D.translate(-px, -py))
    }

    /** Camera distance for flips, as a multiple of the turning box's longer side. */
    const val PERSPECTIVE = 2.0
}
