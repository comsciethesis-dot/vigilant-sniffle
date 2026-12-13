package com.vedit.engine.render.effects

import com.vedit.core.model.effect.EffectRegistry
import com.vedit.engine.render.plan.EffectMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** FX-01: every effect of the registry has shader passes, and every shader compiles as GLSL ES 3.00. */
class EffectPassesTest {
    @Test fun everyRegistryEffectHasPassesAndNoneIsExtra() {
        assertEquals(emptyList<String>(), EffectPasses.missing())
        assertEquals(EffectRegistry.ALL.map { it.id }.toSet(), EffectPasses.ALL.keys)
        assertEquals(103, EffectPasses.ALL.size)
    }

    @Test fun everyFragmentPassDefinesTheEffectFunction() {
        for ((id, passes) in EffectPasses.ALL) {
            assertTrue("$id has no passes", passes.isNotEmpty())
            passes.filterIsInstance<FxPass.Frag>().forEach { assertTrue("$id: no effect()", it.body.contains("vec4 effect(vec2 c)")) }
        }
    }

    @Test fun particleEffectsAreTheFiveTheOwnerListed() {
        assertEquals(listOf("Dust", "Sparkle", "Confetti", "Snow", "Rain"), EffectRegistry.ALL.filter { it.particles != null }.map { it.name })
    }

    @Test fun effectMemoryIsAShareOfPhysicalRam() {
        val gb = 1024L * 1024 * 1024
        assertEquals("12 GB phone", EffectMemory.MAX_BYTES, EffectMemory.budgetBytes(12 * gb))
        assertEquals(EffectMemory.MIN_BYTES, EffectMemory.budgetBytes(2 * gb))
        assertEquals(256L * 1024 * 1024, EffectMemory.budgetBytes(4 * gb))
        // A 4K frame with three stacked effects needs at most four buffers besides the canvas: they fit.
        assertTrue(4 * EffectMemory.bytes(3840, 2160) <= EffectMemory.MIN_BYTES)
    }

    /**
     * Compiles every shader with the Khronos reference compiler when it is installed (glslangValidator); skipped
     * otherwise. The emulator tests compile them again on a real GL ES driver.
     */
    @Test fun everyShaderCompilesAsGlslEs300() {
        val validator = listOf("/usr/bin/glslangValidator", "/usr/local/bin/glslangValidator").map(::File).firstOrNull { it.canExecute() }
        assumeTrue("glslangValidator not installed", validator != null)
        val dir = File(System.getProperty("java.io.tmpdir"), "vedit-shaders-${System.nanoTime()}").apply { mkdirs() }
        val sources = LinkedHashMap<String, String>()
        sources["blur"] = EffectGlsl.BLUR
        sources["vertex"] = EffectGlsl.VERTEX
        sources["particles-vertex"] = ParticleDrawer.VERTEX
        sources["particles-fragment"] = ParticleDrawer.FRAGMENT
        sources["tile-scene"] = EffectTileScene.SCENE
        sources["tile-figure"] = EffectTileScene.FIGURE
        for ((id, passes) in EffectPasses.ALL) {
            passes.filterIsInstance<FxPass.Frag>().forEachIndexed { i, p -> sources["$id-$i"] = EffectGlsl.fragment(p.body) }
        }
        val failures = ArrayList<String>()
        for ((name, src) in sources) {
            val stage = if (name.contains("vertex")) "vert" else "frag"
            val f = File(dir, "$name.$stage").apply { writeText(src) }
            val proc = ProcessBuilder(validator!!.path, f.path).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(30, TimeUnit.SECONDS)
            if (proc.exitValue() != 0) failures += "$name:\n$out"
        }
        dir.deleteRecursively()
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
