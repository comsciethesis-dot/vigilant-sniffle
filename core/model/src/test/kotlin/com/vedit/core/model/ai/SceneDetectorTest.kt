package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class SceneDetectorTest {
    private val rnd = Random(4)

    /** A frame of a scene whose picture sits around luma [level] and chroma [tint], with [noise] grain and a [shift]. */
    private fun frame(level: Int, tint: Int, noise: Int = 12, shift: Int = 0): FloatArray =
        SceneDetector.histogram(64, 36, 2,
            { x, y -> (level + ((x + y + shift) % 40) - 20 + rnd.nextInt(-noise, noise + 1)).coerceIn(0, 255) },
            { _, _ -> (tint + rnd.nextInt(-6, 7)).coerceIn(0, 255) },
            { _, _ -> (255 - tint + rnd.nextInt(-6, 7)).coerceIn(0, 255) })

    private fun us(frame: Int) = frame * 1_000_000L / 30

    @Test fun findsHardCutsNotMotionOrFlashes() {
        val d = SceneDetector()
        var f = 0
        // Scene 1: a panning picture (the pattern moves every frame).
        repeat(60) { d.push(us(f), frame(70, 110, shift = f * 3)); f++ }
        // Cut to scene 2 at frame 60.
        repeat(45) { d.push(us(f), frame(170, 160)); f++ }
        // A camera flash at frame 80 inside scene 2 already passed; add one here at 105, then scene 2 goes on.
        d.push(us(f), frame(250, 128)); f++
        repeat(30) { d.push(us(f), frame(170, 160)); f++ }
        // Cut to scene 3 at frame 136.
        repeat(40) { d.push(us(f), frame(40, 90)); f++ }
        assertEquals(listOf(us(60), us(136)), d.cuts())
    }

    @Test fun cutsCloserThanHalfASecondKeepTheStronger() {
        val d = SceneDetector()
        var f = 0
        repeat(30) { d.push(us(f), frame(60, 100)); f++ }
        repeat(5) { d.push(us(f), frame(120, 128)); f++ } // a 5-frame shot
        repeat(30) { d.push(us(f), frame(230, 200)); f++ }
        assertEquals(1, d.cuts().size)
    }

    @Test fun aSteadySceneHasNoCuts() {
        val d = SceneDetector()
        repeat(200) { d.push(us(it), frame(128, 128, noise = 30)) }
        assertEquals(emptyList<Long>(), d.cuts())
    }
}
