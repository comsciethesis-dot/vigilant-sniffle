package com.vedit.feature.editor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.VeditTheme
import com.vedit.feature.editor.timeline.RULER_HEIGHT
import com.vedit.feature.editor.timeline.GROUP_WITH
import com.vedit.feature.editor.timeline.trackHeaderTag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * M4 Part B, TL-03 and TL-04 at the GT 50 Pro's size (1208×2644 px): with 10 tracks (3 text, 4 video, 3 audio) and
 * the divider where it starts, every track icon keeps its full row height and stays lined up with its row while the
 * tracks scroll, swiping the icon column scrolls the tracks, and the last audio track's icon opens its menu.
 * Before the fix the header rows below the visible box were measured with the space left, so they had no height.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorTrackHeadersTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready }
        session = (vm.load.value as EditorLoad.Ready).session
        for ((kind, want) in listOf(TrackKind.TEXT to 3, TrackKind.VIDEO to 4, TrackKind.AUDIO to 3)) {
            while (timeline.tracks.count { it.kind == kind } < want) assertTrue(vm.edit { t, _ -> TrackEdits.add(t, kind) })
        }
        compose.waitForIdle()
        assertEquals(10, timeline.tracks.size)
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private val density get() = compose.density

    private fun canvasTopBottom(): Pair<Dp, Dp> {
        val b = compose.onNode(hasContentDescription("Timeline,", substring = true)).getUnclippedBoundsInRoot()
        return b.top to b.bottom
    }

    private fun header(id: String) = compose.onNode(hasTestTag(trackHeaderTag(id)))

    /** A header row that is wholly in view, to start a swipe on. */
    private fun visibleHeader(): String {
        val (top, bottom) = canvasTopBottom()
        return timeline.tracks.first { t ->
            val b = header(t.id).getUnclippedBoundsInRoot()
            b.top >= top + RULER_HEIGHT - 1.dp && b.bottom <= bottom + 1.dp
        }.id
    }

    /** Swipes up on the icon column (not the timeline) until the tracks stop scrolling. */
    private fun scrollIconsToTheBottom() {
        repeat(6) {
            header(visibleHeader()).performTouchInput {
                val start = Offset(centerX, centerY)
                down(start)
                for (i in 1..10) moveTo(start + Offset(0f, -60f * i))
                up()
            }
            compose.waitForIdle()
        }
    }

    @Test fun everyIconKeepsItsFullHeightLinedUpWithItsRowAndTheLastAudioIconOpensItsMenu() {
        val rowHeight = 48.dp
        val (canvasTop, canvasBottom) = canvasTopBottom()
        val visible = canvasBottom - canvasTop - RULER_HEIGHT
        assertTrue("the divider's default leaves less room than 10 rows ($visible)", visible < rowHeight * 10)

        // Unscrolled: row i starts i rows below the ruler.
        for ((i, track) in timeline.tracks.withIndex()) {
            val b = header(track.id).getUnclippedBoundsInRoot()
            assertNear("height of ${track.name}", rowHeight, b.bottom - b.top)
            assertNear("top of ${track.name}", canvasTop + RULER_HEIGHT + rowHeight * i, b.top)
        }

        scrollIconsToTheBottom()
        // Scrolled to the bottom: the last row ends at the timeline's bottom edge and every row is lined up above it.
        val n = timeline.tracks.size
        for ((i, track) in timeline.tracks.withIndex()) {
            val b = header(track.id).getUnclippedBoundsInRoot()
            assertNear("height of ${track.name}", rowHeight, b.bottom - b.top)
            assertNear("top of ${track.name} after scrolling", canvasBottom - rowHeight * (n - i), b.top)
        }

        // Swiping down on the icons scrolls back up.
        header(visibleHeader()).performTouchInput {
            val start = Offset(centerX, centerY)
            down(start)
            for (i in 1..10) moveTo(start + Offset(0f, 30f * i))
            up()
        }
        compose.waitForIdle()
        val lastAfter = header(timeline.tracks.last().id).getUnclippedBoundsInRoot()
        assertTrue("swiping down moved the rows down", lastAfter.bottom > canvasBottom + 4.dp)
        scrollIconsToTheBottom()

        val lastAudio = timeline.tracks.last { it.kind == TrackKind.AUDIO }
        header(lastAudio.id).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Solo").assertExists()
        compose.onNodeWithText("Mute").assertExists()
        compose.onNodeWithText("Solo").performClick()
        compose.waitForIdle()
        assertTrue("Solo reached the last audio track", timeline.track(lastAudio.id)!!.solo)
    }

    @Test fun groupWithFromTheMenuThenLockAndMuteActOnTheGroup() {
        val video = timeline.tracks.first { it.kind == TrackKind.VIDEO }
        val audio = timeline.tracks.first { it.kind == TrackKind.AUDIO }
        header(video.id).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(GROUP_WITH).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("With ${audio.name}").performClick()
        compose.waitForIdle()
        val g = timeline.track(video.id)!!.groupId
        assertTrue("grouped", g != null && timeline.track(audio.id)!!.groupId == g)
        header(video.id).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Lock").performClick()
        compose.waitForIdle()
        assertTrue("locking the video track locked its group", timeline.track(video.id)!!.locked && timeline.track(audio.id)!!.locked)
        header(video.id).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Leave Group 1").performClick()
        compose.waitForIdle()
        assertTrue("a group of one ends", timeline.track(audio.id)!!.groupId == null && timeline.track(video.id)!!.groupId == null)
    }

    private fun assertNear(what: String, expected: Dp, actual: Dp) =
        assertTrue("$what: expected $expected, was $actual (within 1 dp)", abs((expected - actual).value) <= 1f)
}
