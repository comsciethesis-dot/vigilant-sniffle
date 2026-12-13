package com.vedit.core.model.effect

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * The second set of effects (post-Milestone 9 backlog item 1, Part B; FX-12): eleven original looks, listed after
 * the first 52 in their groups. Slot maps are next to each effect; the passes are in `PassesExtra` (`:engine:render`).
 */
internal object EffectCatalogD {
    val ALL: List<EffectDef> = listOf(
        // 0..2 shadow colour, 3..5 highlight colour, 6 strength.
        EffectDef("duotone", "Duotone", EffectGroup.BASIC, "The picture in two colours: one for the shadows, one for the highlights.",
            listOf(colour("shadows", "Shadows", 0x1B1464), colour("highlights", "Highlights", 0xFFB347), pct(STRENGTH, "Strength", 100.0))) { d ->
            rgb(0, d, "shadows")
            rgb(3, d, "highlights")
            this[6] = d.u(STRENGTH)
        },
        // 0 strength, 1 edge sample distance (canvas heights).
        EffectDef("sketch", "Sketch", EffectGroup.BASIC, "The picture as a pencil drawing: dark outlines on white paper.",
            listOf(pct(STRENGTH, "Strength", 85.0), pct("detail", "Detail", 50.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = 0.0008 + 0.0024 * (1 - d.u("detail"))
        },
        // 0 strength, 1 cos, 2 sin of the light's direction, 3 relief distance (canvas heights).
        EffectDef("emboss", "Emboss", EffectGroup.BASIC, "The picture pressed into grey metal, lit from one side.",
            listOf(pct(STRENGTH, "Strength", 80.0), angle("angle", "Light angle", 135.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = cos(d.rad("angle"))
            this[2] = sin(d.rad("angle"))
            this[3] = 0.0025
        },
        // 0 bar height (fraction of the canvas height), 1..3 colour.
        EffectDef("letterbox", "Letterbox", EffectGroup.BASIC, "Bars across the top and bottom, for a wide cinema look.",
            listOf(pct(SIZE, "Bar height", 40.0), colour(COLOUR, "Colour", 0x000000))) { d ->
            this[0] = 0.3 * d.u(SIZE)
            rgb(1, d, COLOUR)
        },
        // 0 offset (canvas heights), 1 drift angle (radians).
        EffectDef("double_vision", "Double Vision", EffectGroup.LENS, "Two faint copies of the picture drift apart and back, as if seeing double.",
            listOf(pct(STRENGTH, "Strength", 50.0), pct(SPEED, "Speed", 30.0)), movesPicture = true) { d ->
            this[0] = 0.05 * d.u(STRENGTH)
            this[1] = d.seconds * (0.4 + 2.6 * d.u(SPEED))
        },
        // 0 levels per channel.
        EffectDef("posterize", "Posterize", EffectGroup.RETRO, "Fewer colours, in flat bands like a screen print.",
            listOf(EffectSetting.Number("levels", "Levels", 2.0, 12.0, 4.0, unit = "", whole = true))) { d ->
            this[0] = d.n("levels")
        },
        // 0 cell size (canvas heights), 1 colour (1) or black ink (0).
        EffectDef("halftone", "Halftone", EffectGroup.RETRO, "The picture printed in round dots, like an old newspaper or comic.",
            listOf(pct(SIZE, "Dot size", 35.0), choice("ink", "Ink", 0, "Colour", "Black"))) { d ->
            this[0] = 0.006 + 0.03 * d.u(SIZE)
            this[1] = if (d.choice("ink") == 0) 1.0 else 0.0
        },
        // 0 strength, 1 grain. Grain changes 24 times a second.
        EffectDef("night_vision", "Night Vision", EffectGroup.RETRO, "Bright green night-vision scope with grain and dark edges.",
            listOf(pct(STRENGTH, "Strength", 100.0), pct("grain", "Grain", 40.0))) { d ->
            this[0] = d.u(STRENGTH)
            this[1] = d.u("grain")
            step = floor(d.seconds * 24).toInt()
        },
        // 0 tile size (canvas heights), 1 refraction (fraction of a tile).
        EffectDef("glass_tiles", "Glass Tiles", EffectGroup.DISTORT, "The picture seen through a wall of square glass blocks.",
            listOf(pct(SIZE, "Tile size", 40.0), pct(STRENGTH, "Strength", 50.0)), movesPicture = true) { d ->
            this[0] = 0.04 + 0.16 * d.u(SIZE)
            this[1] = 0.6 * d.u(STRENGTH)
        },
        // 0 strength.
        EffectDef("thermal", "Thermal", EffectGroup.LIGHT, "False colours like a heat camera: dark blue cold, through red, to white hot.",
            listOf(pct(STRENGTH, "Strength", 100.0))) { d ->
            this[0] = d.u(STRENGTH)
        },
        // 0 amount, 1 drift (canvas heights moved so far), 2..4 colour.
        EffectDef("fog", "Fog", EffectGroup.LIGHT, "Soft banks of fog drift slowly across the picture.",
            listOf(pct(AMOUNT, "Amount", 55.0), pct(SPEED, "Speed", 30.0), colour(COLOUR, "Colour", 0xDDE3EA))) { d ->
            this[0] = d.u(AMOUNT)
            this[1] = d.seconds * (0.01 + 0.09 * d.u(SPEED))
            rgb(2, d, COLOUR)
        },
    )

    /** The new effects of [group], in order. */
    fun of(group: EffectGroup): List<EffectDef> = ALL.filter { it.group == group }
}
