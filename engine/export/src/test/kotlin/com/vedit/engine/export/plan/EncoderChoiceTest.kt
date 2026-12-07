package com.vedit.engine.export.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** EXP-01 / DEV-04: hardware first, software only if it truly supports the frame, otherwise a clear refusal. */
class EncoderChoiceTest {
    private val hw = EncoderCandidate("c2.mtk.avc.encoder", true, 3840, 3840, sizeSupported = true, rateSupported = true)
    private val swSmall = EncoderCandidate("c2.android.avc.encoder", false, 1808, 1808, sizeSupported = false, rateSupported = false)

    @Test fun hardwareIsPreferred() {
        assertEquals(EncoderDecision.Use("c2.mtk.avc.encoder", true), EncoderChoice.choose(listOf(swSmall.copy(sizeSupported = true, rateSupported = true), hw), 1920, 1080, "30"))
    }

    @Test fun softwareOnlyWhenItSupportsTheFrame() {
        val sw = swSmall.copy(sizeSupported = true, rateSupported = true)
        assertEquals(EncoderDecision.Use("c2.android.avc.encoder", false), EncoderChoice.choose(listOf(sw), 1280, 720, "30"))
    }

    @Test fun refusalNamesEachEncoderAndItsLimit() {
        val r = EncoderChoice.choose(listOf(swSmall), 1920, 1080, "30") as EncoderDecision.Refuse
        assertTrue(r.reason, r.reason.contains("c2.android.avc.encoder (software) supports up to 1808×1808, not 1920×1080"))
        val rate = EncoderChoice.choose(listOf(hw.copy(rateSupported = false)), 3840, 2160, "120") as EncoderDecision.Refuse
        assertTrue(rate.reason, rate.reason.contains("can't encode 3840×2160 at 120 fps"))
        assertTrue((EncoderChoice.choose(emptyList(), 1, 1, "30") as EncoderDecision.Refuse).reason.contains("no H.264 encoder"))
    }
}
