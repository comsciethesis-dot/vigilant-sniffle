package com.vedit.core.model.text.anim

import com.vedit.core.model.text.anim.PieceUnit.LETTER
import com.vedit.core.model.text.anim.PieceUnit.WHOLE
import com.vedit.core.model.text.anim.PieceUnit.WORD
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Shared shapes for In and Out presets: k is the displacement (0 = normal, 1 = fully away). */
internal object Shapes {
    const val SOFT = 0.15
    const val O = Mask.OPEN

    fun fade(k: Double) = AnimState(opacity = 1 - k)

    /** Visible from the left up to a moving edge; [shown] 0..1. */
    fun revealRight(shown: Double) = Mask(-O, -O, shown * (1 + SOFT), O, SOFT)
    fun revealLeft(shown: Double) = Mask(1 - shown * (1 + SOFT), -O, O, O, SOFT)
    fun revealUp(shown: Double) = Mask(-O, 1 - shown * (1 + SOFT), O, O, SOFT)
    fun revealDown(shown: Double) = Mask(-O, -O, O, shown * (1 + SOFT), SOFT)
    fun openX(shown: Double): Mask { val h = shown * (0.5 + SOFT); return Mask(0.5 - h, -O, 0.5 + h, O, SOFT) }
    fun openY(shown: Double): Mask { val h = shown * (0.5 + SOFT); return Mask(-O, 0.5 - h, O, 0.5 + h, SOFT) }

    /** Hidden from the left up to a moving edge (the reverse of [revealRight]); [hidden] 0..1. */
    fun hideFromLeft(hidden: Double) = Mask(-SOFT + hidden * (1 + SOFT), -O, O, O, SOFT)
    fun hideFromRight(hidden: Double) = Mask(-O, -O, 1 + SOFT - hidden * (1 + SOFT), O, SOFT)
    fun hideFromTop(hidden: Double) = Mask(-O, -SOFT + hidden * (1 + SOFT), O, O, SOFT)
    fun hideFromBottom(hidden: Double) = Mask(-O, -O, O, 1 + SOFT - hidden * (1 + SOFT), SOFT)

    fun alt(i: Int): Double = if (i % 2 == 0) 1.0 else -1.0
}

