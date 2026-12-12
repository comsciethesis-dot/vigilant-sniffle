package com.vedit.core.model.text.anim

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Shared shapes of the effect-heavy presets (TXT-13): glitches, neon flickers, TV switching on and off, and
 * letters swirling about the text's middle. k is the displacement (0 = normal, 1 = fully away).
 */
internal object FxShapes {
    /** Glitch steps per In or Out: the slices jump this many times over a piece's progress. */
    const val GLITCH_STEPS = 16.0

    /** Sliced, colour-split and jumping, fading from a random flicker to steady as k goes to 0. */
    fun glitch(k: Double, c: AnimCtx, strength: Double = 1.0): AnimState {
        val step = floor(c.q * GLITCH_STEPS)
        val jump = AnimRandom.signed(c.seed, step.toInt(), 31 + c.index)
        val flicker = AnimRandom.unit(c.seed, step.toInt(), 47 + c.index)
        return AnimState(
            tx = 0.18 * c.em * k * jump * strength,
            opacity = 1 - k * k * (0.35 + 0.65 * flicker),
            glitch = 0.6 * c.em * k * strength,
            glitchStep = step,
            split = 0.25 * c.em * k * (if (jump < 0) -1 else 1) * strength,
        )
    }

    /** A neon tube switching on: two short dim flickers in the first half, tinted pink, with a fading glow. */
    fun neon(k: Double, c: AnimCtx, q: Double): AnimState {
        val level = when {
            q < 0.10 -> 0.15
            q < 0.20 -> 0.9
            q < 0.34 -> 0.25
            q < 0.44 -> 0.8
            q < 0.52 -> 0.35
            else -> 1.0
        }
        return AnimState(opacity = level, echo = Echo(0.8 * k, 0.35 * c.em, 0.0, 0.0, white = true), tint = 0.6 * k, hue = 315.0, split = 0.12 * c.em * k)
    }

    /** An old TV: the picture squeezes to a bright line, then the line to a dot (k = 1). */
    fun tv(k: Double): AnimState {
        val sy = 1 - 0.98 * minOf(1.0, 2 * k)
        val sx = 1 - 0.95 * maxOf(0.0, 2 * k - 1)
        return AnimState(sx = sx, sy = sy, whiten = k, opacity = 1 - maxOf(0.0, (k - 0.9) * 10))
    }

    /** The piece turned [deg] about the text's middle and pushed [grow] times further out. */
    fun swirl(c: AnimCtx, deg: Double, grow: Double, opacity: Double): AnimState {
        val dx = c.box.cx - c.block.cx
        val dy = c.box.cy - c.block.cy
        val a = deg * PI / 180
        val nx = (dx * cos(a) - dy * sin(a)) * grow
        val ny = (dx * sin(a) + dy * cos(a)) * grow
        return AnimState(tx = nx - dx, ty = ny - dy, rot = deg, opacity = opacity)
    }

    /** A jelly wobble: wider and shorter, then narrower and taller, dying away as k goes to 0. */
    fun jelly(k: Double): AnimState {
        val w = 0.45 * k * sin(3 * PI * (1 - k))
        return AnimState(sx = 1 + w, sy = 1 - w, py = 1.0, opacity = clamp01((1 - k) * 5))
    }
}
