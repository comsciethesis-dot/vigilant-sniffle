package com.vedit.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** EXP-04, M3 Part B2: the default export name carries the date once, never twice. */
class ExportFileNameTest {
    private val now = LocalDateTime.of(2026, 12, 8, 21, 29)

    @Test fun anAutoNamedProjectKeepsItsOwnDateOnly() {
        assertEquals("Project 2026-12-08 21.29", ExportController.defaultBaseName("Project 2026-12-08 21.29", now))
        assertEquals("Project 2026-12-08 21.29.mp4", ExportController.defaultFileName("Project 2026-12-08 21.29", now))
        // An older project exported on a later day still keeps its own date, not today's as well.
        assertEquals("Project 2026-11-30 09.05.mp4", ExportController.defaultFileName("Project 2026-11-30 09.05", now))
    }

    @Test fun aNameWithoutADateGetsTheDateAndTime() {
        assertEquals("Beach trip 2026-12-08 21.29", ExportController.defaultBaseName("Beach trip", now))
        assertEquals("VEDIT export 2026-12-08 21.29", ExportController.defaultBaseName("  ", now))
        // Numbers that are not dates don't count.
        assertEquals("Take 12 2026-12-08 21.29", ExportController.defaultBaseName("Take 12", now))
        assertEquals("Clip 123456789 2026-12-08 21.29", ExportController.defaultBaseName("Clip 123456789", now))
    }

    @Test fun otherDateFormatsAreRecognised() {
        for (name in listOf("Trip 2026.12.08", "Trip 2026_12_08", "Trip 08-12-2026", "Trip 8/12/2026", "Trip 20261208", "2026-1-5 party")) {
            assertTrue(name, ExportController.containsDate(name))
            assertFalse(name, ExportController.defaultBaseName(name, now).endsWith("21.29"))
        }
        for (name in listOf("Trip", "Room 101", "Vlog 2026", "1080p 60fps", "Take 3-4")) assertFalse(name, ExportController.containsDate(name))
    }
}
