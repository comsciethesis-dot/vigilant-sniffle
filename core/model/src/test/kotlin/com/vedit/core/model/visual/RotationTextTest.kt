package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** M3 Part C2: the Rotate ruler's readout, CapCut-style, and what the owner may type. */
class RotationTextTest {
    @Test fun readoutShowsWholeTurnsAndTheAngleLeft() {
        assertEquals("63°", RotationText.readout(63.0))
        assertEquals("1x 0°", RotationText.readout(360.0))
        assertEquals("6x 63°", RotationText.readout(2223.0))
        assertEquals("-1x 90°", RotationText.readout(-450.0))
        assertEquals("0°", RotationText.readout(0.0))
        assertEquals("0°", RotationText.readout(-0.01))
        assertEquals("-63°", RotationText.readout(-63.0))
        assertEquals("2x 0°", RotationText.readout(720.0))
        assertEquals("45.5°", RotationText.readout(45.5))
        assertEquals("1x 0°", RotationText.readout(359.97)) // rounds to a tenth first, so never "360°"
    }

    @Test fun liveAngleOnThePreview() {
        assertEquals("450.0°", RotationText.live(450.0))
        assertEquals("-12.3°", RotationText.live(-12.34))
    }

    @Test fun typedValues() {
        assertEquals(2223.0, RotationText.parse("2223")!!, 0.0)
        assertEquals(-450.0, RotationText.parse(" -450° ")!!, 0.0)
        assertEquals(12.5, RotationText.parse("12,5")!!, 0.0)
        assertEquals(2223.0, RotationText.parse("6x 63")!!, 0.0)
        assertEquals(-450.0, RotationText.parse("-1x 90°")!!, 0.0)
        assertNull(RotationText.parse("abc"))
        assertNull(RotationText.parse("1x 400"))
        assertNull(RotationText.parse("Infinity"))
    }
}
