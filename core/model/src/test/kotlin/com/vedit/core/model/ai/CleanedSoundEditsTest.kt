package com.vedit.core.model.ai

import com.vedit.core.model.timeline.CleanedSoundEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.add
import com.vedit.core.model.timeline.ok
import com.vedit.core.model.timeline.valid
import com.vedit.core.model.timeline.videoWithSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI-10: the cleaned sound sits under the clip, linked to it, and the original is muted but kept. */
class CleanedSoundEditsTest {
    @Test
    fun cleanedSoundReplacesTheOriginalWithoutDeletingIt() {
        val t = Timeline().add(videoWithSound("v", 10), 25)
        val sound = t.allClips().map { it.second }.single { it.kind == ClipKind.AUDIO }
        val trimmed = t.copy(tracks = t.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == sound.id) it.copy(volume = 0.8, fadeInUs = 200_000) else it }) })
        val r = CleanedSoundEdits.add(trimmed, sound.id, "clean", 10_000_000)
        val out = r.ok().valid()
        val all = out.allClips().map { it.second }
        val original = all.single { it.id == sound.id }
        val cleaned = all.single { it.mediaId == "clean" }
        assertEquals(0.0, original.volume, 0.0)
        assertEquals(0.8, cleaned.volume, 0.0)
        assertEquals(200_000L, cleaned.fadeInUs)
        assertEquals(original.startUs to original.endUs, cleaned.startUs to cleaned.endUs)
        assertEquals(0L, cleaned.sourceInUs)
        assertEquals(sound.linkId, cleaned.linkId)
        assertEquals(2, out.tracksOf(TrackKind.AUDIO).size)
        assertEquals(setOf(cleaned.id), (r as EditResult.Applied).selection)
        val video = all.single { it.kind == ClipKind.VIDEO }
        assertTrue(CleanedSoundEdits.add(trimmed, video.id, "clean", 1) is EditResult.Rejected)
    }
}
