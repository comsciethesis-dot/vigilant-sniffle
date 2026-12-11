package com.vedit.core.model.effect

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/**
 * Glitch, Motion and Distort effects. Motion effects share one transform pass: 0 shift x, 1 shift y (canvas
 * widths and heights), 2 turn (radians, clockwise), 3 zoom, 4..5 pivot (canvas, y down), 6 edge glow amount,
 * 7..9 edge glow colour.
 */
internal object EffectCatalogB {
    /** A glitch burst for slot [k]: the first slot always has one, so a short clip always shows it. */
    private fun burst(d: DriveInput, rate: Double, chance: Double, length: Double): Pair<Double, Long> {
        val period = Flashes.period(rate)
        val (k, since) = Flashes.slot(d.seconds, period)
        val on = k == 0L || Noise.unit(d.seed, 1000 + k) < chance
        val len = period * length * (0.7 + 0.3 * Noise.unit(d.seed, 2000 + k))
        val v = if (on && since < len) (since / 0.02).coerceAtMost(1.0) else 0.0
        return v to k
    }

    val GLITCH = listOf(
        // 0 burst (0..1) × strength, 1 slot number, 2 fast sub-step, 3 calm jitter. Bursts at most 2.5 a second.
        EffectDef("glitch", "Glitch", EffectGroup.GLITCH, "Short digital breakdowns: torn slices, colour splits and shifted bands, a few times a second.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct(SPEED, "Speed", 50.0)), flashing = true) { d ->
            val s = d.u(STRENGTH)
            val (b, k) = burst(d, 0.6 + 1.9 * d.u(SPEED), 0.55 + 0.4 * s, 0.45)
            this[0] = b * s
            this[1] = k.toDouble()
            this[2] = floor(d.seconds * 20) % 97
            this[3] = 0.1 * s
            step = floor(d.seconds * 20).toInt()
            flash = (0.2 * b * s).toFloat()
        },
        // 0 offset, 1 cos, 2 sin, 3 wobble.
        EffectDef("rgb_split", "RGB Split", EffectGroup.GLITCH, "The red, green and blue layers slide apart along one direction.",
            listOf(pct(AMOUNT, "Amount", 40.0), angle("direction", "Direction", 0.0))) { d ->
            this[0] = 0.03 * d.u(AMOUNT)
            this[1] = kotlin.math.cos(d.rad("direction"))
            this[2] = kotlin.math.sin(d.rad("direction"))
            this[3] = 1.0 + 0.15 * sin(d.seconds * 3.1)
        },
        // 0 cell size.
        EffectDef("pixelate", "Pixelate", EffectGroup.GLITCH, "Turns the picture into a mosaic of square blocks.", listOf(pct(SIZE, "Size", 40.0))) { d ->
            this[0] = 0.006 + 0.08 * d.u(SIZE)
        },
        // 0 strength, 1 block size; blocks jump 8 times a second.
        EffectDef("block_glitch", "Block Glitch", EffectGroup.GLITCH, "Square blocks of the picture jump out of place and change colour.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct(SIZE, "Block size", 50.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.03 + 0.12 * d.u(SIZE)
            step = floor(d.seconds * 8).toInt()
        },
        // 0 amount, 1 block size; changes 15 times a second.
        EffectDef("digital_noise", "Digital Noise", EffectGroup.GLITCH, "Coloured blocky noise, noise lines and broken compression blocks.",
            listOf(pct(AMOUNT, "Amount", 50.0), pct(SIZE, "Block size", 30.0))) { d ->
            this[0] = d.u(AMOUNT)
            this[1] = 0.002 + 0.012 * d.u(SIZE)
            step = floor(d.seconds * 15).toInt()
        },
        // 0 static burst (0..1), 1 strength, 2 rolling bar; bursts at most 2.5 a second.
        EffectDef("signal_lost", "Signal Lost", EffectGroup.GLITCH, "A failing broadcast: the picture rolls and fades, broken by bursts of TV static.",
            listOf(pct(STRENGTH, "Strength", 70.0), pct(SPEED, "Speed", 50.0)), flashing = true) { d ->
            val s = d.u(STRENGTH)
            val (b, _) = burst(d, 0.3 + 2.2 * d.u(SPEED), 0.5 + 0.4 * s, 0.35)
            this[0] = b * (0.5 + 0.5 * s)
            this[1] = s
            this[2] = (d.seconds * 0.3) % 1.0
            step = floor(d.seconds * 24).toInt()
            flash = (0.6 * b * (0.5 + 0.5 * s)).toFloat()
        },
    )

