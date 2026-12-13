package com.vedit.engine.render.gl

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** TXT-07 and TXT-13: the per-piece text effect shader has every effect and compiles as GLSL ES 3.00. */
class TextEffectShaderTest {
    @Test fun everyTxt13EffectHasItsUniform() {
        for (u in listOf("uWave", "uGlitch", "uSplitPixel", "uTint")) assertTrue(u, EffectShaders.FRAGMENT.contains("uniform") && EffectShaders.FRAGMENT.contains(u))
    }

    @Test fun effectsAreOffByDefault() {
        val fx = PieceEffects()
        assertTrue(fx.wave == 0f && fx.glitch == 0f && fx.split == 0f && fx.pixel == 0f && fx.tint == 0f)
    }

    /** With the Khronos reference compiler when it is installed; the emulator tests compile it on a real GL ES driver. */
    @Test fun compilesAsGlslEs300() {
        val validator = listOf("/usr/bin/glslangValidator", "/usr/local/bin/glslangValidator").map(::File).firstOrNull { it.canExecute() }
        assumeTrue("glslangValidator not installed", validator != null)
        val dir = File(System.getProperty("java.io.tmpdir"), "vedit-fx-${System.nanoTime()}").apply { mkdirs() }
        val failures = ArrayList<String>()
        for ((name, src) in listOf("e.vert" to EffectShaders.VERTEX, "e.frag" to EffectShaders.FRAGMENT)) {
            val f = File(dir, name).apply { writeText(src) }
            val proc = ProcessBuilder(validator!!.path, f.path).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(30, TimeUnit.SECONDS)
            if (proc.exitValue() != 0) failures += "$name:\n$out"
        }
        dir.deleteRecursively()
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
