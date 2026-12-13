package com.vedit.core.model.effect

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Style effects (FX-14): twenty original looks shown in a selected clip's Style › Video effects tab, and as the
 * Style group of the Effects library. They are ordinary registry effects, drawn once by `Compositor.renderFrame` for
 * preview and export. Slot maps are next to each effect; the passes are in `PassesStyle` (`:engine:render`).
 * Lengths are in canvas heights, so the smaller preview and the export look the same.
 */
internal object EffectCatalogE {
    private val G = EffectGroup.STYLE

    val ALL: List<EffectDef> = listOf(
        // 0 strength.
        EffectDef("teal_orange", "Teal & Orange", G, "The cinema grade: cool teal shadows, warm orange skin and highlights.",
            listOf(pct(STRENGTH, "Strength", 70.0))) { d ->
            this[0] = d.u(STRENGTH)
        },
        // 0 strength, 1 contrast (0..1).
        EffectDef("noir", "Noir", G, "Hard black and white with deep shadows and dark corners, like an old crime film.",
            listOf(pct(STRENGTH, "Strength", 100.0), pct("contrast", "Contrast", 60.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = d.u("contrast")
        },
        // 0 strength.
        EffectDef("infrared", "Infrared", G, "Infrared film: green leaves turn pink and white, skies go deep.",
            listOf(pct(STRENGTH, "Strength", 85.0))) { d ->
            this[0] = d.u(STRENGTH)
        },
        // 0 strength.
        EffectDef("cross_process", "Cross Process", G, "Film developed in the wrong chemicals: punchy greens, yellow highlights, blue shadows.",
            listOf(pct(STRENGTH, "Strength", 75.0))) { d ->
            this[0] = d.u(STRENGTH)
        },
        // 0 strength, 1 hue turn (radians, grows with time).
        EffectDef("hue_cycle", "Hue Cycle", G, "Every colour slowly travels round the colour wheel and back to where it began.",
            listOf(pct(STRENGTH, "Strength", 100.0), pct(SPEED, "Speed", 30.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = (d.seconds * (0.1 + 1.4 * d.u(SPEED)) % 1.0) * 2 * PI
        },
        // 0 strength, 1 line width (canvas heights), 2 colour levels.
        EffectDef("comic", "Comic", G, "A comic-book panel: flat bright colours with bold black ink outlines.",
            listOf(pct(STRENGTH, "Strength", 100.0), pct("lines", "Lines", 50.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.0008 + 0.0024 * d.u("lines")
            this[2] = 5.0
        },
        // 0 strength, 1 brush step (canvas heights).
        EffectDef("oil_paint", "Oil Paint", G, "Smooth patches of colour with crisp edges, like a painting in oils.",
            listOf(pct(STRENGTH, "Strength", 100.0), pct(SIZE, "Brush size", 40.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.0012 + 0.0028 * d.u(SIZE)
        },
        // 0 strength, 1 blur radius (canvas heights).
        EffectDef("watercolor", "Watercolor", G, "Soft washes of colour that pool darker at the edges, on rough paper.",
            listOf(pct(STRENGTH, "Strength", 90.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.006
        },
        // 0 strength, 1 brightness threshold, 2 longest drip (canvas heights).
        EffectDef("pixel_drip", "Pixel Drip", G, "Bright colours melt downwards in long streaks, like wet paint.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct("threshold", "Threshold", 55.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.25 + 0.65 * d.u("threshold")
            this[2] = 0.25 * d.u(STRENGTH)
        },
        // 0 cell size (canvas heights), 1 edge darkness.
        EffectDef("hex_mosaic", "Hex Mosaic", G, "The picture rebuilt from flat honeycomb tiles.",
            listOf(pct(SIZE, "Tile size", 35.0), pct("edges", "Edges", 50.0))) { d ->
            this[0] = 0.012 + 0.06 * d.u(SIZE)
            this[1] = d.u("edges")
        },
        // 0 spread (canvas heights), 1 strength.
        EffectDef("prism", "Prism", G, "Rainbow fringes fan outwards from the middle, as through a glass prism.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct("spread", "Spread", 40.0)), movesPicture = true) { d ->
            this[0] = 0.004 + 0.03 * d.u("spread")
            this[1] = d.u(STRENGTH)
        },
        // 0 strength, 1 curve, 2 scan line count.
        EffectDef("crt", "CRT TV", G, "An old tube television: curved glass, glowing colour dots and scan lines.",
            listOf(pct(STRENGTH, "Strength", 80.0), pct("curve", "Curve", 40.0)), movesPicture = true) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.25 * d.u("curve")
            this[2] = 320.0
        },
        // 0 cell size (canvas heights), 1 glow.
        EffectDef("led_screen", "LED Screen", G, "The picture shown on a giant stadium screen of round coloured lights.",
            listOf(pct(SIZE, "Light size", 30.0), pct("glow", "Glow", 50.0))) { d ->
            this[0] = 0.006 + 0.03 * d.u(SIZE)
            this[1] = d.u("glow")
        },
        // 0 strength, 1 ring radius (canvas heights), 2 ring width, 3 fade (1 at birth, 0 at the edge).
        EffectDef("shockwave", "Shockwave", G, "A ring of force bursts from the middle and bends the picture as it passes.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct(SPEED, "Speed", 40.0)), movesPicture = true) { d ->
            val period = 2.2 - 1.6 * d.u(SPEED)
            val phase = (d.seconds / period) % 1.0
            this[0] = 0.04 * d.u(STRENGTH)
            this[1] = phase * 1.3
            this[2] = 0.08
            this[3] = 1.0 - phase
        },
        // 0 turn either side (radians).
        EffectDef("spin_blur", "Spin Blur", G, "The picture smeared round its middle, as if the camera were spinning.",
            listOf(pct(STRENGTH, "Strength", 50.0))) { d ->
            this[0] = 0.35 * d.u(STRENGTH)
        },
        // 0 amount (canvas heights), 1 time.
        EffectDef("heat_haze", "Heat Haze", G, "The air shimmers and wobbles as above a hot road.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SPEED, "Speed", 50.0)), movesPicture = true) { d ->
            this[0] = 0.016 * d.u(STRENGTH)
            this[1] = d.seconds * (1.0 + 5.0 * d.u(SPEED))
        },
        // 0 strength, 1 time, 2 wave amount (canvas heights).
        EffectDef("underwater", "Underwater", G, "Blue-green water with gentle waves and dancing light from the surface.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct(SPEED, "Speed", 40.0)), movesPicture = true) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = d.seconds * (0.3 + 1.5 * d.u(SPEED))
            this[2] = 0.008 * d.u(STRENGTH)
        },
        // 0 strength, 1 time, 2 cos, 3 sin of where the burn starts.
        EffectDef("film_burn", "Film Burn", G, "Orange and white light burns slowly in from the edge of the film.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct(SPEED, "Speed", 30.0))) { d ->
            val t = d.seconds * (0.1 + 0.6 * d.u(SPEED))
            this[0] = d.u(STRENGTH)
            this[1] = t
            val a = 0.8 + 0.6 * Noise.wander(d.seed, t * 0.5)
            this[2] = cos(a)
            this[3] = sin(a)
        },
        // 0 amount (how many lights show, 0..1), 1 size (canvas heights), 2 time.
        EffectDef("bokeh", "Bokeh", G, "Soft out-of-focus circles of coloured light drift over the picture.",
            listOf(pct(AMOUNT, "Amount", 50.0), pct(SIZE, "Size", 50.0))) { d ->
            this[0] = 0.2 + 0.8 * d.u(AMOUNT)
            this[1] = 0.03 + 0.09 * d.u(SIZE)
            this[2] = d.seconds
        },
        // 0 strength, 1..2 where the light comes from (canvas 0..1), 3 threshold.
        EffectDef("light_rays", "Light Rays", G, "Beams of light stream out from the bright parts, like sun through trees.",
            listOf(pct(STRENGTH, "Strength", 60.0), angle("angle", "Direction", 270.0))) { d ->
            this[0] = d.u(STRENGTH)
            // The source sits outside the picture in the chosen direction (270° = above).
            this[1] = 0.5 + 0.8 * cos(d.rad("angle"))
            this[2] = 0.5 + 0.8 * sin(d.rad("angle"))
            this[3] = 0.6
        },
    )
}
