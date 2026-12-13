package com.vedit.core.model.effect

import kotlin.math.floor

/**
 * The body effects (FX-15): twelve looks that follow the person in a video clip, shown in its Style › Body effects tab.
 * They read the clip's person matte (the segmenter's cut-out of the clip, `Clip.bodyMatte`) as `M(c)` in their shaders,
 * and are drawn once in `Compositor.renderFrame` for preview and export. Without a matte they draw nothing and the
 * reason is reported. Slot maps are next to each effect; the passes are in `PassesBody` (`:engine:render`). Lengths are
 * in canvas heights.
 */
internal object EffectCatalogF {
    private val G = EffectGroup.BODY

    val ALL: List<EffectDef> = listOf(
        // 0..2 colour, 3 line width, 4 glow.
        EffectDef("neon_outline", "Neon Outline", G, "A bright neon line traced round the person, with a soft glow.",
            listOf(colour(COLOUR, "Colour", 0x00E5FF), pct("width", "Width", 40.0), pct("glow", "Glow", 60.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.002 + 0.01 * d.u("width")
            this[4] = d.u("glow")
        },
        // 0..2 colour, 3 size, 4 strength, 5 pulse (0..1).
        EffectDef("glow_aura", "Glow Aura", G, "A soft glowing aura surrounds the person and breathes slowly.",
            listOf(colour(COLOUR, "Colour", 0xFFD54F), pct(SIZE, "Size", 50.0), pct(STRENGTH, "Strength", 70.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.01 + 0.04 * d.u(SIZE)
            this[4] = d.u(STRENGTH)
            this[5] = 0.5 + 0.5 * kotlin.math.sin(d.seconds * 2.4)
        },
        // 0 offset (canvas heights), 1 opacity.
        EffectDef("shadow_clone", "Shadow Clone", G, "Fading copies of the person stand beside them on both sides.",
            listOf(pct("distance", "Distance", 40.0), pct("opacity", "Opacity", 60.0))) { d ->
            this[0] = 0.03 + 0.12 * d.u("distance")
            this[1] = d.u("opacity")
        },
        // 0 strength.
        EffectDef("color_pop", "Color Pop", G, "The person stays in full colour while everything around turns black and white.",
            listOf(pct(STRENGTH, "Strength", 100.0))) { d ->
            this[0] = d.u(STRENGTH)
        },
        // 0 blur radius (canvas heights).
        EffectDef("background_blur", "Background Blur", G, "The background melts into a soft blur and the person stays sharp.",
            listOf(pct(STRENGTH, "Strength", 60.0))) { d ->
            this[0] = 0.004 + 0.03 * d.u(STRENGTH)
        },
        // 0 strength.
        EffectDef("spotlight", "Spotlight", G, "The background goes dark as if a stage spotlight falls on the person.",
            listOf(pct(STRENGTH, "Strength", 75.0))) { d ->
            this[0] = d.u(STRENGTH)
        },
        // 0 strength, 1 time, 2 flame height (canvas heights).
        EffectDef("fire_edge", "Fire Edge", G, "Flames flicker upwards from the person's outline.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct(SIZE, "Height", 50.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = d.seconds
            this[2] = 0.04 + 0.12 * d.u(SIZE)
        },
        // 0 amount (0..1), 1 star size (canvas heights), 2 time.
        EffectDef("sparkle_edge", "Sparkle Edge", G, "Little stars twinkle all along the person's outline.",
            listOf(pct(AMOUNT, "Amount", 60.0), pct(SIZE, "Size", 40.0))) { d ->
            this[0] = 0.2 + 0.8 * d.u(AMOUNT)
            this[1] = 0.012 + 0.03 * d.u(SIZE)
            this[2] = d.seconds
        },
        // 0..2 colour, 3 strength, 4 jitter. Changes shape 12 times a second.
        EffectDef("electric_edge", "Electric Edge", G, "Crackling lightning runs round the person's outline.",
            listOf(colour(COLOUR, "Colour", 0x7FB2FF), pct(STRENGTH, "Strength", 70.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = d.u(STRENGTH)
            this[4] = 0.006
            step = floor(d.seconds * 12).toInt()
        },
        // 0..2 colour, 3 strength, 4 time.
        EffectDef("hologram", "Hologram", G, "The person turns into a flickering see-through hologram with scan lines.",
            listOf(colour(COLOUR, "Colour", 0x40E0FF), pct(STRENGTH, "Strength", 80.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = d.u(STRENGTH)
            this[4] = d.seconds
        },
        // 0 strength, 1 hue turn (0..1 of the wheel, grows with time).
        EffectDef("rainbow_body", "Rainbow Body", G, "Rainbow colours flow over the person while the background stays as it is.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct(SPEED, "Speed", 40.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = (d.seconds * (0.1 + 0.9 * d.u(SPEED))) % 1.0
        },
        // 0..2 colour, 3 strength.
        EffectDef("background_colour", "Background Colour", G, "The background is replaced by one flat colour behind the person.",
            listOf(colour(COLOUR, "Colour", 0x1E88E5), pct(STRENGTH, "Strength", 100.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = d.u(STRENGTH)
        },
    )
}