    private fun DriveBuilder.transform(dx: Double, dy: Double, turn: Double, zoom: Double, px: Double = 0.5, py: Double = 0.5) {
        this[0] = dx; this[1] = dy; this[2] = turn; this[3] = zoom; this[4] = px; this[5] = py
    }

    val MOTION = listOf(
        EffectDef("camera_shake", "Camera Shake", EffectGroup.MOTION, "A handheld camera shaking: the picture jolts and twists, zoomed in to hide the edges.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SPEED, "Speed", 50.0)), movesPicture = true) { d ->
            val s = d.u(STRENGTH)
            val f = 2.0 + 10.0 * d.u(SPEED)
            val t = d.seconds * f
            transform(0.035 * s * Noise.wander(d.seed, t), 0.035 * s * Noise.wander(d.seed + 1, t + 31.0), 0.06 * s * Noise.wander(d.seed + 2, t + 77.0), 1.0 + 0.09 * s)
        },
        EffectDef("zoom_pulse", "Zoom Pulse", EffectGroup.MOTION, "The picture punches in on a beat and eases back out.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SPEED, "Speed", 50.0)), movesPicture = true) { d ->
            val beats = d.seconds * (0.5 + 2.5 * d.u(SPEED))
            val phase = beats - floor(beats)
            transform(0.0, 0.0, 0.0, 1.0 + 0.3 * d.u(STRENGTH) * exp(-phase * 5.0))
        },
        EffectDef("swing", "Swing", EffectGroup.MOTION, "The picture swings like a pendulum hanging from above.",
            listOf(EffectSetting.Number("angle", "Angle", 0.0, 45.0, 15.0, unit = "°"), pct(SPEED, "Speed", 40.0)), movesPicture = true) { d ->
            val a = d.n("angle") * PI / 180
            transform(0.0, 0.0, a * sin(2 * PI * d.seconds * (0.3 + 1.2 * d.u(SPEED))), 1.0 + 0.9 * sin(a), 0.5, -0.4)
        },
        // Own pass: 0 amplitude, 1 phase.
        EffectDef("wobble", "Wobble", EffectGroup.MOTION, "The picture wobbles like jelly, squashing and stretching in waves.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SPEED, "Speed", 50.0)), movesPicture = true) { d ->
            this[0] = 0.06 * d.u(STRENGTH)
            this[1] = d.seconds * (3.0 + 9.0 * d.u(SPEED))
        },
        EffectDef("heartbeat", "Heartbeat", EffectGroup.MOTION, "A double thump, lub-dub, with a red pulse at the edges.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SPEED, "Speed", 50.0)), movesPicture = true) { d ->
            val bpm = 50.0 + 100.0 * d.u(SPEED)
            val beat = d.seconds * bpm / 60.0
            val f = (beat - floor(beat)) * 60.0 / bpm
            val pulse = exp(-f * 14.0) + 0.7 * (if (f >= 0.28) exp(-(f - 0.28) * 14.0) else 0.0)
            val s = d.u(STRENGTH)
            transform(0.0, 0.0, 0.0, 1.0 + 0.14 * s * pulse)
            this[6] = 0.2 * s + 0.4 * s * pulse
            this[7] = 0.85; this[8] = 0.05; this[9] = 0.12
        },
        EffectDef("slow_zoom", "Slow Zoom", EffectGroup.MOTION, "A slow, smooth zoom in or out over the whole effect clip (Ken Burns).",
            listOf(pct(AMOUNT, "Amount", 40.0), choice("direction", "Direction", 0, "Zoom in", "Zoom out"), point(CENTRE, "Centre", 0.5, 0.5)), movesPicture = true) { d ->
            val prog = d.progress
            val eased = prog * prog * (3 - 2 * prog)
            val z = 0.6 * d.u(AMOUNT) * (if (d.choice("direction") == 0) eased else 1 - eased)
            val c = d.point(CENTRE)
            transform(0.0, 0.0, 0.0, 1.0 + z, c[0], c[1])
        },
    )

