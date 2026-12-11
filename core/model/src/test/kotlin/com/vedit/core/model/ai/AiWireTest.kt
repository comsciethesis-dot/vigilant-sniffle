package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** AI-02: jobs and events survive the trip between the app and the AI engine's process. */
class AiWireTest {
    @Test
    fun jobsAndEventsRoundTrip() {
        val jobs = listOf(
            AiJob.ImportModel("1", listOf(AiSource("content://x/1", "a.tar.bz2", 10)), ModelPrecision.ACCURATE, 4),
            AiJob.TestLoad("2", "m", 2), AiJob.Verify("3", "m"), AiJob.Rename("4", "m", "Name"), AiJob.Remove("5", "m"),
        )
        jobs.forEach { assertEquals(it, AiWire.decodeJob(AiWire.encode(it))) }
        val events = listOf(
            AiEvent.Started("1"), AiEvent.Progress("1", null, "x"), AiEvent.Progress("1", 0.5f, "y"),
            AiEvent.Finished("1", "done", "m", "/r.json"), AiEvent.Failed("1", "why"), AiEvent.Cancelled("1"),
        )
        events.forEach { assertEquals(it, AiWire.decodeEvent(AiWire.encode(it))) }
    }
}
