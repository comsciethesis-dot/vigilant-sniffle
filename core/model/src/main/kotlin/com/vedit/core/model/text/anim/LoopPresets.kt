package com.vedit.core.model.text.anim

import com.vedit.core.model.text.anim.PieceUnit.LETTER
import com.vedit.core.model.text.anim.PieceUnit.WHOLE
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * The 30 Loop presets (TXT-07). They run for the text's whole duration at the speed set on the slider.
 * Flash, Blink and Strobe never exceed [MAX_FLASHES_PER_SECOND] at any speed (photosensitive safety):
 * their rate is capped in real time, not in sped-up time.
 */
internal object LoopPresets {
    /** At most three flashes in any second (WCAG 2.3.1 general flash threshold). */
    const val MAX_FLASHES_PER_SECOND = 3.0

    private fun wave(x: Double) = sin(2 * PI * x)
    private fun frac(x: Double) = x - floor(x)
    private fun bump(x: Double, c: Double, w: Double): Double = max(0.0, 1 - ((x - c) / w).pow(2)).pow(2)

    /** Phase of a flashing preset with [base] flashes per second at speed 1, capped at three per second. */
    fun flashPhase(c: AnimCtx, base: Double): Double = c.seconds * minOf(base * c.speed, MAX_FLASHES_PER_SECOND)

