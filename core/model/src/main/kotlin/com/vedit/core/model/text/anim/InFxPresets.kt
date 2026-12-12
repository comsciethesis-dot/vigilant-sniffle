package com.vedit.core.model.text.anim

import com.vedit.core.model.text.anim.PieceUnit.LETTER
import com.vedit.core.model.text.anim.PieceUnit.WHOLE
import com.vedit.core.model.text.anim.PieceUnit.WORD
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The 36 effect-heavy In presets (TXT-13), after the 65 of TXT-07 in the panel: glitches, pixels, colour
 * splits, rainbow tints, wavy distortion, neon and TV looks. Each ends exactly at the normal look.
 */
internal object InFxPresets {
    val ALL: List<AnimPreset> = PresetList(AnimTab.IN).apply {
        with(Shapes) {
            with(FxShapes) {
                t("Glitch In", WHOLE, Ease.LINEAR, "The text glitches in: slices jump sideways and the colours split, then it holds still.") { k, c -> glitch(k, c) }
                t("Digital In", LETTER, Ease.OUT_CUBIC, "Letters appear in a random order as coarse pixels with split colours, then sharpen.", window = 0.4, order = Order.RANDOM) { k, c ->
                    AnimState(pixel = 0.35 * c.em * k, split = 0.2 * c.em * k, opacity = 1 - k)
                }
                t("Pixel In", WHOLE, Ease.OUT_QUAD, "The text starts as big blocky pixels that get finer until it is sharp.") { k, c -> AnimState(pixel = 0.6 * c.em * k, opacity = 1 - k.pow(3)) }
                t("Pixel Drop", LETTER, Ease.OUT_CUBIC, "Letters drop in one after another as pixels and sharpen as they land.", window = 0.5) { k, c ->
                    AnimState(ty = -0.8 * c.em * k, pixel = 0.3 * c.em * k, opacity = 1 - k)
                }
                t("RGB In", WHOLE, Ease.OUT_CUBIC, "Red, green and blue copies of the text slide together into one.") { k, c -> AnimState(split = 0.7 * c.em * k, opacity = 1 - k * k) }
                t("Chroma Zoom", WHOLE, Ease.OUT_EXPO, "The text zooms down to size with its colours split, snapping into focus.") { k, c ->
                    AnimState(sx = 1 + 0.8 * k, sy = 1 + 0.8 * k, split = 0.5 * c.em * k, blur = 0.1 * c.em * k, opacity = 1 - k)
                }
                t("Rainbow In", LETTER, Ease.OUT_QUAD, "Letters rise in one after another through the colours of the rainbow, ending in their own colour.", window = 0.5) { k, c ->
                    AnimState(tint = k, hue = 360 * c.q + 40.0 * c.index, ty = -0.3 * c.em * k, opacity = 1 - k)
                }
                t("Colour Sweep", WHOLE, Ease.IN_OUT_SINE, "The text fades in while its colour sweeps from violet through blue and green to its own.") { k, _ ->
                    AnimState(tint = k, hue = 280 * (1 - k), opacity = 1 - k * k)
                }
                t("Wavy In", WHOLE, Ease.OUT_CUBIC, "The text ripples in like a reflection on water, then calms.") { k, c -> AnimState(wave = 0.5 * c.em * k, wavePhase = 2 * c.q, opacity = 1 - k * k) }
                t("Liquid In", LETTER, Ease.OUT_CUBIC, "Letters rise and stretch up out of a ripple, one after another.", window = 0.6) { k, c ->
                    AnimState(ty = 0.6 * c.em * k, sy = 1 + 0.3 * k, py = 1.0, wave = 0.25 * c.em * k, wavePhase = 3 * c.q + 0.1 * c.index, opacity = 1 - k)
                }
                t("Heat Haze In", WHOLE, Ease.OUT_QUAD, "The text settles down out of a shimmering blur, like air above hot ground.") { k, c ->
                    AnimState(ty = -0.3 * c.em * k, wave = 0.3 * c.em * k, wavePhase = 4 * c.q, blur = 0.2 * c.em * k, opacity = 1 - k)
                }
                t("Neon Flicker In", WHOLE, Ease.LINEAR, "The text flickers on dimly twice like a pink neon sign, then glows steady.") { k, c -> neon(k, c, c.q) }
                t("Spotlight", WHOLE, Ease.OUT_CUBIC, "A bright light opens from the middle outwards and cools to the text.") { k, c ->
                    AnimState(mask = openX(1 - k), whiten = 0.6 * k, echo = Echo(0.8 * k, 0.3 * c.em, 0.0, 0.0, white = true))
                }
                t("Scanline In", WHOLE, Ease.IN_OUT_SINE, "The text is scanned in from the top down, its lines jumping as they arrive.") { k, c ->
                    AnimState(mask = revealDown(1 - k), glitch = 0.3 * c.em * k, glitchStep = floor(c.q * 12))
                }
                t("TV On", WHOLE, Ease.OUT_CUBIC, "Like an old TV: a bright dot stretches to a line, then opens up into the text.") { k, _ -> tv(k) }
                t("Glitch Letters", LETTER, Ease.LINEAR, "Each letter glitches into place on its own, in a random order.", window = 0.3, order = Order.RANDOM) { k, c ->
                    AnimState(
                        tx = 0.4 * c.em * k * AnimRandom.stepped(c.seed, c.index, c.q * 10), glitch = 0.3 * c.em * k, glitchStep = floor(c.q * 10) + c.index,
                        split = 0.2 * c.em * k, opacity = 1 - sqrt(k),
                    )
                }
                t("Shatter In", LETTER, Ease.OUT_CUBIC, "Letters fly in from every side, spinning and blurred, and lock together.", window = 0.5, order = Order.RANDOM) { k, c ->
                    AnimState(tx = 3 * c.em * k * c.rand(1), ty = 2 * c.em * k * c.rand(2), rot = 270 * k * c.rand(3), blur = 0.15 * c.em * k, opacity = 1 - k)
                }
                t("Swirl In", LETTER, Ease.OUT_CUBIC, "Letters spiral in around the middle of the text to their places.") { k, c -> swirl(c, -160 * k, 1 + 1.5 * k, 1 - k) }
                t("Vortex In", WHOLE, Ease.OUT_EXPO, "The text spins out of a blurred whirlpool, growing to size.") { k, c ->
                    AnimState(rot = -540 * k, sx = 1 - 0.9 * k, sy = 1 - 0.9 * k, blur = 0.25 * c.em * k, wave = 0.2 * c.em * k, wavePhase = c.q, opacity = 1 - k * k)
                }
                t("Elastic In", WHOLE, Ease.OUT_ELASTIC, "The text springs up from nothing and wobbles on an elastic before it settles.") { k, _ ->
                    AnimState(sx = 1 - k, sy = 1 - k, opacity = clamp01(1 - 2 * k))
                }
                t("Jelly In", WHOLE, Ease.LINEAR, "The text lands and wobbles like jelly, wide then tall, until it settles.") { k, _ -> jelly(k) }
                t("Rubber Band", LETTER, Ease.OUT_ELASTIC, "Letters start stretched wide and snap back like rubber bands, one after another.", window = 0.4) { k, _ ->
                    AnimState(sx = 1 + 1.5 * k, sy = 1 - 0.4 * k, opacity = clamp01(1 - 2 * k))
                }
                t("Speed In", WHOLE, Ease.OUT_EXPO, "The text races in from the left, smeared by speed, and brakes into place.") { k, c ->
                    AnimState(tx = -4 * c.em * k, skew = -15 * k, blur = 0.4 * c.em * k, opacity = 1 - k.pow(3))
                }
                t("Whip In", WHOLE, Ease.OUT_QUART, "The text whips in from the right, leaning and colour-split, and straightens.") { k, c ->
                    AnimState(tx = 3 * c.em * k, skew = 25 * k, split = 0.3 * c.em * k, blur = 0.2 * c.em * k, opacity = 1 - k)
                }
                t("Burst In", WHOLE, Ease.OUT_EXPO, "The text bursts towards the screen from far bigger and blurred, and lands sharp.") { k, c ->
                    AnimState(sx = 1 + 2.5 * k, sy = 1 + 2.5 * k, blur = 0.4 * c.em * k, opacity = 1 - k)
                }
                t("Ghost In", WHOLE, Ease.OUT_CUBIC, "The text fades in as a pale blurred double drifts in from the side and merges with it.") { k, c ->
                    AnimState(tx = -0.4 * c.em * k, opacity = 1 - k, echo = Echo(0.7 * k, 0.25 * c.em, 0.8 * c.em * k, 0.0, white = true))
                }
                t("Cascade", LETTER, Ease.OUT_CUBIC, "Letters tip down into view from their top edges, one after another, in perspective.", window = 0.5) { k, _ ->
                    AnimState(rx = -90 * k, py = 0.0, opacity = 1 - k * k)
                }
                t("Domino", LETTER, Ease.OUT_BOUNCE, "Letters stand up one after another like dominoes, from lying on their backs.", window = 0.6) { k, _ ->
                    AnimState(rot = -90 * k, px = 0.0, py = 1.0, opacity = clamp01(1 - 3 * k))
                }
                t("Letter Flip", LETTER, Ease.OUT_BACK, "Each letter flips round to face you, one after another, in perspective.", window = 0.5) { k, _ ->
                    AnimState(ry = 90 * k, opacity = 1 - k.pow(3))
                }
                t("Ocean In", LETTER, Ease.LINEAR, "Letters bob in on a swell, rippling, and come to rest on the line.", window = 0.7) { k, c ->
                    AnimState(ty = 0.8 * c.em * k * cos(3 * PI * (1 - k)), wave = 0.15 * c.em * k, wavePhase = 2 * c.q, opacity = minOf(1.0, (1 - k) * 3))
                }
                t("Stamp", WHOLE, Ease.OUT_BOUNCE, "The text slams down from above like a rubber stamp, its shadow tightening under it.") { k, c ->
                    AnimState(sx = 1 + 1.2 * k, sy = 1 + 1.2 * k, opacity = clamp01(1 - 4 * k), echo = Echo(0.5 * k, 0.2 * c.em, 0.0, 0.3 * c.em * k, white = false))
                }
                t("Hologram In", WHOLE, Ease.LINEAR, "The text beams in as a cyan hologram made of lines, which fill in to the text.") { k, c ->
                    AnimState(blinds = Blinds(18, 1 - 0.6 * k), tint = 0.7 * k, hue = 190.0, split = 0.15 * c.em * k, opacity = 1 - k * k)
                }
                t("Sparkle In", LETTER, Ease.OUT_QUAD, "Letters twinkle on in a random order, each a white star that turns into the letter.", window = 0.3, order = Order.RANDOM) { k, c ->
                    AnimState(rot = 45 * k, whiten = k, echo = Echo(k, 0.3 * c.em, 0.0, 0.0, white = true), opacity = 1 - k * k)
                }
                t("Ink Bleed", WHOLE, Ease.OUT_CUBIC, "The text soaks in like ink on wet paper: dark, blurred and wavering, then crisp.") { k, c ->
                    AnimState(sx = 1 + 0.1 * k, sy = 1 + 0.1 * k, blur = 0.5 * c.em * k, mul = 1 - 0.9 * k, wave = 0.15 * c.em * k, wavePhase = c.q, opacity = 1 - k * k)
                }
                t("Rise & Shine", WORD, Ease.OUT_CUBIC, "Words rise one after another in a white glow that fades to their colour.", window = 0.5) { k, c ->
                    AnimState(ty = 0.6 * c.em * k, whiten = 0.5 * k, echo = Echo(0.9 * k, 0.3 * c.em, 0.0, 0.0, white = true), opacity = 1 - k)
                }
                t("Chroma Wipe", WHOLE, Ease.IN_OUT_SINE, "A colour-split, blue-tinted edge wipes the text in from left to right.") { k, c ->
                    AnimState(mask = revealRight(1 - k), split = 0.4 * c.em * k, tint = 0.5 * k, hue = 200.0)
                }
            }
        }
    }.list
}