    val DISTORT = listOf(
        // 0 amplitude, 1 wavelength, 2 phase.
        EffectDef("wave", "Wave", EffectGroup.DISTORT, "Rows of the picture sway sideways in a travelling wave.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SIZE, "Size", 50.0), pct(SPEED, "Speed", 50.0)), movesPicture = true) { d ->
            this[0] = 0.04 * d.u(STRENGTH)
            this[1] = 0.05 + 0.45 * d.u(SIZE)
            this[2] = d.seconds * (1.0 + 6.0 * d.u(SPEED))
        },
        // 0 amplitude, 1 wavelength, 2 phase, 3..4 centre.
        EffectDef("ripple", "Ripple", EffectGroup.DISTORT, "Rings spread outwards from a point, as on water.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SIZE, "Size", 50.0), point(CENTRE, "Centre", 0.5, 0.5)), movesPicture = true) { d ->
            this[0] = 0.025 * d.u(STRENGTH)
            this[1] = 0.03 + 0.15 * d.u(SIZE)
            this[2] = d.seconds * 4.0
            xy(3, d, CENTRE)
        },
        // 0 turn at the centre (radians), 1 radius, 2..3 centre.
        EffectDef("swirl", "Swirl", EffectGroup.DISTORT, "Twists the picture round a point, strongest in the middle.",
            listOf(EffectSetting.Number(STRENGTH, "Strength", -100.0, 100.0, 60.0), pct(SIZE, "Size", 50.0), point(CENTRE, "Centre", 0.5, 0.5)), movesPicture = true) { d ->
            this[0] = d.n(STRENGTH) / 100.0 * 4 * PI
            this[1] = 0.1 + 0.8 * d.u(SIZE)
            xy(2, d, CENTRE)
        },
        // 0 strength, 1 radius, 2..3 centre.
        EffectDef("bulge", "Bulge", EffectGroup.DISTORT, "Swells the picture outwards round a point, like a magnifying bubble.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct(SIZE, "Size", 50.0), point(CENTRE, "Centre", 0.5, 0.5)), movesPicture = true) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.1 + 0.7 * d.u(SIZE)
            xy(2, d, CENTRE)
        },
        EffectDef("pinch", "Pinch", EffectGroup.DISTORT, "Squeezes the picture inwards towards a point.",
            listOf(pct(STRENGTH, "Strength", 60.0), pct(SIZE, "Size", 50.0), point(CENTRE, "Centre", 0.5, 0.5)), movesPicture = true) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.1 + 0.7 * d.u(SIZE)
            xy(2, d, CENTRE)
        },
        // 0 segments, 1 turn (radians).
        EffectDef("kaleidoscope", "Kaleidoscope", EffectGroup.DISTORT, "Mirrored wedges repeat round the centre, slowly turning.",
            listOf(EffectSetting.Number("segments", "Segments", 2.0, 12.0, 6.0, unit = "", whole = true), angle("angle", "Angle", 0.0), pct(SPEED, "Spin", 20.0)), movesPicture = true) { d ->
            this[0] = d.n("segments")
            this[1] = d.rad("angle") + d.seconds * 1.2 * d.u(SPEED)
        },
        // 0 mode, 1 mirror line (0..1).
        EffectDef("mirror", "Mirror", EffectGroup.DISTORT, "One half of the picture is reflected onto the other.",
            listOf(choice("direction", "Direction", 0, "Left to right", "Right to left", "Top to bottom", "Bottom to top"), pct("position", "Position", 50.0)), movesPicture = true) { d ->
            this[0] = d.choice("direction").toDouble()
            this[1] = 0.2 + 0.6 * d.u("position")
        },
    )
}
