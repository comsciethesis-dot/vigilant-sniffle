package com.vedit.core.model.text.anim

import com.vedit.core.model.text.anim.PieceUnit.LETTER
import com.vedit.core.model.text.anim.PieceUnit.WHOLE
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * The 24 effect-heavy Loop presets (TXT-13), after the 30 of TXT-07 in the panel. Brightness changes stay slow
 * (at most one pulse a second at speed 1, two at the fastest), well under the three-flashes rule of
 * [LoopPresets.MAX_FLASHES_PER_SECOND]; the fast ones (Glitch, Static) only move and slice the picture.
 */
internal object LoopFxPresets {
    private fun wave(x: Double) = sin(2 * PI * x)
    private fun frac(x: Double) = x - floor(x)
    private fun alt(i: Int): Double = if (i % 2 == 0) 1.0 else -1.0

    val ALL: List<AnimPreset> = PresetList(AnimTab.LOOP).apply {
        loop("Glitch", WHOLE, "Every so often the text glitches: slices jump sideways and the colours split.") { s, c ->
            val step = floor(s * 8)
            val on = AnimRandom.unit(c.seed, step.toInt(), 5) > 0.7
            val jump = AnimRandom.signed(c.seed, step.toInt(), 6)
            if (!on) AnimState() else AnimState(tx = 0.1 * c.em * jump, glitch = 0.4 * c.em, glitchStep = step, split = 0.2 * c.em * (if (jump < 0) -1 else 1))
        }
        loop("RGB Split", WHOLE, "The colours of the text drift apart and back together, red one way and blue the other.") { s, c -> AnimState(split = 0.2 * c.em * wave(s / 1.2)) }
        loop("Pixel Pulse", WHOLE, "The text slowly turns to blocky pixels and back to sharp.") { s, c -> AnimState(pixel = 0.25 * c.em * (0.5 - 0.5 * cos(2 * PI * s / 1.5))) }
        loop("Rainbow", WHOLE, "The text's colour runs through the rainbow, once every three seconds.") { s, _ -> AnimState(tint = 0.85, hue = 360 * frac(s / 3)) }
        loop("Rainbow Wave", LETTER, "A rainbow runs along the letters, each a little behind the one before.") { s, c -> AnimState(tint = 0.85, hue = 360 * frac(s / 3 - c.index * 0.06)) }
        loop("Wavy", WHOLE, "The text ripples steadily like a reflection on water.") { s, c -> AnimState(wave = 0.18 * c.em, wavePhase = 0.8 * s) }
        loop("Liquid", LETTER, "Letters ripple and bob along the line like something floating on water.") { s, c ->
            AnimState(ty = -0.12 * c.em * wave(s / 1.4 - c.index * 0.15), wave = 0.1 * c.em, wavePhase = s + 0.1 * c.index)
        }
        loop("Neon", WHOLE, "The text glows pink like a neon sign, its glow slowly swelling and easing.") { s, c ->
            AnimState(tint = 0.5, hue = 320.0, echo = Echo(0.5 + 0.3 * wave(s / 2), 0.35 * c.em, 0.0, 0.0, white = true))
        }
        loop("Hologram", WHOLE, "The text is a cyan hologram of lines that shimmers and splits a little.") { s, c ->
            AnimState(tint = 0.6, hue = 190.0, opacity = 0.75 + 0.15 * wave(s / 1.7), split = 0.08 * c.em * wave(s / 0.9), blinds = Blinds(20, 0.7))
        }
        loop("Heat Haze", WHOLE, "The text shimmers and softens like air above hot ground.") { s, c ->
            AnimState(wave = 0.1 * c.em, wavePhase = 1.5 * s, blur = 0.04 * c.em * (1 + wave(s / 2)))
        }
        loop("Jelly", WHOLE, "The text wobbles like jelly, leaning and squashing on its feet.") { s, _ ->
            val w = 0.08 * wave(s / 0.9)
            AnimState(sx = 1 + w, sy = 1 - w, skew = 6 * wave(s / 0.9 + 0.25), py = 1.0)
        }
        loop("Wobble", LETTER, "Each letter leans left and right on its feet, a little after the one before.") { s, c -> AnimState(skew = 12 * wave(s / 1.1 - c.index * 0.1), py = 1.0) }
        loop("Rubber", LETTER, "A stretch runs along the letters, each pulled wide in turn like rubber.") { s, c ->
            val v = max(0.0, wave(s / 1.2 - c.index * 0.08))
            AnimState(sx = 1 + 0.25 * v, sy = 1 - 0.08 * v)
        }
        loop("Glow Pulse", WHOLE, "A soft white glow swells and fades around the text, once every 1.6 seconds.") { s, c ->
            AnimState(echo = Echo(0.4 + 0.4 * wave(s / 1.6), 0.3 * c.em, 0.0, 0.0, white = true))
        }
        loop("Shadow Orbit", WHOLE, "A dark shadow circles slowly under the text, as if a light moved round it.") { s, c ->
            val a = 2 * PI * s / 2
            AnimState(echo = Echo(0.6, 0.12 * c.em, 0.25 * c.em * cos(a), 0.25 * c.em * sin(a), white = false))
        }
        loop("Orbit", LETTER, "Each letter circles in a small loop, a little after the one before.") { s, c ->
            val a = 2 * PI * (s / 1.5 - c.index * 0.1)
            AnimState(tx = 0.1 * c.em * cos(a), ty = 0.1 * c.em * sin(a))
        }
        loop("Zigzag", LETTER, "Neighbouring letters move up and down in opposite directions, in a zigzag.") { s, c -> AnimState(ty = alt(c.index) * 0.12 * c.em * wave(s)) }
        loop("Tilt", WHOLE, "The text tilts back and forward about its middle line, in perspective.") { s, _ -> AnimState(rx = 25 * wave(s / 2.2)) }
        loop("Swing 3D", WHOLE, "The text turns left and right about its upright middle, in perspective.") { s, _ -> AnimState(ry = 30 * wave(s / 2.0)) }
        loop("Chroma Shake", WHOLE, "The text shakes a little while its colours slip apart and back.") { s, c ->
            AnimState(tx = 0.06 * c.em * AnimRandom.smooth(c.seed, 1, s * 6), ty = 0.04 * c.em * AnimRandom.smooth(c.seed, 2, s * 6), split = 0.15 * c.em * AnimRandom.smooth(c.seed, 3, s * 4))
        }
        loop("Static", WHOLE, "The text is broken by TV static: coarse pixels and jumping slices, six times a second.") { s, c ->
            val step = floor(s * 6)
            AnimState(pixel = 0.12 * c.em * (0.5 + 0.5 * AnimRandom.unit(c.seed, step.toInt(), 8)), glitch = 0.15 * c.em, glitchStep = step)
        }
        loop("Dreamy", WHOLE, "The text floats gently in a soft white haze that comes and goes.") { s, c ->
            AnimState(ty = -0.05 * c.em * wave(s / 3), blur = 0.06 * c.em * (1 + wave(s / 3)), echo = Echo(0.35, 0.4 * c.em, 0.0, 0.0, white = true))
        }
        loop("Pixel Wave", LETTER, "A wave of blocky pixels runs along the letters.") { s, c -> AnimState(pixel = 0.18 * c.em * max(0.0, wave(s / 1.5 - c.index * 0.1))) }
        loop("Disco", LETTER, "Letters change colour round the rainbow and bump up in turn, like a dance floor.") { s, c ->
            AnimState(tint = 0.8, hue = 360 * frac(s / 2 + c.index * 0.15), sx = 1 + 0.08 * max(0.0, wave(s - c.index * 0.1)), sy = 1 + 0.08 * max(0.0, wave(s - c.index * 0.1)), py = 1.0)
        }
    }.list
}
