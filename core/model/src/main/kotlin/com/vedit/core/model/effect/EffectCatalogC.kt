package com.vedit.core.model.effect

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Split, Light and Party effects. Particle effects put amount, size, speed and their own value in slots 12..15. */
internal object EffectCatalogC {
    private fun gap() = pct("gap", "Gap", 0.0)

    val SPLIT = listOf(
        // 0 columns, 1 rows, 2 gap (canvas heights).
        EffectDef("split_2", "Split 2", EffectGroup.SPLIT, "The picture twice, side by side or one above the other.",
            listOf(choice("layout", "Layout", 0, "Side by side", "Top and bottom"), gap()), movesPicture = true) { d ->
            val side = d.choice("layout") == 0
            this[0] = if (side) 2.0 else 1.0
            this[1] = if (side) 1.0 else 2.0
            this[2] = 0.04 * d.u("gap")
        },
        EffectDef("split_4", "Split 4", EffectGroup.SPLIT, "The picture four times in a 2 × 2 grid.", listOf(gap()), movesPicture = true) { d ->
            this[0] = 2.0; this[1] = 2.0; this[2] = 0.04 * d.u("gap")
        },
        EffectDef("split_9", "Split 9", EffectGroup.SPLIT, "The picture nine times in a 3 × 3 grid.", listOf(gap()), movesPicture = true) { d ->
            this[0] = 3.0; this[1] = 3.0; this[2] = 0.04 * d.u("gap")
        },
    )

    val LIGHT = listOf(
        // 0 strength, 1..3 colour, 4 darkness, 5 edge width.
        EffectDef("neon_edges", "Neon Edges", EffectGroup.LIGHT, "Outlines glow in neon colour over a darkened picture.",
            listOf(pct(STRENGTH, "Strength", 70.0), colour(COLOUR, "Colour", 0x00E5FF), pct("darkness", "Darkness", 70.0))) { d ->
            this[0] = d.u(STRENGTH)
            rgb(1, d, COLOUR)
            this[4] = d.u("darkness")
            this[5] = 0.0015
        },
        // 0 strength, 1 cos, 2 sin, 3 band position (−0.3..1.3), 4 band width.
        EffectDef("light_sweep", "Light Sweep", EffectGroup.LIGHT, "A band of light glides across the picture again and again.",
            listOf(pct(STRENGTH, "Strength", 60.0), angle("angle", "Angle", 30.0), pct(SPEED, "Speed", 50.0))) { d ->
            val period = 2.6 - 1.8 * d.u(SPEED)
            val phase = d.seconds / period + 0.5
            this[0] = d.u(STRENGTH)
            this[1] = cos(d.rad("angle"))
            this[2] = sin(d.rad("angle"))
            this[3] = (phase - floor(phase)) * 1.6 - 0.3
            this[4] = 0.12
        },
        // 0 flash amount, 1..3 colour. At most 2.5 flashes a second.
        EffectDef("flash", "Flash", EffectGroup.LIGHT, "The picture flashes to a colour and fades back, on a steady beat.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct(SPEED, "Speed", 30.0), colour(COLOUR, "Colour", 0xFFFFFF)), flashing = true) { d ->
            val period = Flashes.period(0.3 + 2.2 * d.u(SPEED))
            val (_, since) = Flashes.slot(d.seconds, period)
            // A longer fade than the default, so each flash reads as a flash (still one per slot).
            val f = d.u(STRENGTH) * Flashes.envelope(since, period, decay = (0.45 * period).coerceAtMost(0.3))
            this[0] = f
            rgb(1, d, COLOUR)
            flash = f.toFloat()
        },
        // 0 signed brightness change (on: towards white, off: darker). At most 2.5 cycles a second.
        EffectDef("strobe", "Strobe", EffectGroup.LIGHT, "Hard light-and-dark pulses, like a strobe light (kept slow for comfort).",
            listOf(pct(SPEED, "Speed", 50.0), pct(STRENGTH, "Strength", 60.0)), flashing = true) { d ->
            val period = Flashes.period(0.5 + 2.0 * d.u(SPEED))
            val (_, since) = Flashes.slot(d.seconds, period)
            val s = d.u(STRENGTH)
            val v = if (since < period * 0.35) 0.7 * s else -0.4 * s
            this[0] = v
            flash = v.toFloat()
        },
        EffectDef("sparkle", "Sparkle", EffectGroup.LIGHT, "Little star-shaped glints twinkle all over the picture.",
            listOf(pct(AMOUNT, "Amount", 50.0), pct(SIZE, "Size", 40.0), colour(COLOUR, "Colour", 0xFFF4C2)), particles = ParticleKind.SPARKLE) { d ->
            val c = d.colour(COLOUR)
            this[12] = d.u(AMOUNT); this[13] = d.u(SIZE); this[14] = 1.0
            this[15] = ((c[0] * 255).toInt() shl 16 or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt()).toDouble()
        },
        // 0 strength, 1 cos, 2 sin, 3 phase.
        EffectDef("rainbow_light", "Rainbow Light", EffectGroup.LIGHT, "Soft rainbow-coloured light drifts across the picture.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SPEED, "Speed", 40.0), angle("angle", "Angle", 45.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = cos(d.rad("angle"))
            this[2] = sin(d.rad("angle"))
            this[3] = d.seconds * (0.05 + 0.4 * d.u(SPEED))
        },
    )