    val ALL: List<AnimPreset> = PresetList(AnimTab.LOOP).apply {
        loop("Wave", LETTER, "Letters rise and fall in a wave that runs along the text.") { s, c -> AnimState(ty = -0.22 * c.em * wave(s / 1.2 - c.index * 0.12)) }
        loop("Swing", WHOLE, "The text swings gently from its top, like a hanging sign.") { s, _ -> AnimState(rot = 10 * wave(s / 1.6), py = 0.0) }
        loop("Pendulum", WHOLE, "The text swings slowly and widely from a point high above it.") { s, _ -> AnimState(rot = 22 * wave(s / 2.4), py = -1.5) }
        loop("Seesaw", WHOLE, "The text tips left and right on a point under its middle.") { s, _ -> AnimState(rot = 9 * wave(s / 1.3), py = 1.0) }
        loop("Sway", LETTER, "Each letter rocks on its feet, a little after the one before.") { s, c -> AnimState(rot = 10 * wave(s / 1.5 - c.index * 0.1), py = 1.0) }
        loop("Float", WHOLE, "The text bobs slowly up and down.") { s, c -> AnimState(ty = -0.18 * c.em * wave(s / 2.5)) }
        loop("Drift", WHOLE, "The text drifts in a slow figure of eight.") { s, c -> AnimState(tx = 0.35 * c.em * wave(s / 3.2), ty = 0.12 * c.em * wave(s / 1.6)) }
        loop("Hover", WHOLE, "The text hovers with a quick small bob over a soft shadow that shrinks as it rises.") { s, c ->
            val up = 0.5 + 0.5 * wave(s)
            AnimState(ty = -0.12 * c.em * up, echo = Echo(0.45 - 0.2 * up, (0.1 + 0.06 * up) * c.em, 0.0, (0.3 + 0.12 * up) * c.em, white = false))
        }
        loop("Ripple", LETTER, "A swelling runs along the letters like a ripple.") { s, c ->
            val v = max(0.0, wave(s / 1.1 - c.index * 0.08)).pow(2)
            AnimState(sx = 1 + 0.3 * v, sy = 1 + 0.3 * v, py = 1.0)
        }
        loop("Pulse", WHOLE, "The text grows and shrinks smoothly, once a second.") { s, _ -> val v = 1 + 0.08 * wave(s); AnimState(sx = v, sy = v) }
        loop("Heartbeat", WHOLE, "The text beats twice, lub-dub, then rests.") { s, _ ->
            val x = frac(s / 1.1)
            val v = 1 + 0.18 * (bump(x, 0.06, 0.08) + 0.7 * bump(x, 0.26, 0.08))
            AnimState(sx = v, sy = v)
        }
        loop("Breathe", WHOLE, "The text slowly breathes in and out, swelling and softening.") { s, _ ->
            val v = wave(s / 4); AnimState(sx = 1 + 0.05 * v, sy = 1 + 0.05 * v, opacity = 0.8 + 0.2 * v)
        }
        loop("Throb", WHOLE, "The text throbs quickly: a sharp swell and brightening that fades.") { s, _ ->
            val v = exp(-6 * frac(s / 0.6)); AnimState(sx = 1 + 0.12 * v, sy = 1 + 0.12 * v, mul = 1 + 0.35 * v)
        }
        loop("Bounce", WHOLE, "The text bounces like a ball on the line.") { s, c -> AnimState(ty = -0.5 * c.em * abs(sin(PI * s / 0.8))) }
        loop("Hop", LETTER, "Letters hop up one after another along the text.") { s, c ->
            val local = frac(s / 1.6) - c.index.toDouble() / max(1, c.count) * 0.7
            AnimState(ty = if (local in 0.0..0.18) -0.4 * c.em * sin(PI * local / 0.18) else 0.0)
        }
        loop("Jump", WHOLE, "The text jumps high, then squashes as it lands.") { s, c ->
            val x = frac(s / 1.3)
            if (x < 0.6) {
                val a = x / 0.6
                AnimState(ty = -0.9 * c.em * 4 * a * (1 - a), sy = 1 + 0.06 * sin(PI * a), sx = 1 - 0.04 * sin(PI * a), py = 1.0)
            } else {
                val sq = sin(PI * (x - 0.6) / 0.4)
                AnimState(sx = 1 + 0.15 * sq, sy = 1 - 0.15 * sq, py = 1.0)
            }
        }
        loop("Pump", WHOLE, "The text pumps: wider and shorter, then narrower and taller.") { s, _ -> val v = wave(s / 0.7); AnimState(sx = 1 + 0.1 * v, sy = 1 - 0.1 * v) }
        loop("Spin", WHOLE, "The text spins like a coin about its vertical middle, in perspective.") { s, _ -> AnimState(ry = 360 * frac(s / 2.0)) }
        loop("Rotate", WHOLE, "The text turns a quarter turn, pauses, and turns again.") { s, _ ->
            val n = floor(s); val f = s - n
            AnimState(rot = 90 * (n.rem(4.0) + Ease.IN_OUT_CUBIC.of(f / 0.4)))
        }
        loop("Clockwise", WHOLE, "The text turns steadily clockwise, once every three seconds.") { s, _ -> AnimState(rot = 360 * frac(s / 3)) }
        loop("Counter-Clockwise", WHOLE, "The text turns steadily counter-clockwise, once every three seconds.") { s, _ -> AnimState(rot = -360 * frac(s / 3)) }
        loop("Jitter", WHOLE, "The text jumps to small random spots twelve times a second.") { s, c ->
            AnimState(tx = 0.06 * c.em * AnimRandom.stepped(c.seed, 1, s * 12), ty = 0.06 * c.em * AnimRandom.stepped(c.seed, 2, s * 12))
        }
        loop("Shake", WHOLE, "The text shakes smoothly from side to side.") { s, c -> AnimState(tx = 0.18 * c.em * AnimRandom.smooth(c.seed, 3, s * 8)) }
        loop("Hard Shake", WHOLE, "The text shakes violently in every direction, tilting.") { s, c ->
            val x = s * 15
            AnimState(tx = 0.35 * c.em * AnimRandom.stepped(c.seed, 4, x), ty = 0.3 * c.em * AnimRandom.stepped(c.seed, 5, x), rot = 6 * AnimRandom.stepped(c.seed, 6, x))
        }
        loop("Vibrate", WHOLE, "The text buzzes sideways very fast and very little, like a phone on vibrate.") { s, c -> AnimState(tx = 0.1 * c.em * wave(s * 16)) }
        loop("Tremble", LETTER, "Each letter trembles on its own with small turns.") { s, c ->
            AnimState(rot = 5 * AnimRandom.smooth(c.seed, 100 + c.index, s * 10), ty = 0.04 * c.em * AnimRandom.smooth(c.seed, 200 + c.index, s * 10))
        }
        loop("Flash", WHOLE, "The text glows white in a smooth pulse (at most three per second).") { _, c ->
            val v = sin(PI * frac(flashPhase(c, 0.75))).pow(6); AnimState(whiten = 0.9 * v, mul = 1 + 0.3 * v)
        }
        loop("Blink", WHOLE, "The text switches off and on (at most three times per second).") { _, c -> AnimState(opacity = if (frac(flashPhase(c, 1.0)) < 0.6) 1.0 else 0.0) }
        loop("Strobe", WHOLE, "Short white bursts with the text dim in between (at most three per second).") { _, c ->
            val on = frac(flashPhase(c, 1.5)) < 0.25
            AnimState(opacity = if (on) 1.0 else 0.15, whiten = if (on) 0.6 else 0.0)
        }
        loop("Donut", LETTER, "The letters sit on a tilted ring that spins; front letters are bigger and brighter, back ones smaller and dimmer.") { s, c ->
            val n = max(1, c.count)
            val a = 2 * PI * (c.index.toDouble() / n + s / 3)
            val radius = max(c.block.w * 0.35, c.em)
            val z = cos(a)
            val near = (z + 1) / 2
            val k = 0.7 + 0.4 * near
            AnimState(
                tx = c.block.cx + radius * sin(a) - c.box.cx,
                ty = c.block.cy - 0.35 * radius * z - c.box.cy,
                sx = k, sy = k, mul = 0.5 + 0.5 * near, opacity = 0.55 + 0.45 * near, depth = z,
            )
        }
    }.list
}

