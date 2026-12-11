package com.vedit.core.model.effect

import kotlin.math.floor
import kotlin.math.pow

/** Short constructors for the catalog. */
internal fun pct(id: String, label: String, default: Double) = EffectSetting.Number(id, label, 0.0, 100.0, default)
internal fun angle(id: String, label: String, default: Double) = EffectSetting.Angle(id, label, default)
internal fun colour(id: String, label: String, rgb: Int) = EffectSetting.Colour(id, label, rgb)
internal fun choice(id: String, label: String, default: Int, vararg options: String) = EffectSetting.Choice(id, label, options.toList(), default)
internal fun point(id: String, label: String, x: Double, y: Double) = EffectSetting.Point(id, label, x, y)

internal const val STRENGTH = "strength"
internal const val SPEED = "speed"
internal const val SIZE = "size"
internal const val AMOUNT = "amount"
internal const val COLOUR = "colour"
internal const val CENTRE = "centre"

/** Writes colour [id] into slots [i]..[i]+2. */
internal fun DriveBuilder.rgb(i: Int, d: DriveInput, id: String) {
    val c = d.colour(id)
    this[i] = c[0]; this[i + 1] = c[1]; this[i + 2] = c[2]
}

/** Writes point [id] into slots [i] and [i]+1 (canvas 0..1, y down). */
internal fun DriveBuilder.xy(i: Int, d: DriveInput, id: String) {
    val c = d.point(id)
    this[i] = c[0]; this[i + 1] = c[1]
}

/**
 * Basic, Lens and Retro effects. Slot meanings are documented next to each effect and must match the GLSL in
 * `:engine:render` (`EffectPasses`). Lengths are fractions of the canvas height, so the preview (drawn smaller)
 * and the export look the same.
 */
