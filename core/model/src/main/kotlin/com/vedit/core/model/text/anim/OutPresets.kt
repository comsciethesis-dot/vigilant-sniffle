package com.vedit.core.model.text.anim

import com.vedit.core.model.text.anim.PieceUnit.LETTER
import com.vedit.core.model.text.anim.PieceUnit.WHOLE
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** The 43 Out presets, in the panel's order (TXT-07). Each starts exactly at the normal look. */
internal object OutPresets {
    val ALL: List<AnimPreset> = PresetList(AnimTab.OUT).apply {
        with(Shapes) {
            t("Fade Out", WHOLE, Ease.IN_OUT_SINE, "The text fades away.") { k, _ -> fade(k) }
            t("Gradual Dim", WHOLE, Ease.IN_QUAD, "The text darkens and then fades away.") { k, _ -> AnimState(mul = 1 - 0.9 * k, opacity = 1 - k * k) }
            t("Flash Out", WHOLE, Ease.IN_QUAD, "The text flashes white and vanishes.") { k, c ->
                AnimState(whiten = minOf(1.0, 2 * k), opacity = 1 - k.pow(3), echo = Echo(k, 0.3 * c.em, 0.0, 0.0, white = true))
            }
            t("Shadow Out", WHOLE, Ease.IN_CUBIC, "A dark shadow slides out from under the text as it fades.") { k, c ->
                AnimState(opacity = 1 - k, echo = Echo(0.85 * minOf(1.0, 2.5 * k), (0.05 + 0.25 * k) * c.em, 0.5 * c.em * k, 0.5 * c.em * k, white = false))
            }
            t("Blur Out", WHOLE, Ease.IN_CUBIC, "The text blurs out of focus and fades.") { k, c -> AnimState(blur = 0.35 * c.em * k, opacity = 1 - k * k) }
            t("Bright to Dim", WHOLE, Ease.IN_OUT_SINE, "The text stays but its light goes down to a dark glow.") { k, _ -> AnimState(mul = 1 - 0.85 * k) }
            t("Typewriter Out", LETTER, Ease.STEP, "Letters are deleted one at a time from the end, like backspacing.", window = 0.0, order = Order.BACKWARD) { k, _ -> fade(k) }
            t("Wipe Right Out", WHOLE, Ease.IN_OUT_SINE, "A soft edge hides the text from left to right.") { k, _ -> AnimState(mask = hideFromLeft(k)) }
            t("Wipe Left Out", WHOLE, Ease.IN_OUT_SINE, "A soft edge hides the text from right to left.") { k, _ -> AnimState(mask = hideFromRight(k)) }
            t("Wipe Up Out", WHOLE, Ease.IN_OUT_SINE, "A soft edge hides the text from the bottom up.") { k, _ -> AnimState(mask = hideFromBottom(k)) }
            t("Wipe Down Out", WHOLE, Ease.IN_OUT_SINE, "A soft edge hides the text from the top down.") { k, _ -> AnimState(mask = hideFromTop(k)) }
            t("Fold Up", WHOLE, Ease.IN_CUBIC, "The text folds up into its top edge.") { k, _ -> AnimState(sy = 1 - k, py = 0.0, opacity = 1 - k.pow(3)) }
            t("Curtain Close", WHOLE, Ease.IN_OUT_CUBIC, "The text is hidden from both sides towards the middle.") { k, _ -> AnimState(mask = openX(1 - k)) }
            t("Split Out", WHOLE, Ease.IN_CUBIC, "The text closes into its middle line as it squashes.") { k, _ -> AnimState(mask = openY(1 - k), sy = 1 - 0.3 * k) }
            t("Blinds Out", WHOLE, Ease.LINEAR, "Six horizontal blinds close over the text.") { k, _ -> AnimState(blinds = Blinds(6, 1 - k)) }
            t("Erase Out", LETTER, Ease.IN_OUT_SINE, "Each letter is erased from the top down, last letter first.", window = 0.35, order = Order.BACKWARD) { k, _ ->
                AnimState(mask = hideFromTop(k))
            }
            t("Slide Right Out", WHOLE, Ease.IN_CUBIC, "The text slides a short way to the right, fading out.") { k, c -> AnimState(tx = 1.5 * c.em * k, opacity = 1 - k) }
            t("Slide Left Out", WHOLE, Ease.IN_CUBIC, "The text slides a short way to the left, fading out.") { k, c -> AnimState(tx = -1.5 * c.em * k, opacity = 1 - k) }
            t("Slide Up Out", WHOLE, Ease.IN_CUBIC, "The text slides up, fading out.") { k, c -> AnimState(ty = -1.2 * c.em * k, opacity = 1 - k) }
            t("Slide Down Out", WHOLE, Ease.IN_CUBIC, "The text slides down, fading out.") { k, c -> AnimState(ty = 1.2 * c.em * k, opacity = 1 - k) }
            t("Push Out Up", WHOLE, Ease.IN_QUART, "The text is pushed up out of the top edge of its own box.") { k, c ->
                AnimState(ty = -c.box.h * k, mask = Mask(-O, k, O, O))
            }
            t("Push Out Down", WHOLE, Ease.IN_QUART, "The text is pushed down out of the bottom edge of its own box.") { k, c ->
                AnimState(ty = c.box.h * k, mask = Mask(-O, -O, O, 1 - k))
            }
            t("Push Out Left", WHOLE, Ease.IN_QUART, "The text is pushed out of the left edge of its own box.") { k, c ->
                AnimState(tx = -c.box.w * k, mask = Mask(k, -O, O, O))
            }
            t("Push Out Right", WHOLE, Ease.IN_QUART, "The text is pushed out of the right edge of its own box.") { k, c ->
                AnimState(tx = c.box.w * k, mask = Mask(-O, -O, 1 - k, O))
            }
            t("Swing Out", WHOLE, Ease.IN_BACK, "The text swings shut like a door hinged on its left edge, in perspective.") { k, _ ->
                AnimState(ry = 90 * k, px = 0.0, opacity = 1 - clamp01(k).pow(3))
            }
            t("Zoom Out", WHOLE, Ease.IN_CUBIC, "The text shrinks to nothing.") { k, _ -> AnimState(sx = 1 - k, sy = 1 - k, opacity = 1 - k) }
            t("Zoom In Out", WHOLE, Ease.IN_CUBIC, "The text grows towards you and fades.") { k, _ -> AnimState(sx = 1 + 1.5 * k, sy = 1 + 1.5 * k, opacity = 1 - k) }
            t("Shrink", LETTER, Ease.IN_CUBIC, "Letters shrink away one after another.", window = 0.5) { k, _ -> AnimState(sx = 1 - k, sy = 1 - k, opacity = 1 - k) }
            t("Pop Out", WHOLE, Ease.IN_BACK, "The text swells a little, then pops away to nothing.") { k, _ ->
                AnimState(sx = 1 - k, sy = 1 - k, opacity = clamp01(1 - 1.2 * k))
            }
            t("Bounce Out", WHOLE, Ease.LINEAR, "The text hops up, then falls down out of view.") { _, c ->
                val q = c.q
                val ty = if (q < 0.35) -0.5 * c.em * sin(PI * q / 0.35) else 2.5 * c.em * ((q - 0.35) / 0.65).pow(2)
                AnimState(ty = ty, opacity = 1 - clamp01((q - 0.5) / 0.5))
            }
            t("Drop Out", LETTER, Ease.IN_QUAD, "Letters drop away one after another, tipping as they fall.", window = 0.5) { k, c ->
                AnimState(ty = 2 * c.em * k, rot = 20 * alt(c.index) * k, opacity = 1 - k)
            }
            t("Fly Out", WHOLE, Ease.IN_EXPO, "The text flies up off the screen, growing.") { k, c ->
                AnimState(ty = -c.pieces.canvasH * 0.6 * k, sx = 1 + 0.4 * k, sy = 1 + 0.4 * k, opacity = 1 - 0.5 * k)
            }
            t("Float Away", WHOLE, Ease.IN_OUT_SINE, "The text drifts up into a soft blur and fades.") { k, c ->
                AnimState(ty = -c.em * k, tx = 0.3 * c.em * sin(2 * PI * k), blur = 0.15 * c.em * k, opacity = 1 - k)
            }
            t("Blow Out", LETTER, Ease.IN_CUBIC, "Each letter swells and blurs away, one after another.", window = 0.4) { k, c ->
                AnimState(sx = 1 + 2 * k, sy = 1 + 2 * k, blur = 0.1 * c.em * k, opacity = 1 - k)
            }
            t("Spin Out", WHOLE, Ease.IN_CUBIC, "The text spins a full turn while shrinking away.") { k, _ -> AnimState(rot = 360 * k, sx = 1 - 0.7 * k, sy = 1 - 0.7 * k, opacity = 1 - k) }
            t("Rotate Out 1", WHOLE, Ease.IN_CUBIC, "The text tips over a quarter turn about its bottom-left corner.") { k, _ -> AnimState(rot = -90 * k, px = 0.0, py = 1.0, opacity = 1 - k) }
            t("Rotate Out 2", LETTER, Ease.IN_CUBIC, "Each letter turns upside down and fades, one after another.", window = 0.5) { k, _ -> AnimState(rot = 180 * k, opacity = 1 - k) }
            t("Flip Out Up", WHOLE, Ease.IN_CUBIC, "The text flips up out of view about its horizontal middle, in perspective.") { k, _ -> AnimState(rx = -90 * k, opacity = 1 - k * k) }
            t("Flip Out Down", WHOLE, Ease.IN_CUBIC, "The text flips down out of view about its horizontal middle, in perspective.") { k, _ -> AnimState(rx = 90 * k, opacity = 1 - k * k) }
            t("Flip Out Left", WHOLE, Ease.IN_CUBIC, "The text flips out of view turning to the left, in perspective.") { k, _ -> AnimState(ry = -90 * k, opacity = 1 - k * k) }
            t("Flip Out Right", WHOLE, Ease.IN_CUBIC, "The text flips out of view turning to the right, in perspective.") { k, _ -> AnimState(ry = 90 * k, opacity = 1 - k * k) }
            t("Twirl Out", LETTER, Ease.IN_CUBIC, "Each letter twirls a full turn backwards as it shrinks away.", window = 0.5) { k, _ ->
                AnimState(rot = -360 * k, sx = 1 - k, sy = 1 - k, opacity = 1 - k)
            }
            t("Random Out", LETTER, Ease.IN_OUT_SINE, "Letters fade out in a random order.", window = 0.25, order = Order.RANDOM) { k, _ -> fade(k) }
        }
    }.list
}
