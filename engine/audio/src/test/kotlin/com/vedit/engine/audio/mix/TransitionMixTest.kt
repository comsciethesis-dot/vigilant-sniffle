package com.vedit.engine.audio.mix

import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.transition.Transition
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** FX-09: a transition's sound crossfade, through the shared mixer (preview and export alike). */
class TransitionMixTest {
    /** Clip a shows source 2–6 s at 0–4 s, clip b source 2–6 s at 4–8 s, each with its linked sound. */
    private fun timeline(crossfade: Boolean): Timeline {
        val va = Clip("va", "A", ClipKind.VIDEO, 0, 4_000_000, 2_000_000, 10_000_000, linkId = "la")
        val vb = Clip("vb", "B", ClipKind.VIDEO, 4_000_000, 8_000_000, 2_000_000, 10_000_000, linkId = "lb")
        val sa = va.copy(id = "sa", kind = ClipKind.AUDIO)
        val sb = vb.copy(id = "sb", kind = ClipKind.AUDIO)
        val tr = Transition("va", "vb", "crossfade", 1_000_000, audioCrossfade = crossfade)
        return Timeline(tracks = listOf(
            Track("v", TrackKind.VIDEO, "Video", listOf(va, vb), transitions = listOf(tr)),
            Track("a", TrackKind.AUDIO, "Audio", listOf(sa, sb)),
        ))
    }

    private fun mix(t: Timeline, a: Float, b: Float): FloatArray =
        MixEngine(FakeOpener(mapOf("A" to Signals.constant(a, a), "B" to Signals.constant(b, b))), measure = true)
            .render(t, mapOf("A" to mediaItem("A"), "B" to mediaItem("B")), 3_000 * 48, 2 * 48_000)

    private fun at(out: FloatArray, us: Long) = out[((us - 3_000_000) * 48 / 1000).toInt() * 2]

    @Test fun theOutgoingSoundFallsAndTheIncomingRisesWithEqualPower() {
        val t = timeline(true)
        val a = mix(t, 1f, 0f)
        val b = mix(t, 0f, 1f)
        assertEquals(1f, at(a, 3_400_000), 1e-6f)
        assertEquals(0f, at(b, 3_400_000), 1e-6f)
        // Gains are interpolated every 64 frames (1.3 ms), so allow a little.
        for (us in listOf(3_600_000L, 4_000_000L, 4_300_000L)) {
            val p = (us - 3_500_000) / 1_000_000.0
            assertEquals("a at $us", cos(PI / 2 * p).toFloat(), at(a, us), 3e-3f)
            assertEquals("b at $us", sin(PI / 2 * p).toFloat(), at(b, us), 3e-3f)
        }
        // Past the transition: a is silent (it ran 0.5 s past its end), b is whole.
        assertEquals(0f, at(a, 4_600_000), 1e-6f)
        assertEquals(1f, at(b, 4_600_000), 1e-6f)
    }

    @Test fun withTheCrossfadeOffItIsAHardCut() {
        val t = timeline(false)
        val a = mix(t, 1f, 0f)
        assertEquals(1f, at(a, 3_990_000), 1e-6f)
        assertEquals(0f, at(a, 4_010_000), 1e-6f)
    }
}
