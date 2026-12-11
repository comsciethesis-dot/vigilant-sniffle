package com.vedit.core.project.preset

import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.transition.Transition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** FX-11: effect and transition presets survive a restart, get fresh names, and a damaged file is set aside. */
class FxPresetStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file() = File(tmp.root, FxPresetStore.FILE_NAME)

    @Test fun savedPresetsLoadBackInANewStore() {
        val s = FxPresetStore(file())
        assertEquals("Blur 1", s.addEffect("blur", mapOf("strength" to 80.0)))
        assertEquals("Blur 2", s.addEffect("blur", mapOf("strength" to 20.0)))
        val tr = Transition("c1", "c2", "wipe", 800_000, Easing.EASE_OUT, mapOf("direction" to 2.0, "softness" to 40.0), audioCrossfade = false)
        assertEquals("Wipe 1", s.addTransition(tr))
        val again = FxPresetStore(file()).load()
        assertEquals(listOf("Blur 1", "Blur 2"), again.effects.map { it.name })
        assertEquals(20.0, again.effects[1].values["strength"]!!, 0.0)
        val saved = again.transitions.single().transition
        assertEquals(tr.copy(fromClipId = "", toClipId = ""), saved)
        assertTrue(FxPresetStore(file()).deleteEffect("Blur 1"))
        assertEquals(listOf("Blur 2"), FxPresetStore(file()).load().effects.map { it.name })
        assertTrue(FxPresetStore(file()).deleteTransition("Wipe 1"))
        assertTrue(FxPresetStore(file()).load().transitions.isEmpty())
    }

    @Test fun unknownKindsAreKeptButNotUsable() {
        file().writeText("""{"effects":[{"name":"Hologram 1","effectId":"future_hologram","values":{}}],"transitions":[]}""")
        val s = FxPresetStore(file())
        assertFalse(s.load().effects.single().usable)
        s.addEffect("vhs", emptyMap())
        assertEquals(2, FxPresetStore(file()).load().effects.size)
    }

    @Test fun aDamagedFileIsSetAsideNotOverwritten() {
        file().writeText("{ not json")
        val s = FxPresetStore(file())
        assertTrue(s.load().effects.isEmpty())
        assertTrue(File(tmp.root, "${FxPresetStore.FILE_NAME}.bad").isFile)
        assertEquals("VHS 1", s.addEffect("vhs", emptyMap()))
    }
}
