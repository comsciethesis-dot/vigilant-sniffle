package com.vedit.core.model.text.anim

import com.vedit.core.model.visual.Transform3D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * TXT-07 and TXT-13: the 236 presets (148 basic, 88 effect-heavy), their names and order, their ends, and that
 * each looks different from the rest.
 */
class TextAnimPresetsTest {
    private val inNames = listOf(
        "Fade In", "Gradual Glow", "Shadow In", "Flash In", "Blur In", "Dim to Bright", "Light On", "Typewriter I", "Typewriter II", "Typewriter III",
        "Type One", "Wipe Right", "Wipe Left", "Wipe Up", "Wipe Down", "Unfold", "Roll In", "Curtain Open", "Split Horizontal", "Split Vertical",
        "Blinds In", "Erase In", "Slide Right", "Slide Left", "Slide Up", "Slide Down", "Push Right", "Push Left", "Push Up", "Push Down",
        "Swing In", "Pendulum In", "Sway In", "Glide In", "Zoom In", "Zoom Out", "Pop Up", "Pop Down", "Bounce In", "Smooth Bounce",
        "Mini Zoom", "Drop In", "Rise Up", "Expand", "Compress", "Blow Up", "Spin In", "Flip Up", "Flip Down", "Flip Left",
        "Flip Right", "Rotate In", "Twirl In", "Tumble In", "Random", "Shuffle", "Word by Word", "Letter by Letter", "Fly In", "Float In",
        "Fall In", "Rain Down", "Rise Letter", "Slide & Fade", "Pop & Fade",
    )
    private val inFxNames = listOf(
        "Glitch In", "Digital In", "Pixel In", "Pixel Drop", "RGB In", "Chroma Zoom", "Rainbow In", "Colour Sweep", "Wavy In", "Liquid In",
        "Heat Haze In", "Neon Flicker In", "Spotlight", "Scanline In", "TV On", "Glitch Letters", "Shatter In", "Swirl In", "Vortex In", "Elastic In",
        "Jelly In", "Rubber Band", "Speed In", "Whip In", "Burst In", "Ghost In", "Cascade", "Domino", "Letter Flip", "Ocean In",
        "Stamp", "Hologram In", "Sparkle In", "Ink Bleed", "Rise & Shine", "Chroma Wipe",
    )
    private val outFxNames = listOf(
        "Glitch Out", "Digital Out", "Pixel Out", "RGB Out", "Chroma Zoom Out", "Rainbow Out", "Wavy Out", "Melt", "Heat Haze Out", "Neon Flicker Out",
        "TV Off", "Scanline Out", "Glitch Letters Out", "Shatter Out", "Swirl Out", "Vortex Out", "Jelly Out", "Speed Out", "Whip Out", "Burst Out",
        "Ghost Out", "Evaporate", "Hologram Out", "Dissolve", "Domino Out", "Letter Flip Out", "Ink Out", "Sink",
    )
    private val loopFxNames = listOf(
        "Glitch", "RGB Split", "Pixel Pulse", "Rainbow", "Rainbow Wave", "Wavy", "Liquid", "Neon", "Hologram", "Heat Haze", "Jelly", "Wobble",
        "Rubber", "Glow Pulse", "Shadow Orbit", "Orbit", "Zigzag", "Tilt", "Swing 3D", "Chroma Shake", "Static", "Dreamy", "Pixel Wave", "Disco",
    )
    private val outNames = listOf(
        "Fade Out", "Gradual Dim", "Flash Out", "Shadow Out", "Blur Out", "Bright to Dim", "Typewriter Out", "Wipe Right Out", "Wipe Left Out", "Wipe Up Out",
        "Wipe Down Out", "Fold Up", "Curtain Close", "Split Out", "Blinds Out", "Erase Out", "Slide Right Out", "Slide Left Out", "Slide Up Out", "Slide Down Out",
        "Push Out Up", "Push Out Down", "Push Out Left", "Push Out Right", "Swing Out", "Zoom Out", "Zoom In Out", "Shrink", "Pop Out", "Bounce Out",
        "Drop Out", "Fly Out", "Float Away", "Blow Out", "Spin Out", "Rotate Out 1", "Rotate Out 2", "Flip Out Up", "Flip Out Down", "Flip Out Left",
        "Flip Out Right", "Twirl Out", "Random Out",
    )
    private val loopNames = listOf(
        "Wave", "Swing", "Pendulum", "Seesaw", "Sway", "Float", "Drift", "Hover", "Ripple", "Pulse", "Heartbeat", "Breathe", "Throb", "Bounce", "Hop",
        "Jump", "Pump", "Spin", "Rotate", "Clockwise", "Counter-Clockwise", "Jitter", "Shake", "Hard Shake", "Vibrate", "Tremble", "Flash", "Blink", "Strobe", "Donut",
    )
    private val captionNames = listOf(
        "Word by Word", "Line by Line", "Basic Pop", "Fade Word", "Highlight Box", "Simple Karaoke", "Slide Up", "Typewriter Caption", "Word Highlight", "One Word at a Time",
    )

