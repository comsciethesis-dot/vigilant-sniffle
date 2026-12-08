package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect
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
import kotlin.math.abs

/**
 * M3 Part C2 fix 2: every animatable property (position, scale, scale X/Y, rotation, opacity, crop) against every
 * input that changes it (gesture, ruler, typed value, slider, button, reset), table-driven. Each input is driven
 * through the same [VisualActions] call its control makes. On a clip with keyframes and the playhead a little
 * before a keyframe (as after a stopped fling), each change must land in that keyframe (no extra one), show at
 * the playhead afterwards, and be one undo step.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class KeyframeInputsTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var videoId: String

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        val song = clips().single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        videoId = clips().single { it.kind == ClipKind.VIDEO }.id
        assertTrue(vm.edit { t, f -> KeyframeEdits.add(t, f, videoId, 0) })
        assertTrue(vm.edit { t, f -> KeyframeEdits.setVisualAt(t, f, listOf(videoId), KF_US) { it.copy(scale = 0.5) } })
        vm.setPlayhead(KF_US - 12_000)
        vm.actions.select(videoId)
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun clips(): List<Clip> = timeline.allClips().map { it.second }.toList()
    private fun video(): Clip = checkNotNull(timeline.clip(videoId))
    private fun kf(): ClipVisual = video().keyframes.single { it.offsetUs == KF_US }.values.applyTo(video().visual)

    private enum class Property { X, Y, SCALE, SCALE_X, SCALE_Y, ROTATION, OPACITY, CROP }
    private enum class Input { GESTURE, RULER, TYPED, SLIDER, BUTTON, RESET }

    /** One row: [prepare] puts a non-default value in the keyframe first (for Reset); [act] is the input. */
    private class Row(
        val property: Property, val input: Input, val expected: Any,
        val prepare: (VisualActions) -> Unit = {}, val act: VisualActions.(String) -> Unit,
    )

    /** A gesture or slider: live looks while moving, one commit on release (PreviewGestures, LiveSlider). */
    private fun VisualActions.drag(id: String, change: (ClipVisual) -> ClipVisual) {
        val start = lookOf(id)!!
        preview(id, start.copy(x = start.x + 0.01)) // a first move
        preview(id, change(start))                  // where the finger lifts
        commitLive()
    }

    private val crop = CropRect(0.1, 0.05, 0.9, 0.85)

    private val rows = listOf(
        Row(Property.X, Input.GESTURE, 0.2, act = { id -> drag(id) { it.copy(x = 0.2) } }),
        Row(Property.Y, Input.GESTURE, -0.15, act = { id -> drag(id) { it.copy(y = -0.15) } }),
        Row(Property.SCALE, Input.GESTURE, 0.8, act = { id -> drag(id) { it.copy(scale = 0.8) } }),
        Row(Property.ROTATION, Input.GESTURE, 450.0, act = { id -> drag(id) { it.copy(rotation = 450.0) } }),
        Row(Property.CROP, Input.GESTURE, crop, act = { id -> drag(id) { it.copy(crop = crop) } }),
        Row(Property.X, Input.RULER, 0.3, act = { id -> previewLook(id) { it.copy(x = 0.3) }; commitLive() }),
        Row(Property.Y, Input.RULER, 0.1, act = { id -> previewLook(id) { it.copy(y = 0.1) }; commitLive() }),
        Row(Property.SCALE, Input.RULER, 1.7, act = { id -> previewLook(id) { it.copy(scale = 1.7) }; commitLive() }),
        Row(Property.ROTATION, Input.RULER, -725.0, act = { id -> previewLook(id) { it.copy(rotation = -725.0) }; commitLive() }),
        Row(Property.X, Input.TYPED, 0.25, act = { setTransform(x = 0.25) }),
        Row(Property.Y, Input.TYPED, -0.4, act = { setTransform(y = -0.4) }),
        Row(Property.SCALE, Input.TYPED, 1.2, act = { setTransform(scale = 1.2) }),
        Row(Property.SCALE_X, Input.TYPED, 1.4, act = { setTransform(scaleX = 1.4) }),
        Row(Property.SCALE_Y, Input.TYPED, 0.7, act = { setTransform(scaleY = 0.7) }),
        Row(Property.ROTATION, Input.TYPED, 2223.0, act = { setTransform(rotation = 2223.0) }),
        Row(Property.OPACITY, Input.SLIDER, 0.4, act = { id -> drag(id) { it.copy(opacity = 0.4) } }),
        Row(Property.ROTATION, Input.BUTTON, 90.0, act = { rotate90() }),
        Row(Property.CROP, Input.BUTTON, "square", act = { chooseCropAspect(CropAspect.S1_1) }),
        Row(Property.X, Input.RESET, 0.0, prepare = { it.setTransform(x = 0.3, y = 0.2) }, act = { resetAdvanced(TransformTab.POSITION) }),
        Row(Property.Y, Input.RESET, 0.0, prepare = { it.setTransform(x = 0.3, y = 0.2) }, act = { resetAdvanced(TransformTab.POSITION) }),
        Row(Property.SCALE, Input.RESET, 1.0, act = { resetAdvanced(TransformTab.ZOOM) }),
        Row(Property.ROTATION, Input.RESET, 0.0, prepare = { it.setTransform(rotation = 810.0) }, act = { resetAdvanced(TransformTab.ROTATE) }),
        Row(Property.SCALE_X, Input.RESET, 1.0, prepare = { it.setTransform(scaleX = 1.6) }, act = { setTransform(scaleX = 1.0, scaleY = 1.0) }),
        Row(Property.SCALE_Y, Input.RESET, 1.0, prepare = { it.setTransform(scaleY = 1.6) }, act = { setTransform(scaleX = 1.0, scaleY = 1.0) }),
        Row(Property.CROP, Input.RESET, CropRect.FULL, prepare = { it.chooseCropAspect(CropAspect.P9_16) }, act = { resetCrop() }),
    )

    private fun value(v: ClipVisual, p: Property): Any = when (p) {
        Property.X -> v.x; Property.Y -> v.y; Property.SCALE -> v.scale; Property.SCALE_X -> v.scaleX; Property.SCALE_Y -> v.scaleY
        Property.ROTATION -> v.rotation; Property.OPACITY -> v.opacity; Property.CROP -> v.crop
    }

    private fun matches(got: Any, expected: Any): Boolean = when {
        expected == "square" -> (got as CropRect).let { c -> abs(c.width * 1920 - c.height * 1080) < 2.0 && !c.isFull }
        expected is Double -> abs((got as Double) - expected) < 1e-9
        else -> got == expected
    }

    @Test fun everyPropertyAndInputLandsInTheKeyframeAtThePlayhead() {
        val base = timeline
        // Every animatable property is covered by at least one input, and every input by at least one property.
        assertEquals(Property.entries.toSet(), rows.map { it.property }.toSet())
        assertEquals(Input.entries.toSet(), rows.map { it.input }.toSet())
        val failures = mutableListOf<String>()
        for (row in rows) {
            val name = "${row.property} by ${row.input}"
            row.prepare(vm.visual); compose.waitForIdle()
            val before = timeline
            row.act(vm.visual, videoId); compose.waitForIdle()
            val got = value(kf(), row.property)
            when {
                video().keyframes.size != 2 -> failures += "$name: ${video().keyframes.size} keyframes (expected the change in the one at the playhead)"
                !matches(got, row.expected) -> failures += "$name: keyframe has $got, expected ${row.expected}"
                !matches(value(vm.visual.lookOf(videoId)!!, row.property), row.expected) -> failures += "$name: the editor shows ${value(vm.visual.lookOf(videoId)!!, row.property)} after the change"
                else -> {
                    vm.undo(); compose.waitForIdle()
                    if (timeline != before) failures += "$name: one undo didn't restore the timeline"
                }
            }
            while (timeline != base && session.history.value.canUndo) { vm.undo(); compose.waitForIdle() }
            assertEquals("back to the start after $name", base, timeline)
        }
        assertEquals(emptyList<String>(), failures)
    }

    private companion object {
        const val KF_US = 3_000_000L
    }
}
