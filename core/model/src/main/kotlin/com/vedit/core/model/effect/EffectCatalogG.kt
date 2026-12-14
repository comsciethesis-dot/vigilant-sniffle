package com.vedit.core.model.effect

import kotlin.math.floor

/**
 * The pose effects (FX-16): eight looks that follow the person's arms, hands, legs and face, listed after the body
 * effects in a video clip's Style › Body effects tab. They read the clip's tracked body points (`Clip.pose`, 33 points
 * from the Pose Landmarker, now and 0.1 s and 0.2 s earlier) as `P(k)`, `PB(k)`, `PC(k)` in their shaders, and are drawn
 * once in `Compositor.renderFrame` for preview and export. Where no person was tracked they draw nothing. Slot maps are
 * next to each effect; the passes are in `PassesPose` (`:engine:render`). Lengths are in canvas heights.
 */
internal object EffectCatalogG {
    private val G = EffectGroup.BODY

    private fun pose(
        id: String, name: String, description: String, settings: List<EffectSetting>, driver: DriveBuilder.(DriveInput) -> Unit,
    ) = EffectDef(id, name, G, description, settings, pose = true, driver = driver)

    val ALL: List<EffectDef> = listOf(
        // 0..2 colour, 3 bolt width, 4 strength. Bolts change shape 15 times a second.
        pose("lightning_hands", "Lightning Hands", "Crackling lightning runs down both forearms and leaps between the hands.",
            listOf(colour(COLOUR, "Colour", 0x9FD8FF), pct(SIZE, "Size", 50.0), pct(STRENGTH, "Strength", 80.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.004 + 0.012 * d.u(SIZE)
            this[4] = d.u(STRENGTH)
            step = floor(d.seconds * 15).toInt()
        },
        // 0 flame height, 1 strength, 2 time.
        pose("fire_hands", "Fire Hands", "Flames burn on both hands and follow every move.",
            listOf(pct(SIZE, "Size", 50.0), pct(STRENGTH, "Strength", 80.0))) { d ->
            this[0] = 0.05 + 0.15 * d.u(SIZE)
            this[1] = d.u(STRENGTH)
            this[2] = d.seconds
        },
        // 0..2 colour, 3 line width, 4 glow, 6 time.
        pose("neon_skeleton", "Neon Skeleton", "Glowing neon lines trace the arms, legs and body like a light-up skeleton.",
            listOf(colour(COLOUR, "Colour", 0x39FF14), pct("width", "Width", 40.0), pct("glow", "Glow", 60.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.003 + 0.01 * d.u("width")
            this[4] = d.u("glow")
            this[6] = d.seconds
        },
        // 0..2 colour, 3 width, 4 strength.
        pose("light_trails", "Light Trails", "Hands and feet leave glowing streaks of light as they move.",
            listOf(colour(COLOUR, "Colour", 0xFF4FD8), pct("width", "Width", 50.0), pct(STRENGTH, "Strength", 80.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.006 + 0.02 * d.u("width")
            this[4] = d.u(STRENGTH)
        },
        // 0..2 colour, 3 size, 4 strength, 5 time.
        pose("energy_orb", "Energy Orb", "A swirling ball of energy floats between the hands and grows as they part.",
            listOf(colour(COLOUR, "Colour", 0x7C4DFF), pct(SIZE, "Size", 50.0), pct(STRENGTH, "Strength", 80.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.4 + 0.8 * d.u(SIZE)
            this[4] = d.u(STRENGTH)
            this[5] = d.seconds
        },
        // 0..2 colour, 3 size, 4 strength, 5 time.
        pose("power_fists", "Power Fists", "The fists glow with power and send out rings when they move fast.",
            listOf(colour(COLOUR, "Colour", 0xFFB300), pct(SIZE, "Size", 50.0), pct(STRENGTH, "Strength", 80.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.02 + 0.04 * d.u(SIZE)
            this[4] = d.u(STRENGTH)
            this[5] = d.seconds
        },
        // 0 amount, 1 size, 2 time.
        pose("sparkle_steps", "Sparkle Steps", "Sparkles burst from the feet with every step.",
            listOf(pct(AMOUNT, "Amount", 60.0), pct(SIZE, "Size", 50.0))) { d ->
            this[0] = 0.3 + 0.7 * d.u(AMOUNT)
            this[1] = 0.008 + 0.02 * d.u(SIZE)
            this[2] = d.seconds
        },
        // 0..2 colour, 3 beam width, 4 strength, 5 time.
        pose("laser_eyes", "Laser Eyes", "Bright laser beams shoot from the eyes the way the face is turned.",
            listOf(colour(COLOUR, "Colour", 0xFF1744), pct("width", "Width", 40.0), pct(STRENGTH, "Strength", 80.0))) { d ->
            rgb(0, d, COLOUR)
            this[3] = 0.003 + 0.01 * d.u("width")
            this[4] = d.u(STRENGTH)
            this[5] = d.seconds
        },
    )
}
