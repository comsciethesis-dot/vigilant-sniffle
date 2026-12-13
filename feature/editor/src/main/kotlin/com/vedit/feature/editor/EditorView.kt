package com.vedit.feature.editor

import com.vedit.core.data.ProjectSession
import com.vedit.feature.editor.timeline.Zoom

/** A message shown over the timeline: a refusal or failure ([error]), or a confirmation. */
data class EditorMessage(val text: String, val error: Boolean)

sealed interface EditorLoad {
    data object Loading : EditorLoad
    data object NoProject : EditorLoad
    data class Failed(val message: String) : EditorLoad
    data class Ready(val session: ProjectSession) : EditorLoad
}

/** Where the owner is looking and what is selected. Not part of the project file. */
data class EditorView(
    val playheadUs: Long = 0,
    val dpPerSecond: Double = Zoom.DEFAULT_DP_PER_SECOND,
    /** Explicitly selected clips; linked clips follow them in every edit (TL-25). */
    val selection: Set<String> = emptySet(),
    val selectedMarkerId: String? = null,
    val snapping: Boolean = true,
    val ripple: Boolean = false,
    /** Playback starts again from the in point (or the start) when it reaches the end (PRV-04). */
    val loop: Boolean = false,
    /** The bottom toolbar's level when nothing is selected (UI-05). */
    val toolLevel: ToolLevel = ToolLevel.MAIN,
    /** The last playhead move was a frame step, so the time display shows frames. */
    val stepping: Boolean = false,
    /** The open sub-level of the clip tools (Transform, Crop…), or null for the clip tools themselves. */
    val clipLevel: ClipLevel? = null,
    /** The crop shape chosen in the Crop level (Free or a ratio); drags keep it (VID-03). */
    val cropAspect: CropAspect = CropAspect.FREE,
    /** Safe-area guides over the preview (PRV-06). */
    val safeArea: Boolean = false,
    /** The text sheet's open tab, and the Styles tab's open sub-tab (M3 Part B2). */
    val textTab: TextTab = TextTab.STYLES,
    val styleTab: StyleTab = StyleTab.TEXT,
    /** The text sheet was opened to type: its field takes the focus and the keyboard comes up. */
    val textKeyboard: Boolean = false,
    /** The keyframe diamond tapped on the timeline (KF-06): the toolbar shows its easing and tools. */
    val selectedKeyframe: KeyframeRef? = null,
    /**
     * The property of [selectedKeyframe] its tools work on (KF-11): easing, curve and Delete for that property only; null
     * for every property the keyframe keys.
     */
    val keyframeChannel: com.vedit.core.model.keyframe.KeyChannel? = null,
    /** The curve editor (KF-07) is open in place of the toolbar for [selectedKeyframe]. */
    val curveEditor: Boolean = false,
    /** Transform › Advanced is open on this tab (M3 Part C2), in place of the toolbar; null when closed. */
    val transformTab: TransformTab? = null,
    /** The Volume or Fade panel (AUD-03) is open in place of the toolbar for the selected clips' sound; null when closed. */
    val soundPanel: SoundPanel? = null,
    /** The effect tiles, Adjust or Apply to (FX-01, FX-02) are open; null when closed. */
    val effectPanel: EffectPanel? = null,
    /** The colour panel's open tab (COL-01..COL-07), kept while the panel is closed. */
    val colorTab: ColorTab = ColorTab.ADJUST,
    /** The Transitions panel (FX-08) is open for the cut after this clip; null when closed. */
    val transitionFrom: String? = null,
)

/** One keyframe: its clip and its offset from the clip's start. */
data class KeyframeRef(val clipId: String, val offsetUs: Long)
