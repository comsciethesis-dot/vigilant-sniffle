package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.ui.VeditTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Long-press drag-and-drop on the timeline's clips (owner request, M3 Part C) at the GT 50 Pro's size
 * (1208×2644 px). Tracks, top to bottom: "Video 3" (photo P, 4–9 s), "Video 2" (photo Q, 2–7 s), the main
 * track "Video 1" (video 0–8 s, photo 10–15 s), "Audio 1" (the video's sound), then the empty song track.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorDragDropTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var videoId: String
    private lateinit var soundId: String
    private lateinit var pId: String
    private lateinit var qId: String
    private lateinit var start: Timeline

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        val song = clips().single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        val photo = MediaSource("p1", MediaType.IMAGE, null, false)
        assertTrue(vm.edit { t, fm -> ClipPlacement.addOverlay(t, fm, photo, 2_000_000, 5_000_000) })
        assertTrue(vm.edit { t, fm -> ClipPlacement.addOverlay(t, fm, photo, 4_000_000, 5_000_000) })
        videoId = clips().single { it.kind == ClipKind.VIDEO }.id
        soundId = timeline.withLinked(listOf(videoId)).single { it != videoId }
        qId = timeline.tracks[1].clips.single().id
        pId = timeline.tracks[0].clips.single().id
        assertEquals(2_000_000L, timeline.clip(qId)!!.startUs)
        assertEquals(4_000_000L, timeline.clip(pId)!!.startUs)
        assertEquals(DropEdits.mainTrack(timeline), timeline.tracks[2])
        vm.setZoom(10.0)
        vm.setPlayhead(2_000_000)
        vm.updateView { it.copy(snapping = false) }
        vm.actions.clearSelection()
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
        start = timeline
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun clips(): List<Clip> = timeline.allClips().map { it.second }.toList()
    private val canvas get() = compose.onNode(hasContentDescription("Timeline,", substring = true))
    private val d get() = compose.density.density

    private fun x(us: Long): Float {
        val width = canvas.fetchSemanticsNode().size.width.toFloat()
        return width / 2 + ((us - vm.view.value.playheadUs) / 1e6 * vm.view.value.dpPerSecond * d).toFloat()
    }

    /** Screen y at [fraction] down track row [index] (ruler 24 dp, rows 48 dp). */
    private fun y(index: Int, fraction: Float = 0.5f): Float = (24 + 48 * (index + fraction)) * d

    /** Long-press at [from], drag to [to] in small steps, release. */
    private fun liftAndDrop(from: Offset, to: Offset, via: Offset? = null) {
        canvas.performTouchInput {
            down(from)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            var at = from
            for (target in listOfNotNull(via, to)) {
                val begin = at
                for (i in 1..12) moveTo(begin + (target - begin) * (i / 12f))
                at = target
            }
            up()
        }
        compose.waitForIdle()
    }

    private fun spans(trackIndex: Int) = timeline.tracks[trackIndex].clips.map { it.startUs to it.endUs }

    @Test fun droppingIntoAGapMakesANewLayerThereAndOneUndoReverses() {
        // The main video, lifted and dropped in the top quarter of "Video 2": the gap between the overlays.
        liftAndDrop(Offset(x(1_000_000), y(2)), Offset(x(1_000_000), y(1, 0.15f)))
        val layers = timeline.tracks.filter { it.kind.isVisual }
        assertEquals(4, layers.size)
        assertEquals(listOf(videoId), layers[1].clips.map { it.id })
        assertEquals(listOf(start.tracks[0].id, start.tracks[1].id, start.tracks[2].id), listOf(layers[0], layers[2], layers[3]).map { it.id })
        val name = layers[1].name
        val state = compose.onNodeWithContentDescription("$name options").fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertEquals("layer 2 of 4", state)
        // The sound stays linked, on its track, in step with the video.
        assertEquals(timeline.clip(videoId)!!.startUs, timeline.clip(soundId)!!.startUs)
        assertEquals(timeline.clip(videoId)!!.linkId, timeline.clip(soundId)!!.linkId)
        vm.undo(); compose.waitForIdle()
        assertEquals(start, timeline)
    }

    @Test fun droppingOntoARowWithSpaceMovesTheClipThere() {
        // P (top layer, 4–9 s) dragged down onto "Video 2" and 6 s later, where Video 2 is free.
        liftAndDrop(Offset(x(5_000_000), y(0)), Offset(x(11_000_000), y(1)))
        val p = timeline.clip(pId)!!
        assertEquals(start.tracks[1].id, timeline.trackOf(pId)!!.id)
        assertTrue("start ${p.startUs}", kotlin.math.abs(p.startUs - 10_000_000) <= 34_000)
        assertEquals(listOf(qId, pId), timeline.tracks.first { it.id == start.tracks[1].id }.clips.map { it.id })
        vm.undo(); compose.waitForIdle()
        assertEquals(start, timeline)
    }

    @Test fun theMainTrackIsMagneticNoOverlapsNoHolesAndTheSoundFollows() {
        // The video (0–8 s) dragged right past the photo's middle (12.5 s): photo first, then the video.
        liftAndDrop(Offset(x(1_000_000), y(2)), Offset(x(10_500_000), y(2)))
        val main = timeline.tracks[2]
        assertEquals(listOf(start.tracks[2].clips[1].id, videoId), main.clips.map { it.id })
        assertEquals(listOf(0L to 5_000_000L, 5_000_000L to 13_000_000L), spans(2))
        assertEquals(5_000_000L, timeline.clip(soundId)!!.startUs)
        assertEquals(13_000_000L, timeline.clip(soundId)!!.endUs)
        assertEquals("the overlays don't move", start.tracks.take(2), timeline.tracks.take(2))
        vm.undo(); compose.waitForIdle()
        assertEquals("one undo step", start, timeline)
    }

    @Test fun droppingBackOnTheOriginalSpotCancels() {
        val from = Offset(x(5_000_000), y(0))
        liftAndDrop(from, from, via = from + Offset(60 * d, 48 * d))
        assertEquals(start, timeline)
        // No undo step was added: one undo removes the overlay added last in setUp.
        vm.undo(); compose.waitForIdle()
        assertEquals(null, timeline.clip(pId))
    }
}
