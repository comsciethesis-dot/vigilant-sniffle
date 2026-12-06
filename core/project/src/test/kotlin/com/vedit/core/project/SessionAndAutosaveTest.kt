package com.vedit.core.project

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SessionMarkersTest {
    private val env = TestEnv()

    @Test fun markerSurvivingRestartIsReportedOnce() {
        val markers = SessionMarkers(env.root)
        markers.markOpen("p1")
        markers.markOpen("p2")
        markers.markClosed("p2")
        val next = SessionMarkers(env.root)
        assertEquals(listOf("p1"), next.takeUncleanProjects())
        assertTrue(next.takeUncleanProjects().isEmpty())
    }

    @Test fun newestValidSavePrefersManifestThenBackups() {
        val store = env.store()
        val backups = env.backups(store)
        val p = store.create("Saved", sampleSettings)
        backups.backupNow(p.id, 3)
        assertNull(store.newestValidSave(p.id)!!.backupFileName)
        store.manifestFile(p.id).writeText("{broken")
        val save = store.newestValidSave(p.id)!!
        assertEquals("Saved", save.manifest.name)
        assertTrue(save.backupFileName!!.startsWith("backup-"))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AutosaveControllerTest {
    private fun TestScope.controller(saves: MutableList<Long>, fail: () -> Boolean = { false }) =
        AutosaveController(backgroundScope, debounceMs = 1_000, intervalMs = { 30_000 }, clock = { currentTime }) {
            if (fail()) throw IOException("disk full")
            saves += currentTime
        }

    @Test fun debouncesBurstsOfEdits() = runTest {
        val saves = mutableListOf<Long>()
        val c = controller(saves)
        repeat(5) { c.markDirty(); advanceTimeBy(500) }
        assertTrue(saves.isEmpty())
        advanceTimeBy(600)
        assertEquals(1, saves.size)
        assertTrue(c.state.value is AutosaveState.Saved)
    }

    @Test fun intervalSavesOnlyWhenDirty() = runTest {
        val saves = mutableListOf<Long>()
        val c = AutosaveController(backgroundScope, debounceMs = 100_000, intervalMs = { 30_000 }, clock = { currentTime }) {
            saves += currentTime
        }
        c.start()
        advanceTimeBy(61_000)
        assertTrue(saves.isEmpty())
        c.markDirty()
        advanceTimeBy(30_000)
        assertEquals(1, saves.size)
    }

    @Test fun flushSavesImmediately() = runTest {
        val saves = mutableListOf<Long>()
        val c = controller(saves)
        c.markDirty()
        assertTrue(c.flush())
        assertEquals(1, saves.size)
        assertTrue(c.flush())
        assertEquals(1, saves.size)
    }

    @Test fun failureIsReportedAndRetried() = runTest {
        val saves = mutableListOf<Long>()
        var failing = true
        val c = controller(saves) { failing }
        c.markDirty()
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(AutosaveState.Failed("disk full"), c.state.value)
        assertTrue(c.hasUnsavedChanges)
        failing = false
        assertTrue(c.flush())
        assertEquals(1, saves.size)
    }
}