    private val text = "ABC DEF\nGHIJ"
    private val letters = TextPieces.monospace(text, PieceUnit.LETTER)
    private val em = letters.em
    private val seed = "c42".hashCode()

    @Test fun all236PresetsExistWithTheExactNamesAndOrder() {
        assertEquals(inNames + inFxNames, TextAnimPresets.IN.map { it.name })
        assertEquals(outNames + outFxNames, TextAnimPresets.OUT.map { it.name })
        assertEquals(loopNames + loopFxNames, TextAnimPresets.LOOP.map { it.name })
        assertEquals(captionNames, TextAnimPresets.CAPTIONS.map { it.name })
        assertEquals(88, inFxNames.size + outFxNames.size + loopFxNames.size)
        assertEquals(236, TextAnimPresets.ALL.size)
        assertEquals(236, TextAnimPresets.ALL.map { it.id }.toSet().size)
        assertTrue(TextAnimPresets.ALL.all { it.description.isNotBlank() })
        assertEquals(setOf("cap.highlight_box", "cap.simple_karaoke", "cap.word_highlight"), TextAnimPresets.ALL.filter { it.usesHighlight }.map { it.id }.toSet())
    }

    @Test fun everyPresetEvaluatesToFiniteValuesAtEveryFrame() {
        val durationUs = 3_000_000L
        for (p in TextAnimPresets.ALL) for (unit in PieceUnit.entries.filter { it.ordinal >= p.unit.ordinal }) {
            val pieces = TextPieces.monospace(text, unit)
            val anim = TextAnimation().with(p.tab, p.id)
            for (frame in 0..90) {
                val f = TextAnimator.evaluate(anim, pieces, frame * 33_333L, durationUs, seed)
                for (pf in f.pieces + listOfNotNull(f.box)) {
                    assertTrue("${p.id} matrix at frame $frame", pf.matrix.all { it.isFinite() })
                    assertTrue("${p.id} values at frame $frame", listOf(pf.opacity, pf.blur, pf.mul, pf.whiten, pf.depth).all { it.isFinite() })
                    with(pf.fx) {
                        assertTrue("${p.id} effects at frame $frame", listOf(split, pixel, glitch, glitchStep, wave, wavePhase, tint, hue).all { it.isFinite() })
                        assertTrue("${p.id} effect ranges at frame $frame", pixel >= 0 && glitch >= 0 && tint in 0.0..1.0)
                    }
                    // The picture never goes behind the viewer (w > 0 at the cell's corners).
                    for ((u, v) in CORNERS) assertTrue("${p.id} w at frame $frame", Transform3D.wOf(pf.matrix, u, v) > 0)
                }
            }
        }
    }

    @Test fun everyInPresetEndsExactlyAtTheNormalLookAndApproachesItSmoothly() {
        for (p in TextAnimPresets.IN) {
            val end = TextAnimator.evaluatePreset(p, letters, 1.0, 0.0, 1, seed)
            assertTrue("${p.name} at the end", end.normal)
            end.pieces.forEach { assertNormal(p.name, it, exact = true) }
            // Typewriters step by design; every other preset glides into the normal look.
            if (!p.steps) TextAnimator.evaluatePreset(p, letters, 1 - 1e-7, 0.0, 1, seed).pieces.forEach { assertNormal("${p.name} just before the end", it, exact = false) }
            // And it really starts away from the normal look.
            assertTrue("${p.name} starts changed", !TextAnimator.evaluatePreset(p, letters, 0.0, 0.0, 1, seed).normal)
        }
    }

    @Test fun everyOutPresetStartsExactlyAtTheNormalLook() {
        for (p in TextAnimPresets.OUT) {
            val start = TextAnimator.evaluatePreset(p, letters, 0.0, 0.0, 1, seed)
            assertTrue("${p.name} at the start", start.normal)
            start.pieces.forEach { assertNormal(p.name, it, exact = true) }
            if (!p.steps) TextAnimator.evaluatePreset(p, letters, 1e-7, 0.0, 1, seed).pieces.forEach { assertNormal("${p.name} just after the start", it, exact = false) }
            assertTrue("${p.name} ends changed", !TextAnimator.evaluatePreset(p, letters, 0.999, 0.0, 1, seed).normal)
        }
    }