internal object EffectCatalogA {
    val BASIC = listOf(
        // 0 radius, 1 how much of the blurred picture shows.
        EffectDef("blur", "Blur", EffectGroup.BASIC, "Softens the whole picture with a smooth Gaussian blur.", listOf(pct(STRENGTH, "Strength", 50.0))) { d ->
            val s = d.u(STRENGTH)
            this[0] = 0.002 + 0.03 * s.pow(1.3)
            this[1] = (s / 0.15).coerceAtMost(1.0)
        },
        // 0 amount, 1 radius.
        EffectDef("sharpen", "Sharpen", EffectGroup.BASIC, "Crisps up edges and fine detail (unsharp mask).", listOf(pct(STRENGTH, "Strength", 50.0), pct("radius", "Radius", 30.0))) { d ->
            this[0] = d.u(STRENGTH) * 3.0
            this[1] = 0.0006 + 0.004 * d.u("radius")
        },
        // 0 strength, 1 clear size, 2..4 colour.
        EffectDef("vignette", "Vignette", EffectGroup.BASIC, "Darkens (or tints) the corners to draw the eye to the middle.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct(SIZE, "Size", 50.0), colour(COLOUR, "Colour", 0x000000))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.15 + 0.6 * d.u(SIZE)
            rgb(2, d, COLOUR)
        },
        // 0 amount, 1 grain size, 2 colour grain; changes 24 times a second.
        EffectDef("grain", "Grain", EffectGroup.BASIC, "Adds moving film grain, in grey or in colour.",
            listOf(pct(STRENGTH, "Strength", 40.0), pct(SIZE, "Size", 30.0), choice("type", "Type", 0, "Mono", "Colour"))) { d ->
            this[0] = 0.04 + 0.36 * d.u(STRENGTH)
            this[1] = 0.0008 + 0.004 * d.u(SIZE)
            this[2] = d.choice("type").toDouble()
            step = floor(d.seconds * 24).toInt()
        },
        // 0 strength, 1 radius.
        EffectDef("soft_glow", "Soft Glow", EffectGroup.BASIC, "A dreamy haze: a blurred copy screened over the picture.", listOf(pct(STRENGTH, "Strength", 50.0), pct(SIZE, "Size", 50.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.01 + 0.05 * d.u(SIZE)
        },
        // 0 strength, 1 threshold, 2..4 tint, 5 radius.
        EffectDef("bloom", "Bloom", EffectGroup.BASIC, "Bright areas bleed light into their surroundings.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct("threshold", "Threshold", 60.0), colour(COLOUR, "Tint", 0xFFFFFF))) { d ->
            this[0] = d.u(STRENGTH) * 2.5
            this[1] = 0.3 + 0.65 * d.u("threshold")
            rgb(2, d, COLOUR)
            this[5] = 0.025
        },
    )

    val LENS = listOf(
        // 0 largest radius, 1..2 focus point, 3 sharp radius.
        EffectDef("lens_blur", "Lens Blur", EffectGroup.LENS, "Shallow depth of field: sharp around the focus point, round bokeh blur elsewhere.",
            listOf(pct(STRENGTH, "Strength", 50.0), point("focus", "Focus", 0.5, 0.5), pct(SIZE, "Focus size", 30.0))) { d ->
            this[0] = 0.004 + 0.028 * d.u(STRENGTH)
            xy(1, d, "focus")
            this[3] = 0.04 + 0.5 * d.u(SIZE)
        },
        // 0 amount, 1..2 centre.
        EffectDef("zoom_blur", "Zoom Blur", EffectGroup.LENS, "Streaks rush out from a centre point, as when zooming during the exposure.",
            listOf(pct(STRENGTH, "Strength", 50.0), point(CENTRE, "Centre", 0.5, 0.5))) { d ->
            this[0] = 0.25 * d.u(STRENGTH)
            xy(1, d, CENTRE)
        },
        // 0 length, 1 cos, 2 sin of the direction (0° = left to right, clockwise).
        EffectDef("motion_blur", "Motion Blur", EffectGroup.LENS, "Smears the picture along one direction, as if it moved fast during the exposure.",
            listOf(pct(STRENGTH, "Strength", 50.0), angle("direction", "Direction", 0.0))) { d ->
            this[0] = 0.08 * d.u(STRENGTH)
            this[1] = kotlin.math.cos(d.rad("direction"))
            this[2] = kotlin.math.sin(d.rad("direction"))
        },
        // 0 strength, 1 focus height (from the top), 2 half band width.
        EffectDef("tilt_shift", "Tilt Shift", EffectGroup.LENS, "Blurs above and below a sharp band, so the scene looks like a miniature.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct("position", "Position", 50.0), pct(SIZE, "Band", 30.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = d.u("position")
            this[2] = 0.03 + 0.3 * d.u(SIZE)
        },
        // 0 bulge amount.
        EffectDef("fisheye", "Fisheye", EffectGroup.LENS, "A wide-angle barrel lens that bends straight lines round a circle.",
            listOf(pct(STRENGTH, "Strength", 60.0)), movesPicture = true) { d ->
            this[0] = d.u(STRENGTH)
        },
        // 0 brightness, 1..2 light position, 3..5 colour, 6 shimmer.
        EffectDef("lens_flare", "Lens Flare", EffectGroup.LENS, "A sun-like light with a streak, halo and ghosts across the frame.",
            listOf(pct(STRENGTH, "Brightness", 60.0), point("position", "Light position", 0.25, 0.22), colour(COLOUR, "Colour", 0xFFB65C))) { d ->
            this[0] = 1.5 * d.u(STRENGTH)
            xy(1, d, "position")
            rgb(3, d, COLOUR)
            this[6] = 1.0 + 0.08 * Noise.smooth(d.seed, d.seconds * 2.0)
        },
        // 0 offset, 1 mode (0 radial, 1 horizontal).
        EffectDef("chromatic_aberration", "Chromatic Aberration", EffectGroup.LENS, "Red and blue fringes split apart towards the edges, like a cheap lens.",
            listOf(pct(STRENGTH, "Strength", 40.0), choice("mode", "Mode", 0, "Radial", "Horizontal"))) { d ->
            this[0] = 0.02 * d.u(STRENGTH)
            this[1] = d.choice("mode").toDouble()
        },
    )

    val RETRO = listOf(
        // 0 strength, 1 noise, 2 tracking band position, 3 line jitter; changes 30 times a second.
        EffectDef("vhs", "VHS", EffectGroup.RETRO, "A worn videotape: bleeding colour, wobbling lines, a rolling tracking band and tape noise.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct("noise", "Noise", 40.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = d.u("noise")
            this[2] = (d.seconds * 0.12 + Noise.unit(d.seed, 1)) % 1.0
            this[3] = 0.003 * d.u(STRENGTH)
            step = floor(d.seconds * 30).toInt()
        },
        // 0 strength, 1 brightness flicker (under 10%), 2..3 gate weave; changes 12 times a second.
        EffectDef("old_film", "Old Film", EffectGroup.RETRO, "Sepia film with gentle flicker, gate weave, grain and a dark edge.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct("flicker", "Flicker", 50.0))) { d ->
            val k = floor(d.seconds * 12).toLong()
            step = k.toInt()
            this[0] = d.u(STRENGTH)
            // Small, so it never counts as a flash (below a 10% change).
            this[1] = 1.0 + 0.07 * d.u("flicker") * Noise.signed(d.seed, k)
            this[2] = 0.002 * d.u(STRENGTH) * Noise.smooth(d.seed + 7, d.seconds * 3)
            this[3] = 0.003 * d.u(STRENGTH) * Noise.smooth(d.seed + 9, d.seconds * 2.5)
        },
        // 0 how many scratches (0..8), 1 visibility; the pattern jumps 4 to 16 times a second.
        EffectDef("film_scratches", "Film Scratches", EffectGroup.RETRO, "Thin vertical scratches that jump about, as on a damaged print.",
            listOf(pct(AMOUNT, "Amount", 50.0), pct(SPEED, "Speed", 50.0))) { d ->
            this[0] = 1.0 + 7.0 * d.u(AMOUNT)
            this[1] = 0.35 + 0.5 * d.u(AMOUNT)
            step = floor(d.seconds * (4 + 12 * d.u(SPEED))).toInt()
        },
        // 0 strength, 1..3 colour, 4 drift phase.
        EffectDef("light_leaks", "Light Leaks", EffectGroup.RETRO, "Warm glowing patches drift in from the edges, as from light leaking into a camera.",
            listOf(pct(STRENGTH, "Strength", 60.0), colour(COLOUR, "Colour", 0xFF6A2B), pct(SPEED, "Speed", 40.0))) { d ->
            this[0] = d.u(STRENGTH)
            rgb(1, d, COLOUR)
            this[4] = d.seconds * (0.1 + 0.6 * d.u(SPEED)) + Noise.unit(d.seed, 2) * 10
        },
        // Particles: 12 amount, 13 size, 14 speed, 15 unused.
        EffectDef("dust", "Dust", EffectGroup.RETRO, "Specks of dust and lint flicker over the film.",
            listOf(pct(AMOUNT, "Amount", 50.0), pct(SIZE, "Size", 40.0)), particles = ParticleKind.DUST) { d ->
            this[12] = d.u(AMOUNT); this[13] = d.u(SIZE); this[14] = 1.0
        },
        // 0 strength, 1 line period, 2 roll.
        EffectDef("scan_lines", "Scan Lines", EffectGroup.RETRO, "Dark horizontal lines and a phosphor mask, like an old CRT screen.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SIZE, "Line size", 30.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.004 + 0.016 * d.u(SIZE)
            this[2] = d.seconds * 0.02
        },
        // 0 pixel size, 1 levels per colour.
        EffectDef("eight_bit", "8-bit", EffectGroup.RETRO, "Big pixels and a few dithered colours, like an old game console.",
            listOf(pct(SIZE, "Pixel size", 40.0), pct("colours", "Colours", 30.0))) { d ->
            this[0] = 0.006 + 0.034 * d.u(SIZE)
            this[1] = 2.0 + kotlin.math.round(6 * d.u("colours"))
        },
    )
}
