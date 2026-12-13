package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-16: a moving video clip gets its tracked pose; nothing else changes, and other clips are refused. */
class PoseEditsTest {
    @Test fun onlyTheVideoClipGetsThePose() {
        val t = Timeline().add(videoWithSound(), 0)
        val v = t.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        val sound = t.allClips().first { it.second.kind == ClipKind.AUDIO }.second
        val after = PoseEdits.attach(t, v.id, PoseRef("file:///p/pose.vpose")).ok().valid()
        assertEquals(v.copy(pose = PoseRef("file:///p/pose.vpose")), after.clip(v.id))
        assertEquals(sound, after.clip(sound.id))
        assertTrue(PoseEdits.attach(t, sound.id, PoseRef("x")).refusal().startsWith("Arm and leg effects work on moving video clips"))
        assertTrue(PoseEdits.attach(t, "nope", PoseRef("x")).refusal().startsWith("That clip no longer exists"))
        assertNull(t.clip(v.id)!!.pose)
    }
}