    @Test fun noTwoPresetsInATabMoveTheSame() {
        val report = StringBuilder()
        var worst = Double.MAX_VALUE
        for (tab in AnimTab.entries) {
            val presets = TextAnimPresets.of(tab)
            val signatures = presets.map { signature(it) }
            for (i in presets.indices) for (j in i + 1 until presets.size) {
                val d = distance(signatures[i], signatures[j])
                worst = minOf(worst, d)
                if (d < MIN_DIFFERENCE) report.append("${presets[i].name} ~ ${presets[j].name}: $d\n")
            }
        }
        println("Smallest difference between two presets of a tab: $worst")
        assertTrue("Presets too alike (threshold $MIN_DIFFERENCE):\n$report", report.isEmpty())
    }

    @Test fun flashBlinkAndStrobeNeverExceedThreeFlashesPerSecond() {
        for (name in listOf("Flash", "Blink", "Strobe")) {
            val p = TextAnimPresets.LOOP.first { it.name == name }
            for (speed in listOf(TextAnimation.MIN_SPEED, 1.0, 1.5, TextAnimation.MAX_SPEED)) {
                val whole = TextPieces.monospace(text, PieceUnit.WHOLE)
                val rate = 1000
                val lum = (0 until 10 * rate).map { i ->
                    val f = TextAnimator.evaluatePreset(p, whole, 0.0, i.toDouble() / rate, 1, seed, speed).pieces.single()
                    f.opacity * f.mul * (1 + f.whiten)
                }
                val mid = (lum.max() + lum.min()) / 2
                val rises = (1 until lum.size).filter { lum[it - 1] < mid && lum[it] >= mid }
                assertTrue("$name flashes at all", rises.size >= 2)
                for (start in rises) {
                    val inSecond = rises.count { it >= start && it < start + rate }
                    assertTrue("$name at speed $speed: $inSecond flashes in one second", inSecond <= 3)
                }
            }
        }
    }

    @Test fun randomPresetsGiveTheSameResultOnEveryRun() {
        val random = listOf(
            "in.random", "in.shuffle", "in.rain_down", "in.tumble_in", "out.random_out", "loop.jitter", "loop.shake", "loop.hard_shake", "loop.tremble",
            "in.glitch_in", "in.shatter_in", "out.glitch_out", "out.dissolve", "loop.glitch", "loop.static", "loop.chroma_shake",
        )
        for (id in random) {
            val p = TextAnimPresets.byId(id)!!
            assertEquals(id, signature(p).toList(), signature(p).toList())
        }
        // The randomness is a pure function of the seed: fixed values, the same on every machine.
        assertEquals(listOf(1, 5, 3, 4, 0, 2), AnimRandom.order(42, 6, 9).toList())
        assertEquals(0.4414971262622, AnimRandom.unit(42, 7, 3), 1e-12)
        // Another clip (another seed) looks different.
        val shake = TextAnimPresets.byId("loop.hard_shake")!!
        val a = TextAnimator.evaluatePreset(shake, letters, 0.0, 0.5, 1, 1).pieces[0].matrix
        val b = TextAnimator.evaluatePreset(shake, letters, 0.0, 0.5, 1, 2).pieces[0].matrix
        assertTrue(a.indices.any { abs(a[it] - b[it]) > 1e-6 })
    }

    @Test fun searchFindsByNameAcrossAllTabs() {
        val flips = TextAnimPresets.search("flip")
        assertEquals(10, flips.size)
        assertTrue(flips.all { "flip" in it.name.lowercase() })
        assertEquals(setOf(AnimTab.IN, AnimTab.OUT), flips.map { it.tab }.toSet())
        assertEquals(listOf("in.word_by_word", "cap.word_by_word"), TextAnimPresets.search("WORD BY").map { it.id })
        assertTrue(TextAnimPresets.search("  ").isEmpty())
    }

    // ---- Helpers ---------------------------------------------------------------------------------------

    private val AnimPreset.steps: Boolean get() = (motion as? Motion.Transition)?.ease == Ease.STEP

