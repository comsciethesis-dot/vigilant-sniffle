package com.vedit.core.model.effect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-01, FX-12, FX-14: the registry holds the owner's 52 effects, the 11 of the second set and the 20 Style effects with their exact names, groups and order, and valid settings. */
class EffectRegistryTest {
    private val expected = linkedMapOf(
        EffectGroup.BASIC to listOf("Blur", "Sharpen", "Vignette", "Grain", "Soft Glow", "Bloom", "Duotone", "Sketch", "Emboss", "Letterbox"),
        EffectGroup.LENS to listOf("Lens Blur", "Zoom Blur", "Motion Blur", "Tilt Shift", "Fisheye", "Lens Flare", "Chromatic Aberration", "Double Vision"),
        EffectGroup.RETRO to listOf("VHS", "Old Film", "Film Scratches", "Light Leaks", "Dust", "Scan Lines", "8-bit", "Posterize", "Halftone", "Night Vision"),
        EffectGroup.GLITCH to listOf("Glitch", "RGB Split", "Pixelate", "Block Glitch", "Digital Noise", "Signal Lost"),
        EffectGroup.MOTION to listOf("Camera Shake", "Zoom Pulse", "Swing", "Wobble", "Heartbeat", "Slow Zoom"),
        EffectGroup.DISTORT to listOf("Wave", "Ripple", "Swirl", "Bulge", "Pinch", "Kaleidoscope", "Mirror", "Glass Tiles"),
        EffectGroup.SPLIT to listOf("Split 2", "Split 4", "Split 9"),
        EffectGroup.LIGHT to listOf("Neon Edges", "Light Sweep", "Flash", "Strobe", "Sparkle", "Rainbow Light", "Thermal", "Fog"),
        EffectGroup.PARTY to listOf("Confetti", "Disco Lights", "Snow", "Rain"),
        EffectGroup.STYLE to listOf(
            "Teal & Orange", "Noir", "Infrared", "Cross Process", "Hue Cycle", "Comic", "Oil Paint", "Watercolor", "Pixel Drip", "Hex Mosaic",
            "Prism", "CRT TV", "LED Screen", "Shockwave", "Spin Blur", "Heat Haze", "Underwater", "Film Burn", "Bokeh", "Light Rays",
        ),
        EffectGroup.BODY to listOf(
            "Neon Outline", "Glow Aura", "Shadow Clone", "Color Pop", "Background Blur", "Spotlight", "Fire Edge", "Sparkle Edge",
            "Electric Edge", "Hologram", "Rainbow Body", "Background Colour",
            "Lightning Hands", "Fire Hands", "Neon Skeleton", "Light Trails", "Energy Orb", "Power Fists", "Sparkle Steps", "Laser Eyes",
        ),
    )

    @Test fun holdsAll103EffectsWithExactNamesGroupsAndOrder() {
        assertEquals(103, EffectRegistry.ALL.size)
        assertEquals(expected.keys.toList(), EffectGroup.entries.toList())
        assertEquals(expected.values.flatten(), EffectRegistry.ALL.map { it.name })
        for ((group, names) in expected) assertEquals(group.label, names, EffectRegistry.inGroup(group).map { it.name })
        assertEquals("ids are unique", 103, EffectRegistry.ALL.map { it.id }.toSet().size)
        EffectRegistry.ALL.forEach { assertTrue("${it.name} has a description", it.description.length in 20..140) }
    }

