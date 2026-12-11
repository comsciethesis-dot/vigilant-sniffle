package com.vedit.core.model.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportHistoryTest {
    private fun record(i: Int, project: String = "p") = ExportRecord(
        id = "r$i", projectId = project, projectName = "Trip", displayName = "Trip $i.mp4", summary = "1080×1920 · 30 fps · H.264",
        outcome = ExportOutcome.DONE, finishedAtMs = 1_000L * i, elapsedMs = 500, bytes = 1234, uri = "content://media/$i", inGallery = true,
    )

    @Test fun newestFirstAndCapped() {
        var h = ExportHistory()
        repeat(ExportHistory.MAX + 5) { h = h.add(record(it)) }
        assertEquals(ExportHistory.MAX, h.records.size)
        assertEquals("r${ExportHistory.MAX + 4}", h.records.first().id)
        assertEquals("r5", h.records.last().id)
    }

    @Test fun roundTripsAndFilters() {
        val h = ExportHistory().add(record(1)).add(record(2, "q")).add(
            record(3).copy(outcome = ExportOutcome.FAILED, uri = null, message = "No encoder"),
        )
        val back = ExportHistory.decode(h.encode()).getOrThrow()
        assertEquals(h, back)
        assertEquals(listOf("r3", "r1"), back.forProject("p").map { it.id })
        assertEquals(listOf("r3", "r2"), back.remove("r1").records.map { it.id })
    }

    @Test fun refusesNewerOrDamaged() {
        assertTrue(ExportHistory.decode("""{"version":99,"records":[]}""").isFailure)
        assertTrue(ExportHistory.decode("not json").isFailure)
    }
}
