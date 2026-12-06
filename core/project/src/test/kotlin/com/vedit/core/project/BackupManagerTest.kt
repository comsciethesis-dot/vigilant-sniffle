package com.vedit.core.project

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {
    private val env = TestEnv()
    private val store = env.store()
    private val backups = env.backups(store)

    @Test fun rotationKeepsExactlyConfiguredCount() {
        val p = store.create("P", sampleSettings)
        for (keep in listOf(5, 3, 1, 4)) {
            repeat(8) { i ->
                env.now += 1000
                store.rename(p.id, "Version $keep-$i")
                assertNotNull(backups.backupNow(p.id, keep))
            }
            assertEquals(keep, backups.list(p.id).size)
            assertEquals(keep, store.backupsDir(p.id).list()!!.size)
            // Newest is kept.
            assertEquals("Version $keep-7", backups.list(p.id).first().projectName)
        }
    }

    @Test fun restoreReproducesManifestExactly() {
        val p = store.create("Original", sampleSettings)
        store.addMedia(p.id, sampleMedia(1), sampleMedia(2), sampleMedia(3))
        val snapshot = store.readManifestBytes(p.id)
        val name = backups.backupNow(p.id, keep = 3)!!

        env.now += 5000
        store.save(store.loadOrThrow(p.id).copy(name = "Changed", media = emptyList()))
        val restored = backups.restore(p.id, name, keep = 3)

        assertArrayEquals(snapshot, store.readManifestBytes(p.id))
        assertEquals("Original", restored.name)
        assertEquals(3, restored.media.size)
        // The pre-restore state was itself backed up, and the count is still bounded.
        assertTrue(backups.list(p.id).any { it.projectName == "Changed" })
        assertTrue(backups.list(p.id).size <= 3)
    }

    @Test fun restoreWorksEvenWhenRotationWouldDropTheBackup() {
        val p = store.create("Only", sampleSettings)
        val snapshot = store.readManifestBytes(p.id)
        val name = backups.backupNow(p.id, keep = 1)!!
        env.now += 1000
        store.rename(p.id, "Later")
        backups.restore(p.id, name, keep = 1)
        assertArrayEquals(snapshot, store.readManifestBytes(p.id))
        assertEquals(1, backups.list(p.id).size)
    }

    @Test fun identicalContentIsNotBackedUpTwice() {
        val p = store.create("P", sampleSettings)
        assertNotNull(backups.backupNow(p.id, 5))
        env.now += 1000
        assertNull(backups.backupNow(p.id, 5))
        assertEquals(1, backups.list(p.id).size)
    }

    @Test fun backupIfDueRespectsInterval() {
        val p = store.create("P", sampleSettings)
        assertNotNull(backups.backupIfDue(p.id, 5, minIntervalMs = 60_000))
        env.now += 10_000
        store.rename(p.id, "A")
        assertNull(backups.backupIfDue(p.id, 5, minIntervalMs = 60_000))
        env.now += 60_000
        assertNotNull(backups.backupIfDue(p.id, 5, minIntervalMs = 60_000))
        assertEquals(2, backups.list(p.id).size)
    }

    @Test fun damagedBackupIsListedAsInvalid() {
        val p = store.create("P", sampleSettings)
        val name = backups.backupNow(p.id, 5)!!
        java.io.File(store.backupsDir(p.id), name).writeText("{")
        val info = backups.list(p.id).single()
        assertEquals(false, info.isValid)
        assertNotNull(info.errorMessage)
    }
}
