package com.vedit.engine.render.transitions

import com.vedit.core.model.transition.TransitionRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** FX-08..FX-10, FX-13: the transition shader covers every kind, and compiles as GLSL ES 3.00. */
class TransitionShaderTest {
    @Test fun everyKindHasABranchInTheShader() {
        val last = TransitionRegistry.ALL.maxOf { it.shader }
        for (k in 0 until last) assertTrue("kind $k", TransitionGlsl.FRAGMENT.contains("uKind == $k"))
        // The last kind is the shader's final else.
        assertTrue(!TransitionGlsl.FRAGMENT.contains("uKind == $last"))
        assertEquals(30, TransitionRegistry.ALL.size)
    }

    @Test fun directionsMoveTheWayTheirNamesSay() {
        assertEquals(listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f), (0..3).map(TransitionGlsl::direction))
    }

    /** With the Khronos reference compiler when it is installed; the emulator tests compile it on a real GL ES driver. */
    @Test fun compilesAsGlslEs300() {
        val validator = listOf("/usr/bin/glslangValidator", "/usr/local/bin/glslangValidator").map(::File).firstOrNull { it.canExecute() }
        assumeTrue("glslangValidator not installed", validator != null)
        val dir = File(System.getProperty("java.io.tmpdir"), "vedit-tr-${System.nanoTime()}").apply { mkdirs() }
        val failures = ArrayList<String>()
        for ((name, src) in listOf("t.vert" to TransitionGlsl.VERTEX, "t.frag" to TransitionGlsl.FRAGMENT)) {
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
