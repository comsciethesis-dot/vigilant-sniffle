package com.vedit.core.data

import com.vedit.core.model.AspectRatio
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.project.ProjectManifest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TL-23 at the session level: every timeline edit, track changes included, is undoable and autosaved. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectSessionEditTest {
    private val manifest = ProjectManifest(
        id = "p1", name = "P", createdAtMs = 1, modifiedAtMs = 1,
        settings = ProjectSettings.DEFAULT.copy(frameRate = FrameRate.FPS_25),
    )
    private val video = MediaSource("m1", MediaType.VIDEO, 4_000_000, hasAudio = true)

    @Test fun editsAreRecordedUndoneRedoneAndSaved() = runTest {
        val saved = mutableListOf<ProjectManifest>()
        val session = ProjectSession(manifest, null, backgroundScope, { 60_000 }) { m -> saved += m; m }
        val fm = session.frameMath

        val added = session.edit { ClipPlacement.addMedia(it, fm, video, 0) } as EditResult.Applied
        session.edit { TrackEdits.setLocked(it, it.tracks.first().id, true) }
        val refused = session.edit { ClipEdits.delete(it, added.selection!!) }
        assertTrue(refused is EditResult.Rejected)
        assertEquals(2, session.history.value.past.size) // the refusal changed nothing

        val locked = session.manifest.value.timeline
        assertTrue(locked.tracks.first().locked)
        assertTrue(session.undo())
        assertFalse(session.manifest.value.timeline.tracks.first().locked)
        assertTrue(session.undo())
        assertEquals(Timeline(), session.manifest.value.timeline)
        assertFalse(session.undo())
        assertTrue(session.redo())
        assertTrue(session.redo())
        assertEquals(locked, session.manifest.value.timeline)
        assertEquals(session.history.value.present.timeline, session.manifest.value.timeline)

        assertTrue(session.flush())
        assertEquals(locked, saved.last().timeline)
    }

    @Test fun frameRateChangeConformsAndStartsHistoryOver() = runTest {
        val session = ProjectSession(manifest, null, backgroundScope, { 60_000 }) { it }
        val fm = session.frameMath
        session.edit { ClipPlacement.addMedia(it, fm, video, 1_000_000) }
        session.edit { TrackEdits.add(it, TrackKind.VIDEO) }
        val r = session.changeSettings(manifest.settings.copy(frameRate = FrameRate.FPS_29_97))
        assertTrue(r is EditResult.Applied)
        assertEquals(FrameRate.FPS_29_97, session.manifest.value.settings.frameRate)
        assertFalse(session.history.value.canUndo)
        val clip = session.manifest.value.timeline.tracks.flatMap { it.clips }.first()
        assertTrue(session.frameMath.isBoundary(clip.startUs) && session.frameMath.isBoundary(clip.endUs))
        // A resolution change keeps the history.
        session.edit { TrackEdits.add(it, TrackKind.AUDIO) }
        session.changeSettings(ProjectSettings.of(manifest.settings.aspectRatio, 720, FrameRate.FPS_29_97))
        assertTrue(session.history.value.canUndo)
    }

    /** PRJ-01 / UI-05: an Original project takes a portrait phone video's shape; the tool's change undoes. */
    @Test fun originalTakesTheFirstPictureAndTheAspectToolIsUndoable() = runTest {
        val phone = MediaItem(
            "m1", "content://x/1", "phone.mp4", MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = 4_000_000, width = 1920, height = 1080, rotationDegrees = 90, sizeBytes = 1),
            Fingerprint(1, 4_000_000, "a", "b"), 0,
        )
        val start = manifest.copy(settings = manifest.settings.copy(originalAspect = true), media = listOf(phone))
        val session = ProjectSession(start, null, backgroundScope, { 60_000 }) { it }
        val fm = session.frameMath
        session.edit { ClipPlacement.addMedia(it, fm, video, 0) }
        assertEquals(Resolution(1080, 1920), session.manifest.value.settings.resolution)

        session.changeCanvas(AspectRatio.SQUARE_1_1)
        assertEquals(Resolution(1080, 1080), session.manifest.value.settings.resolution)
        assertFalse(session.manifest.value.settings.originalAspect)
        assertTrue(session.undo())
        assertEquals(Resolution(1080, 1920), session.manifest.value.settings.resolution)
        assertTrue(session.undo()) // the clip and the Original shape go together
        assertEquals(Resolution(1920, 1080), session.manifest.value.settings.resolution)
        assertTrue(session.manifest.value.timeline.isEmpty)
    }
}