    val PARTY = listOf(
        EffectDef("confetti", "Confetti", EffectGroup.PARTY, "Colourful paper confetti tumbles down over the picture.",
            listOf(pct(AMOUNT, "Amount", 60.0), pct(SIZE, "Size", 40.0), pct(SPEED, "Speed", 50.0)), particles = ParticleKind.CONFETTI) { d ->
            this[12] = d.u(AMOUNT); this[13] = d.u(SIZE); this[14] = 0.5 + d.u(SPEED)
        },
        // 0 strength, 1 spot movement phase, 2 beat brightness (the flash), 3 colour cycle. Beats at most 2 a second.
        EffectDef("disco_lights", "Disco Lights", EffectGroup.PARTY, "Coloured spotlights sweep over a dimmed picture, with a soft beat.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct(SPEED, "Speed", 40.0)), flashing = true) { d ->
            val s = d.u(STRENGTH)
            val period = Flashes.period(0.5 + 1.5 * d.u(SPEED))
            val (_, since) = Flashes.slot(d.seconds, period)
            val beat = 0.25 * s * Flashes.envelope(since, period, attack = 0.04, decay = 0.15)
            this[0] = s
            this[1] = d.seconds * (0.3 + 1.2 * d.u(SPEED)) + Noise.unit(d.seed, 3) * 20
            this[2] = beat
            this[3] = d.seconds * 0.1
            flash = beat.toFloat()
        },
        // Particles; slot 15 wind (−1..1). Pass: 0 cool tint.
        EffectDef("snow", "Snow", EffectGroup.PARTY, "Soft snowflakes drift down, blown by the wind.",
            listOf(pct(AMOUNT, "Amount", 50.0), pct(SIZE, "Size", 40.0), EffectSetting.Number("wind", "Wind", -100.0, 100.0, 0.0, unit = "")), particles = ParticleKind.SNOW) { d ->
            this[0] = 0.12
            this[12] = d.u(AMOUNT); this[13] = d.u(SIZE); this[14] = 1.0; this[15] = d.n("wind") / 100.0
        },
        // Particles; slot 15 slant (degrees). Pass: 0 darkening for a stormy look.
        EffectDef("rain", "Rain", EffectGroup.PARTY, "Streaks of rain fall at a slant over a darker, stormy picture.",
            listOf(pct(AMOUNT, "Amount", 60.0), EffectSetting.Number("slant", "Slant", -40.0, 40.0, 10.0, unit = "°"), pct(SPEED, "Speed", 50.0)), particles = ParticleKind.RAIN) { d ->
            this[0] = 0.25
            this[12] = d.u(AMOUNT); this[13] = 0.5; this[14] = 0.6 + 0.8 * d.u(SPEED); this[15] = d.n("slant")
        },
    )
}