/** The 10 Captions presets (TXT-07): words follow their estimated (or, later, recognised) timing. */
internal object CaptionPresets {
    private const val POP_US = 250_000L
    private const val FADE_US = 120_000L

    private fun since(c: CaptionCtx, us: Long): Double = if (us <= 0) 1.0 else clamp01((c.nowUs - c.wordStartUs).toDouble() / us)
    private fun spoken(c: CaptionCtx): Double {
        val len = c.wordEndUs - c.wordStartUs
        return if (len <= 0) (if (c.nowUs >= c.wordEndUs) 1.0 else 0.0) else clamp01((c.nowUs - c.wordStartUs).toDouble() / len)
    }

    val ALL: List<AnimPreset> = PresetList(AnimTab.CAPTIONS).apply {
        caption("Word by Word", PieceUnit.WORD, "Each word appears when it is spoken and stays.") { c -> AnimState(opacity = if (c.nowUs < c.wordStartUs) 0.0 else since(c, FADE_US)) }
        caption("Line by Line", PieceUnit.WORD, "Only the line being spoken shows; it fades in when its first word starts.") { c ->
            val shown = c.nowUs >= c.lineStartUs && c.nowUs < c.lineEndUs
            AnimState(opacity = if (!shown) 0.0 else clamp01((c.nowUs - c.lineStartUs).toDouble() / 150_000))
        }
        caption("Basic Pop", PieceUnit.WORD, "All words show; each word pops up a little as it is spoken.") { c ->
            if (!c.speaking) AnimState() else {
                val x = clamp01((c.nowUs - c.wordStartUs).toDouble() / minOf(POP_US, c.wordEndUs - c.wordStartUs))
                val v = 1 + 0.25 * kotlin.math.sin(PI * x)
                AnimState(sx = v, sy = v, py = 0.8)
            }
        }
        caption("Fade Word", PieceUnit.WORD, "All words wait dimmed; each brightens to full as it is spoken.") { c -> AnimState(opacity = 0.3 + 0.7 * spoken(c)) }
        caption("Highlight Box", PieceUnit.WORD, "A box in the highlight colour sits behind the word being spoken.") { c ->
            AnimState(hbox = if (c.speaking) since(c, 80_000) else 0.0)
        }
        caption("Simple Karaoke", PieceUnit.WORD, "Words fill with the highlight colour from left to right as they are spoken.") { c ->
            AnimState(highlight = if (c.nowUs < c.wordStartUs) 0.0 else 1.0, wipe = spoken(c))
        }
        caption("Slide Up", PieceUnit.WORD, "Each word slides up into place when it is spoken.") { c ->
            if (c.nowUs < c.wordStartUs) AnimState(opacity = 0.0) else {
                val a = Ease.OUT_CUBIC.of(since(c, 200_000))
                AnimState(ty = 0.5 * c.em * (1 - a), opacity = a)
            }
        }
        caption("Typewriter Caption", PieceUnit.LETTER, "Each word is typed letter by letter while it is spoken.") { c ->
            val at = c.wordStartUs + (c.wordEndUs - c.wordStartUs) * c.letterInWord / maxOf(1, c.lettersInWord)
            AnimState(opacity = if (c.nowUs >= at) 1.0 else 0.0)
        }
        caption("Word Highlight", PieceUnit.WORD, "The word being spoken turns the highlight colour and grows slightly.") { c ->
            if (c.speaking) AnimState(highlight = 1.0, wipe = 1.0, sx = 1.1, sy = 1.1) else AnimState()
        }
        caption("One Word at a Time", PieceUnit.WORD, "Only the word being spoken shows, larger, in the middle of the text.") { c ->
            if (!c.speaking || !c.visibleWord) AnimState(opacity = 0.0)
            else AnimState(tx = c.block.cx - c.box.cx, ty = c.block.cy - c.box.cy, sx = 1.3, sy = 1.3)
        }
    }.list
}
