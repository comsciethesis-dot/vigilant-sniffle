package com.vedit.core.model.text.anim

import com.vedit.core.model.text.anim.PieceUnit.LETTER
import com.vedit.core.model.text.anim.PieceUnit.WHOLE
import com.vedit.core.model.text.anim.PieceUnit.WORD
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/** The 28 effect-heavy Out presets (TXT-13), after the 43 of TXT-07 in the panel. Each starts exactly at the normal look. */
internal object OutFxPresets {
    val ALL: List<AnimPreset> = PresetList(AnimTab.OUT).apply {
        with(Shapes) {
            with(FxShapes) {
                t("Glitch Out", WHOLE, Ease.LINEAR, "The text breaks up: slices jump sideways and the colours split until it is gone.") { k, c -> glitch(k, c) }
                t("Digital Out", LETTER, Ease.IN_CUBIC, "Letters break into coarse pixels with split colours and vanish in a random order.", window = 0.4, order = Order.RANDOM) { k, c ->
                    AnimState(pixel = 0.35 * c.em * k, split = 0.2 * c.em * k, opacity = 1 - k)
                }
                t("Pixel Out", WHOLE, Ease.IN_QUAD, "The text breaks into ever bigger blocky pixels and fades.") { k, c -> AnimState(pixel = 0.6 * c.em * k, opacity = 1 - k.pow(3)) }
                t("RGB Out", WHOLE, Ease.IN_CUBIC, "Red, green and blue copies of the text slide apart and fade.") { k, c -> AnimState(split = 0.7 * c.em * k, opacity = 1 - k * k) }
                t("Chroma Zoom Out", WHOLE, Ease.IN_EXPO, "The text zooms towards you with its colours splitting, and blurs away.") { k, c ->
                    AnimState(sx = 1 + 0.8 * k, sy = 1 + 0.8 * k, split = 0.5 * c.em * k, blur = 0.1 * c.em * k, opacity = 1 - k)
                }
                t("Rainbow Out", LETTER, Ease.IN_QUAD, "Letters run through the colours of the rainbow and float off one after another.", window = 0.5) { k, c ->
                    AnimState(tint = k, hue = 360 * c.q + 40.0 * c.index, ty = -0.3 * c.em * k, opacity = 1 - k)
                }
                t("Wavy Out", WHOLE, Ease.IN_CUBIC, "The text ripples more and more like a reflection on water, and fades.") { k, c -> AnimState(wave = 0.5 * c.em * k, wavePhase = 2 * c.q, opacity = 1 - k * k) }
                t("Melt", LETTER, Ease.IN_CUBIC, "Letters melt: they sag, stretch down and drip away one after another.", window = 0.6) { k, c ->
                    AnimState(ty = 0.8 * c.em * k, sy = 1 + 0.6 * k, py = 0.0, wave = 0.15 * c.em * k, wavePhase = 2 * c.q, blur = 0.1 * c.em * k, opacity = 1 - k)
                }
                t("Heat Haze Out", WHOLE, Ease.IN_QUAD, "The text rises into a shimmering blur, like air above hot ground.") { k, c ->
                    AnimState(ty = -0.3 * c.em * k, wave = 0.3 * c.em * k, wavePhase = 4 * c.q, blur = 0.2 * c.em * k, opacity = 1 - k)
                }
                t("Neon Flicker Out", WHOLE, Ease.LINEAR, "The text glows pink and flickers twice like a failing neon sign, then goes dark.") { k, c ->
                    val s = neon(k, c, 1 - c.q)
                    s.copy(opacity = s.opacity * (1 - maxOf(0.0, (k - 0.85) / 0.15)))
                }
                t("TV Off", WHOLE, Ease.IN_CUBIC, "Like an old TV switching off: the text squeezes to a bright line, then to a dot.") { k, _ -> tv(k) }
                t("Scanline Out", WHOLE, Ease.IN_OUT_SINE, "The text is scanned away from the top down, its lines jumping as they go.") { k, c ->
                    AnimState(mask = hideFromTop(k), glitch = 0.3 * c.em * k, glitchStep = floor(c.q * 12))
                }
                t("Glitch Letters Out", LETTER, Ease.LINEAR, "Each letter glitches away on its own, in a random order.", window = 0.3, order = Order.RANDOM) { k, c ->
                    AnimState(
                        tx = 0.4 * c.em * k * AnimRandom.stepped(c.seed, c.index, c.q * 10), glitch = 0.3 * c.em * k, glitchStep = floor(c.q * 10) + c.index,
                        split = 0.2 * c.em * k, opacity = 1 - sqrt(k),
                    )
                }
                t("Shatter Out", LETTER, Ease.IN_CUBIC, "The text shatters: letters fly off to every side, spinning and blurred.", window = 0.5, order = Order.RANDOM) { k, c ->
                    AnimState(tx = 3 * c.em * k * c.rand(1), ty = 2 * c.em * k * c.rand(2), rot = 270 * k * c.rand(3), blur = 0.15 * c.em * k, opacity = 1 - k)
                }
                t("Swirl Out", LETTER, Ease.IN_CUBIC, "Letters spiral out around the middle of the text and fade.") { k, c -> swirl(c, 160 * k, 1 + 1.5 * k, 1 - k) }
                t("Vortex Out", WHOLE, Ease.IN_EXPO, "The text spins down into a blurred whirlpool and is gone.") { k, c ->
                    AnimState(rot = 540 * k, sx = 1 - 0.9 * k, sy = 1 - 0.9 * k, blur = 0.25 * c.em * k, wave = 0.2 * c.em * k, wavePhase = c.q, opacity = 1 - k * k)
                }
                t("Jelly Out", WHOLE, Ease.LINEAR, "The text wobbles like jelly, harder and harder, and blinks away.") { k, _ -> jelly(k) }
                t("Speed Out", WHOLE, Ease.IN_EXPO, "The text races off to the right, smeared by speed.") { k, c ->
                    AnimState(tx = 4 * c.em * k, skew = 15 * k, blur = 0.4 * c.em * k, opacity = 1 - k.pow(3))
                }
                t("Whip Out", WHOLE, Ease.IN_QUART, "The text whips off to the left, leaning and colour-split.") { k, c ->
                    AnimState(tx = -3 * c.em * k, skew = -25 * k, split = 0.3 * c.em * k, blur = 0.2 * c.em * k, opacity = 1 - k)
                }
                t("Burst Out", WHOLE, Ease.IN_EXPO, "The text bursts towards the screen, far bigger and blurred, and is gone.") { k, c ->
                    AnimState(sx = 1 + 2.5 * k, sy = 1 + 2.5 * k, blur = 0.4 * c.em * k, opacity = 1 - k)
                }
                t("Ghost Out", WHOLE, Ease.IN_CUBIC, "A pale blurred double drifts out of the text to the side as both fade.") { k, c ->
                    AnimState(tx = 0.4 * c.em * k, opacity = 1 - k, echo = Echo(0.7 * k * (1 - k), 0.25 * c.em, 0.8 * c.em * k, 0.0, white = true))
                }
                t("Evaporate", LETTER, Ease.IN_QUAD, "Letters lighten, swell and drift up into a haze, in a random order.", window = 0.5, order = Order.RANDOM) { k, c ->
                    AnimState(ty = -0.8 * c.em * k, sx = 1 + 0.3 * k, sy = 1 + 0.3 * k, blur = 0.3 * c.em * k, whiten = 0.3 * k, opacity = 1 - k)
                }
                t("Hologram Out", WHOLE, Ease.LINEAR, "The text turns into a cyan hologram whose lines thin out until nothing is left.") { k, c ->
                    AnimState(blinds = Blinds(18, 1 - 0.95 * k), tint = 0.7 * minOf(1.0, 3 * k), hue = 190.0, split = 0.15 * c.em * k, opacity = 1 - k * k)
                }
                t("Dissolve", LETTER, Ease.IN_QUAD, "Letters crumble into pixels and dissolve in a random order.", window = 0.6, order = Order.RANDOM) { k, c ->
                    AnimState(pixel = 0.3 * c.em * k, blur = 0.1 * c.em * k, opacity = 1 - k)
                }
                t("Domino Out", LETTER, Ease.IN_QUAD, "Letters topple over to the right one after another like dominoes.", window = 0.6) { k, _ ->
                    AnimState(rot = 90 * k, px = 1.0, py = 1.0, opacity = clamp01(1 - k.pow(4)))
                }
                t("Letter Flip Out", LETTER, Ease.IN_BACK, "Each letter flips round away from you, one after another, in perspective.", window = 0.5) { k, _ ->
                    AnimState(ry = -90 * k, opacity = 1 - k.pow(3))
                }
                t("Ink Out", WHOLE, Ease.IN_CUBIC, "The text soaks away like ink on wet paper: darkening, blurring and wavering.") { k, c ->
                    AnimState(sx = 1 + 0.1 * k, sy = 1 + 0.1 * k, blur = 0.5 * c.em * k, mul = 1 - 0.9 * k, wave = 0.15 * c.em * k, wavePhase = c.q, opacity = 1 - k * k)
                }
                t("Sink", WORD, Ease.IN_CUBIC, "Words sink one after another through an invisible floor at their feet.", window = 0.5) { k, c ->
                    AnimState(ty = c.box.h * k, mask = Mask(-Mask.OPEN, -Mask.OPEN, Mask.OPEN, 1 - k))
                }
            }
        }
    }.list
}
