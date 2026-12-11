package com.vedit.core.project.color

import com.vedit.core.model.color.LutFormatException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** COL-06: the LUT library keeps checked copies, once per file, and survives a lost index. */
class LutStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun cube(n: Int, warm: Double = 0.0) = buildString {
        append("LUT_3D_SIZE $n\n")
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) append("${minOf(1.0, r / (n - 1.0) + warm)} ${g / (n - 1.0)} ${b / (n - 1.0)}\n")
    }

    @Test fun importKeepsACopyOnceAndListsIt() {
        val dir = File(tmp.root, "luts")
        val store = LutStore(dir)
        val a = store.import("Warm.cube", cube(5, 0.1))
        assertEquals("Warm.cube", a.name)
        assertEquals(5, a.size)
        assertEquals(16, a.id.length)
        assertTrue(File(dir, "${a.id}.cube").isFile)
        assertEquals(a, store.import("Copy of warm.cube", cube(5, 0.1)))
        val b = store.import("Plain.cube", cube(3))
        assertEquals(listOf(a, b), store.entries.value)
        assertEquals(listOf(a, b), LutStore(dir).load())
    }

    @Test fun anUnusableFileIsRefusedAndNothingIsWritten() {
        val dir = File(tmp.root, "luts")
        val store = LutStore(dir)
        try { store.import("bad.cube", "LUT_1D_SIZE 2\n0 0 0\n1 1 1\n"); fail() } catch (e: LutFormatException) {
            assertTrue(LutStore.reasonOf(e).contains("1D"))
        }
        assertTrue(store.entries.value.isEmpty())
        assertTrue(!dir.exists() || dir.listFiles()!!.isEmpty())
    }

    @Test fun aLostIndexIsRebuiltFromTheFilesAndDeleteRemoves() {
        val dir = File(tmp.root, "luts")
        val a = LutStore(dir).import("A.cube", cube(2))
        File(dir, LutStore.INDEX).writeText("{not json")
        val again = LutStore(dir)
        assertNotNull(again.byId(a.id))
        assertTrue(again.delete(a.id))
        assertNull(again.byId(a.id))
        assertTrue(!File(dir, "${a.id}.cube").exists())
    }
}