/** The 65 In presets, in the panel's order (TXT-07). Each ends exactly at the normal look. */
internal object InPresets {
    val ALL: List<AnimPreset> = PresetList(AnimTab.IN).apply {
        with(Shapes) {
            t("Fade In", WHOLE, Ease.IN_OUT_SINE, "The text fades in.") { k, _ -> fade(k) }
            t("Gradual Glow", WHOLE, Ease.OUT_CUBIC, "The text fades in inside a soft white glow that settles away.") { k, c ->
                AnimState(opacity = 1 - k * k, mul = 1 + 0.5 * k, echo = Echo(0.9 * k, 0.45 * c.em, 0.0, 0.0, white = true))
            }
            t("Shadow In", WHOLE, Ease.OUT_CUBIC, "The text fades in as a dark shadow slides in under it and tucks away.") { k, c ->
                AnimState(opacity = 1 - k, echo = Echo(0.85 * minOf(1.0, 2.5 * k), (0.05 + 0.25 * k) * c.em, 0.5 * c.em * k, 0.5 * c.em * k, white = false))
            }
            t("Flash In", WHOLE, Ease.OUT_QUAD, "The text appears as a white flash that cools to its colour.") { k, c ->
                AnimState(opacity = 1 - k.pow(4), whiten = k, echo = Echo(k, 0.3 * c.em, 0.0, 0.0, white = true))
            }
            t("Blur In", WHOLE, Ease.OUT_CUBIC, "The text comes into focus from a blur.") { k, c -> AnimState(opacity = 1 - k * k, blur = 0.35 * c.em * k) }
            t("Dim to Bright", WHOLE, Ease.IN_OUT_SINE, "The text is there but dark, and brightens to full colour.") { k, _ -> AnimState(opacity = 1 - 0.3 * k, mul = 1 - 0.85 * k) }
            t("Light On", WHOLE, Ease.LINEAR, "The text flickers on like a neon tube: two short flickers, then steady light.") { k, c ->
                val q = c.q
                val level = when {
                    q < 0.08 -> 0.0
                    q < 0.16 -> 0.8
                    q < 0.32 -> 0.0
                    q < 0.40 -> 0.6
                    q < 0.56 -> 0.0
                    else -> 1.0
                }
                AnimState(opacity = level, echo = if (level > 0) Echo(0.7 * k, 0.3 * c.em, 0.0, 0.0, white = true) else null)
            }
            t("Typewriter I", LETTER, Ease.STEP, "Letters appear one at a time, like typing.", window = 0.0) { k, _ -> fade(k) }
            t("Typewriter II", LETTER, Ease.OUT_BACK, "Letters type in one after another, each popping up from small.", window = 0.15) { k, _ ->
                AnimState(opacity = clamp01(1 - k), sx = 1 - 0.7 * k, sy = 1 - 0.7 * k, py = 1.0)
            }
            t("Typewriter III", LETTER, Ease.OUT_QUAD, "Letters type in one after another, each with a white flash.", window = 0.12) { k, c ->
                AnimState(opacity = 1 - k.pow(8), whiten = k, echo = Echo(k, 0.2 * c.em, 0.0, 0.0, white = true))
            }
            t("Type One", LETTER, Ease.OUT_CUBIC, "Letters slide in from the right one at a time, squeezed, then open out.", window = 0.1) { k, c ->
                AnimState(opacity = 1 - k, tx = 0.5 * c.em * k, sx = 1 - 0.5 * k, px = 0.0)
            }
            t("Wipe Right", WHOLE, Ease.IN_OUT_SINE, "A soft edge reveals the text from left to right.") { k, _ -> AnimState(mask = revealRight(1 - k)) }
            t("Wipe Left", WHOLE, Ease.IN_OUT_SINE, "A soft edge reveals the text from right to left.") { k, _ -> AnimState(mask = revealLeft(1 - k)) }
            t("Wipe Up", WHOLE, Ease.IN_OUT_SINE, "A soft edge reveals the text from the bottom up.") { k, _ -> AnimState(mask = revealUp(1 - k)) }
            t("Wipe Down", WHOLE, Ease.IN_OUT_SINE, "A soft edge reveals the text from the top down.") { k, _ -> AnimState(mask = revealDown(1 - k)) }
            t("Unfold", WHOLE, Ease.OUT_CUBIC, "The text unrolls downwards from its top edge.") { k, _ -> AnimState(sy = 1 - k, py = 0.0, opacity = 1 - k.pow(3)) }
            t("Roll In", LETTER, Ease.OUT_CUBIC, "Each letter rolls in from the left, turning a full circle.", window = 0.5) { k, c ->
                AnimState(tx = -1.2 * c.em * k, rot = -360 * k, opacity = 1 - k)
            }
            t("Curtain Open", WHOLE, Ease.IN_OUT_CUBIC, "The text is revealed from the middle outwards to both sides.") { k, _ -> AnimState(mask = openX(1 - k)) }
            t("Split Horizontal", WHOLE, Ease.OUT_CUBIC, "A horizontal split opens from the middle line, up and down, as the text stretches to size.") { k, _ ->
                AnimState(mask = openY(1 - k), sy = 1 - 0.3 * k)
            }
            t("Split Vertical", LETTER, Ease.OUT_CUBIC, "Letters arrive alternately from above and below.", window = 0.6) { k, c ->
                AnimState(ty = alt(c.index) * -c.em * k, opacity = 1 - k)
            }
            t("Blinds In", WHOLE, Ease.LINEAR, "Six horizontal blinds open to show the text.") { k, _ -> AnimState(blinds = Blinds(6, 1 - k)) }
            t("Erase In", LETTER, Ease.IN_OUT_SINE, "Each letter is drawn in from the bottom up, one after another.", window = 0.35) { k, _ ->
                AnimState(mask = revealUp(1 - k))
            }
            t("Slide Right", WHOLE, Ease.OUT_CUBIC, "The text slides a short way to the right into place, fading in.") { k, c -> AnimState(tx = -1.5 * c.em * k, opacity = 1 - k) }
            t("Slide Left", WHOLE, Ease.OUT_CUBIC, "The text slides a short way to the left into place, fading in.") { k, c -> AnimState(tx = 1.5 * c.em * k, opacity = 1 - k) }
            t("Slide Up", WHOLE, Ease.OUT_CUBIC, "The text slides up into place, fading in.") { k, c -> AnimState(ty = 1.2 * c.em * k, opacity = 1 - k) }
            t("Slide Down", WHOLE, Ease.OUT_CUBIC, "The text slides down into place, fading in.") { k, c -> AnimState(ty = -1.2 * c.em * k, opacity = 1 - k) }
            t("Push Right", WHOLE, Ease.OUT_QUART, "The text is pushed in from the left edge of its own box, as if through a window.") { k, c ->
                AnimState(tx = -c.box.w * k, mask = Mask(k, -O, O, O))
            }
            t("Push Left", WHOLE, Ease.OUT_QUART, "The text is pushed in from the right edge of its own box.") { k, c ->
                AnimState(tx = c.box.w * k, mask = Mask(-O, -O, 1 - k, O))
            }
            t("Push Up", WHOLE, Ease.OUT_QUART, "The text is pushed up from the bottom edge of its own box.") { k, c ->
                AnimState(ty = c.box.h * k, mask = Mask(-O, -O, O, 1 - k))
            }
            t("Push Down", WHOLE, Ease.OUT_QUART, "The text is pushed down from the top edge of its own box.") { k, c ->
                AnimState(ty = -c.box.h * k, mask = Mask(-O, k, O, O))
            }
            t("Swing In", WHOLE, Ease.OUT_BACK, "The text swings in like a door hinged on its left edge, in perspective.") { k, _ ->
                AnimState(ry = 90 * k, px = 0.0, opacity = 1 - clamp01(k).pow(3))
            }
            t("Pendulum In", WHOLE, Ease.LINEAR, "The text hangs from its top and swings to rest like a pendulum.") { k, _ ->
                AnimState(rot = 45 * k.pow(1.5) * cos(3 * PI * (1 - k)), py = 0.0, opacity = minOf(1.0, (1 - k) * 4))
            }
            t("Sway In", LETTER, Ease.LINEAR, "Letters rock from side to side on their feet as they appear, settling one after another.", window = 0.6) { k, _ ->
                AnimState(rot = 25 * k * cos(2.5 * PI * (1 - k)), py = 1.0, opacity = minOf(1.0, (1 - k) * 4))
            }
            t("Glide In", WHOLE, Ease.OUT_EXPO, "The text glides in from the lower left, levelling out as it slows.") { k, c ->
                AnimState(tx = -2 * c.em * k, ty = 0.8 * c.em * k, rot = -8 * k, opacity = 1 - k)
            }
            t("Zoom In", WHOLE, Ease.OUT_CUBIC, "The text grows from nothing to full size.") { k, _ -> AnimState(sx = 1 - k, sy = 1 - k, opacity = 1 - k) }
            t("Zoom Out", WHOLE, Ease.OUT_CUBIC, "The text shrinks from very large down to full size.") { k, _ -> AnimState(sx = 1 + 1.5 * k, sy = 1 + 1.5 * k, opacity = 1 - k) }
            t("Pop Up", WHOLE, Ease.OUT_BACK_STRONG, "The text pops up from nothing, overshooting a little.") { k, _ ->
                AnimState(sx = 1 - k, sy = 1 - k, opacity = clamp01(1 - 1.5 * k))
            }
            t("Pop Down", WHOLE, Ease.OUT_BACK, "The text drops in size from big, dipping below full size before settling.") { k, _ ->
                AnimState(sx = 1 + 0.8 * k, sy = 1 + 0.8 * k, opacity = clamp01(1 - k))
            }
            t("Bounce In", WHOLE, Ease.OUT_BOUNCE, "The text drops from above and bounces to rest.") { k, c -> AnimState(ty = -2.5 * c.em * k, opacity = clamp01(1 - 3 * k)) }
            t("Smooth Bounce", WHOLE, Ease.OUT_BACK, "The text rises from below, overshoots once and eases back.") { k, c ->
                AnimState(ty = 1.5 * c.em * k, sy = 1 + 0.15 * k, opacity = clamp01(1 - k))
            }
            t("Mini Zoom", WHOLE, Ease.OUT_QUAD, "The text fades in while growing very slightly.") { k, _ -> AnimState(sx = 1 - 0.15 * k, sy = 1 - 0.15 * k, opacity = 1 - k) }
            t("Drop In", LETTER, Ease.OUT_BOUNCE, "Letters drop in one after another and bounce.", window = 0.5) { k, c -> AnimState(ty = -1.5 * c.em * k, opacity = clamp01(1 - 2 * k)) }
            t("Rise Up", LETTER, Ease.OUT_CUBIC, "Letters rise from below one after another, fading in.", window = 0.5) { k, c -> AnimState(ty = c.em * k, opacity = 1 - k) }
            t("Expand", LETTER, Ease.OUT_CUBIC, "Letters start bunched at the centre and spread out to their places.") { k, c ->
                AnimState(tx = (c.block.cx - c.box.cx) * k, opacity = 1 - k * k)
            }
            t("Compress", LETTER, Ease.OUT_CUBIC, "Letters start spread wide and close in to their places.") { k, c ->
                AnimState(tx = (c.box.cx - c.block.cx) * 1.5 * k, opacity = 1 - k)
            }
            t("Blow Up", LETTER, Ease.OUT_CUBIC, "Each letter shrinks from three times its size into place, one after another.", window = 0.4) { k, _ ->
                AnimState(sx = 1 + 2 * k, sy = 1 + 2 * k, opacity = 1 - k)
            }
            t("Spin In", WHOLE, Ease.OUT_CUBIC, "The text spins a full turn while growing into place.") { k, _ -> AnimState(rot = -360 * k, sx = 1 - 0.7 * k, sy = 1 - 0.7 * k, opacity = 1 - k) }
            t("Flip Up", WHOLE, Ease.OUT_BACK, "The text flips up into view about its horizontal middle, in perspective.") { k, _ -> AnimState(rx = 90 * k, opacity = 1 - clamp01(k).pow(2)) }
            t("Flip Down", WHOLE, Ease.OUT_BACK, "The text flips down into view about its horizontal middle, in perspective.") { k, _ -> AnimState(rx = -90 * k, opacity = 1 - clamp01(k).pow(2)) }
            t("Flip Left", WHOLE, Ease.OUT_BACK, "The text flips into view turning to the left about its vertical middle, in perspective.") { k, _ -> AnimState(ry = 90 * k, opacity = 1 - clamp01(k).pow(2)) }
            t("Flip Right", WHOLE, Ease.OUT_BACK, "The text flips into view turning to the right about its vertical middle, in perspective.") { k, _ -> AnimState(ry = -90 * k, opacity = 1 - clamp01(k).pow(2)) }
            t("Rotate In", WHOLE, Ease.OUT_CUBIC, "The text swings up a quarter turn about its bottom-left corner.") { k, _ -> AnimState(rot = 90 * k, px = 0.0, py = 1.0, opacity = 1 - k) }
            t("Twirl In", LETTER, Ease.OUT_CUBIC, "Each letter twirls half a turn as it grows in, one after another.", window = 0.5) { k, _ ->
                AnimState(rot = 180 * k, sx = 1 - k, sy = 1 - k, opacity = 1 - k)
            }
            t("Tumble In", LETTER, Ease.OUT_BOUNCE, "Letters tumble down from above, turning, and bounce into place.", window = 0.55) { k, c ->
                AnimState(ty = -1.2 * c.em * k, rot = 120 * alt(c.index) * k, opacity = clamp01(1 - 2 * k))
            }
            t("Random", LETTER, Ease.IN_OUT_SINE, "Letters fade in in a random order.", window = 0.25, order = Order.RANDOM) { k, _ -> fade(k) }
            t("Shuffle", LETTER, Ease.OUT_CUBIC, "Letters start scattered at random and gather into place.", window = 0.8) { k, c ->
                AnimState(tx = 1.5 * c.em * c.rand(1) * k, ty = 1.5 * c.em * c.rand(2) * k, opacity = 1 - k)
            }
            t("Word by Word", WORD, Ease.OUT_CUBIC, "Words appear one after another, rising slightly.", window = 0.35) { k, c -> AnimState(opacity = 1 - k, ty = 0.25 * c.em * k) }
            t("Letter by Letter", LETTER, Ease.IN_OUT_SINE, "Letters fade in one after another in a smooth wave.", window = 0.3) { k, _ -> fade(k) }
            t("Fly In", WHOLE, Ease.OUT_EXPO, "The text flies up from below the screen, shrinking to size.") { k, c ->
                AnimState(ty = c.pieces.canvasH * 0.6 * k, sx = 1 + 0.5 * k, sy = 1 + 0.5 * k, opacity = 1 - 0.5 * k)
            }
            t("Float In", WHOLE, Ease.IN_OUT_SINE, "The text floats up gently from a soft blur, drifting a little sideways.") { k, c ->
                AnimState(ty = 0.6 * c.em * k, tx = 0.25 * c.em * sin(2 * PI * k), blur = 0.12 * c.em * k, opacity = 1 - k)
            }
            t("Fall In", WHOLE, Ease.IN_QUAD, "The text falls from above, speeding up, and lands tilted straight.") { k, c ->
                AnimState(ty = -2 * c.em * k, rot = 12 * k, opacity = clamp01(1 - 1.2 * k))
            }
            t("Rain Down", LETTER, Ease.IN_QUAD, "Letters fall like raindrops at random moments.", window = 0.45, order = Order.RANDOM) { k, c ->
                AnimState(ty = -1.8 * c.em * k, opacity = clamp01(1 - 1.5 * k))
            }
            t("Rise Letter", LETTER, Ease.OUT_CUBIC, "Each letter rises out of an invisible floor at the bottom of its line.", window = 0.5) { k, c ->
                AnimState(ty = c.box.h * k, mask = Mask(-O, -O, O, 1 - k))
            }
            t("Slide & Fade", WORD, Ease.OUT_CUBIC, "Words slide in from the right one after another, fading in.", window = 0.5) { k, c -> AnimState(tx = c.em * k, opacity = 1 - k) }
            t("Pop & Fade", WORD, Ease.OUT_BACK_STRONG, "Words pop up one after another with a bounce, fading in.", window = 0.5) { k, _ ->
                AnimState(sx = 1 - 0.8 * k, sy = 1 - 0.8 * k, opacity = clamp01(1 - k))
            }
        }
    }.list
}
