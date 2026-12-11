package com.vedit.engine.render.color

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** The colour shaders (COL-01..COL-06, VID-11) compile as GLSL ES 3.00 with the Khronos reference compiler, when installed. */
class ColorShaderTest {
    @Test fun colourShadersCompileAsGlslEs300() {
        val validator = listOf("/usr/bin/glslangValidator", "/usr/local/bin/glslangValidator").map(::File).firstOrNull { it.canExecute() }
        assumeTrue("glslangValidator not installed", validator != null)
        val dir = File(System.getProperty("java.io.tmpdir"), "vedit-colour-${System.nanoTime()}").apply { mkdirs() }
        val failures = ArrayList<String>()
        for ((name, src) in mapOf("grade.frag" to ColorGlsl.GRADE, "chroma.frag" to ColorGlsl.CHROMA, "vertex.vert" to ColorGlsl.VERTEX)) {
            val f = File(dir, name).apply { writeText(src) }
            val proc = ProcessBuilder(validator!!.path, f.path).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(30, TimeUnit.SECONDS)
            if (proc.exitValue() != 0) failures += "$name:\n$out"
        }
        dir.deleteRecursively()
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun theGradeShaderReadsEveryUniformTheRendererSets() {
        for (u in listOf("uSrc", "uCurves", "uLut", "uB[10]", "uHue[8]", "uSat[8]", "uLight[8]", "uLift", "uGain", "uGamma", "uUse", "uLutOn", "uLutMin", "uLutMax")) {
            assertTrue(u, ColorGlsl.GRADE.contains(u.substringBefore('[') ) )
        }
        for (u in listOf("uSrc", "uKey", "uK")) assertTrue(u, ColorGlsl.CHROMA.contains(u))
    }
}