    @Test fun everySettingHasAValidRangeAndDefaultAndOneToThreeSettings() {
        for (def in EffectRegistry.ALL) {
            assertTrue(def.name, def.settings.size in 1..3)
            for (s in def.settings) {
                assertTrue("${def.name}.${s.id} label", s.label.isNotBlank())
                when (s) {
                    is EffectSetting.Number -> assertTrue("${def.name}.${s.id}", s.min < s.max && s.default in s.min..s.max)
                    is EffectSetting.Angle -> assertTrue(s.default in 0.0..360.0)
                    is EffectSetting.Choice -> assertTrue(s.options.size >= 2 && s.default in s.options.indices)
                    is EffectSetting.Point -> assertTrue(s.defaultX in 0.0..1.0 && s.defaultY in 0.0..1.0)
                    is EffectSetting.Colour -> assertTrue(s.defaults.values.all { it in 0.0..1.0 })
                }
                // Defaults are inside the range, and out-of-range or broken values are brought back in.
                for (k in s.keys) {
                    val d = s.defaults.getValue(k)
                    assertEquals("${def.name}.$k default kept", d, s.clamp(k, d), 0.0)
                    assertTrue(s.clamp(k, 1e9) <= 1e9 && s.clamp(k, Double.NaN).isFinite())
                }
            }
            assertEquals(def.settings.flatMap { it.keys }.toSet(), def.defaults.keys)
        }
        // Every kind of setting is used somewhere.
        val kinds = EffectRegistry.ALL.flatMap { it.settings }.map { it::class }.toSet()
        assertEquals(5, kinds.size)
    }

    @Test fun driveIsFiniteAtDefaultsAndExtremes() {
        for (def in EffectRegistry.ALL) {
            val variants = listOf(def.defaults, def.normalized(def.defaults.mapValues { 1e9 }), def.normalized(def.defaults.mapValues { -1e9 }))
            for (values in variants) for (us in listOf(0L, 333_333L, 2_999_999L, 60_000_000L)) {
                val d = def.drive(DriveInput(def, values, us, 3_000_000, 42, 16.0 / 9))
                assertEquals(16, d.p.size)
                assertTrue("${def.name} at $us: ${d.p.toList()}", d.p.all { it.isFinite() } && d.flash.isFinite())
                if (!def.flashing) assertEquals("${def.name} changes no overall brightness", 0f, d.flash, 0f)
            }
        }
    }

    /** FX-14: the Style tab shows exactly twenty effects, none of them a renamed copy of an older one. */
    @Test fun styleTabHasTwentyNewEffects() {
        val style = EffectRegistry.inGroup(EffectGroup.STYLE)
        assertEquals(20, style.size)
        val older = EffectRegistry.ALL.filter { it.group != EffectGroup.STYLE }
        for (d in style) {
            assertTrue("${d.name} is new", older.none { it.name.equals(d.name, ignoreCase = true) || it.id == d.id })
            assertTrue("${d.name} has no flashing", !d.flashing)
        }
    }

    /** FX-15, FX-16: twenty body effects (twelve from the matte, eight from the pose), only in a video clip's Style tab: not in the library, its groups or its search. */
    @Test fun bodyEffectsAreOnlyInTheStyleTab() {
        val body = EffectRegistry.inGroup(EffectGroup.BODY)
        assertEquals(20, body.size)
        // FX-15: the first twelve read the person matte; FX-16: the last eight read the tracked pose.
        assertTrue(body.take(12).all { it.needsBody && !it.needsPose } && EffectRegistry.ALL.filter { it.needsBody } == body.take(12))
        assertTrue(body.drop(12).all { it.needsPose && !it.needsBody } && EffectRegistry.ALL.filter { it.needsPose } == body.drop(12))
        assertEquals(EffectGroup.entries - EffectGroup.BODY, EffectGroup.LIBRARY)
        assertEquals(83, EffectRegistry.LIBRARY.size)
        assertTrue(EffectRegistry.LIBRARY.none { it.needsBody || it.needsPose })
        assertTrue(EffectRegistry.search("glow").none { it.needsBody })
        assertTrue(EffectRegistry.search("neon outline").isEmpty())
        assertTrue(EffectRegistry.search("lightning hands").isEmpty())
    }

    @Test fun searchMatchesNamesIgnoringCaseAndSpaces() {
        assertEquals(listOf("Blur", "Lens Blur", "Zoom Blur", "Motion Blur", "Spin Blur"), EffectRegistry.search("blur").map { it.name })
        assertEquals(listOf("Light Leaks", "Light Sweep", "Rainbow Light", "Disco Lights", "Light Rays"), EffectRegistry.search("LIGHT").map { it.name })
        assertEquals(listOf("RGB Split"), EffectRegistry.search("rgbsp").map { it.name })
        assertEquals(83, EffectRegistry.search("  ").size)
        assertTrue(EffectRegistry.search("xyz").isEmpty())
    }
}