    private fun assertNormal(what: String, f: PieceFrame, exact: Boolean) {
        val tol = if (exact) 1e-9 else 0.5
        val expected = Transform3D.rectFromUnit(f.piece.cell.x, f.piece.cell.y, f.piece.cell.w, f.piece.cell.h)
        for ((u, v) in CORNERS) {
            val a = Transform3D.apply(f.matrix, u, v)
            val b = Transform3D.apply(expected, u, v)
            assertTrue("$what: corner moved by ${abs(a.x - b.x) + abs(a.y - b.y)}", abs(a.x - b.x) <= tol && abs(a.y - b.y) <= tol)
        }
        val t = if (exact) 0.0 else 0.01
        assertTrue("$what opacity ${f.opacity}", f.opacity >= 1 - t)
        assertTrue("$what blur", f.blur <= t * em)
        assertTrue("$what brightness", abs(f.mul - 1) <= t && f.whiten <= t)
        assertTrue("$what glow or shadow", (f.echo?.opacity ?: 0.0) <= t)
        assertTrue("$what blinds", (f.blinds?.amount ?: 1.0) >= 1 - t)
        f.mask?.let { m -> for ((u, v) in INNER) assertTrue("$what mask at $u,$v", maskAlpha(m, u, v) >= 1 - t) }
        with(f.fx) {
            assertTrue("$what split, pixels, glitch or wave", abs(split) <= t * em && pixel <= t * em && glitch <= t * em && abs(wave) <= t * em)
            assertTrue("$what tint", tint <= t)
        }
    }

    /** Sampled look of a preset on [letters]: per sample and piece, its cell corners (in ems) and its shading. */
    private fun signature(p: AnimPreset): DoubleArray {
        val out = ArrayList<Double>()
        val samples: List<Pair<Double, Double>> = when (p.tab) {
            AnimTab.IN, AnimTab.OUT -> (0 until 10).map { (0.05 + it * 0.1) to 0.0 }
            AnimTab.LOOP -> (0 until 40).map { 0.0 to it * 0.1 }
            AnimTab.CAPTIONS -> (0 until 30).map { 0.0 to it * 0.1 }
        }
        for ((progress, seconds) in samples) {
            val f = TextAnimator.evaluatePreset(p, letters, progress, seconds, 3_000_000, seed)
            for (pf in f.pieces.sortedBy { it.piece.index }) {
                for ((u, v) in CORNERS) {
                    val c = Transform3D.apply(pf.matrix, u, v)
                    out += c.x / em; out += c.y / em
                }
                // Where the piece shows: opacity times mask and blinds on a 5 × 5 grid of the cell.
                for (gu in 0 until 5) for (gv in 0 until 5) {
                    val u = 0.1 + gu * 0.2; val v = 0.1 + gv * 0.2
                    out += pf.opacity * (pf.mask?.let { maskAlpha(it, u, v) } ?: 1.0) * (pf.blinds?.let { blindsAlpha(it, u, v) } ?: 1.0)
                }
                out += pf.blur / em * 4
                out += pf.mul; out += pf.whiten
                out += pf.echo?.opacity ?: 0.0
                out += (pf.echo?.dy ?: 0.0) / em
                out += pf.highlight * (if (pf.wipeU >= Mask.OPEN) 1.0 else pf.wipeU.coerceIn(0.0, 1.0))
                out += f.highlightBoxes.sumOf { it.opacity }
                // TXT-13 effects: sizes in quarter ems, the tint as a point on the colour wheel.
                with(pf.fx) {
                    out += split / em * 4; out += pixel / em * 4; out += glitch / em * 4; out += wave / em * 4
                    out += tint * kotlin.math.cos(Math.toRadians(hue)); out += tint * kotlin.math.sin(Math.toRadians(hue))
                }
            }
        }
        return out.toDoubleArray()
    }

    private fun distance(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0
        for (i in a.indices) s += (a[i] - b[i]) * (a[i] - b[i])
        return sqrt(s / a.size)
    }

    private fun blindsAlpha(b: CellBlinds, u: Double, v: Double): Double {
        val c = (if (b.vertical) u else v) * b.scale + b.offset
        val f = c * b.count - kotlin.math.floor(c * b.count)
        return if (f < b.amount) 1.0 else 0.0
    }

    private fun maskAlpha(m: CellMask, u: Double, v: Double): Double {
        fun edge(d: Double, soft: Double) = if (soft > 0) (d / soft).coerceIn(0.0, 1.0) else if (d >= 0) 1.0 else 0.0
        return edge(u - m.x0, m.softX) * edge(m.x1 - u, m.softX) * edge(v - m.y0, m.softY) * edge(m.y1 - v, m.softY)
    }

    private companion object {
        /** Root-mean-square difference (ems, opacity…) below which two presets would look alike. */
        const val MIN_DIFFERENCE = 0.02
        val CORNERS = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0, 0.0 to 1.0)
        val INNER = listOf(0.5 to 0.5, 0.3 to 0.3, 0.7 to 0.3, 0.3 to 0.7, 0.7 to 0.7)
    }
}
