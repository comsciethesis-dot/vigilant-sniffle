# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, end of Milestone 3 Part C (keyframes, drag-and-drop). Milestone 4 (audio) not started._

## Where milestone work stopped

**Milestone 3 Part C is done. Milestone 3 is complete apart from the owner's checks on the phone.**

- **Housekeeping:** TXT-02, TXT-03, TXT-04 and TL-03 set to VERIFIED from the owner's report on 0.3.0-m3b2 (2026-12-08).
- **Owner changes:** the Font button is gone from text and subtitle tools; Style opens the sheet on the last tab. Long-press drag-and-drop on clips: lift with shadow, rows slide apart to open a gap (drop = new layer), rows with space take the clip, magnetic main track, free move with snapping elsewhere, ticks, auto-scroll near edges, cancel on the original spot, linked sound follows, one undo step (`DropEdits` in `:core:model`, `DropPlanner`, `LiftGestures`, `Slides` in the editor).
- **Keyframes:** model, interpolation, easing presets and custom Bézier (`:core:model/keyframe`); edits (`KeyframeEdits`); behaviour under move, trim, split (boundary keyframe, curve subdivision), speed and freeze; schema v6 with `v5ToV6` and fixture; evaluated in `FramePlanner`/`TextPlanner` inside `Compositor.renderFrame`. Editor: diamond in the control row, auto-keyframing, timeline diamonds (tap jumps, drag moves), keyframe toolbar (easing, curve editor, delete, copy, paste), Scale X/Y fields in Transform.
- **Version:** versionCode 10, `0.3.0-m3c`, same key.

## What builds

- **Local:** `assembleDebug testDebugUnitTest test`: BUILD SUCCESSFUL, 386 unit tests, 0 failed (core:model 170, core:project 51, core:data 5, engine:audio 21, engine:export 21, engine:media 21, engine:render 36, feature:editor 55, feature:media 3, feature:projects 3). APK badging: versionCode 9, 0.3.0-m3b2, no INTERNET permission, 27.7 MB.
- **CI:** run 48087293619 (push, commit 2e14691): Build, unit tests, debug-latest: success. 390 unit tests, 390 passed (the 386 plus the buildSrc manifest-policy tests). Manifest policy OK (no INTERNET, allowBackup=false, cloud backup excluded). APK gate passed (same certificate `c64d5d27…ad7f`, versionCode 9, 0.3.0-m3b2). Published `vedit-studio-debug.apk` on `debug-latest`: 27,669,067 bytes, SHA-256 `cb324503…acb3`, read back and matched. The instrumented job is manual (skipped on push).

## Instrumented tests

Run 48082926328 (workflow_dispatch, commit 25a60ba: the crash fix and the new parity test; the later commits change the editor UI only, not rendering or export): **job success**, the three connected tasks BUILD SUCCESSFUL, the device crash buffer empty. The log doesn't print test counts.
- `ExporterTest`: durations video 5,000,000 µs, audio 5,000,000 µs; first audio sample at 0 µs; tone at 499,999 µs (500,000 in the source); preview vs export PSNR 45.03, 45.22, 47.06 dB; a deleted source fails with its reason.
- `LookParityTest`: every blend mode GPU = CPU.
- `TextParityTest`: text PSNR 40.70–40.75 dB; glow/underline/case 46.05 dB at 3 times; text on top vs under the overlay 20.01 dB apart (they differ, as they should); emoji drawn in colour.

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- Toolbar buttons are found inside the toolbar and scrolled into view. Going back to the main level from clip tools deselects, so the tests reselect a clip before dragging it.
- `EditorTextTest` covers text, tap-to-select, the relink banner (the preview stays touchable under it), labels at every level, SRT and font import. `EditorLargeFontTest` checks labels at 130% font size (Android's non-linear font scaling).
- `EditorTextSheetTest` (handle, tabs, every Styles sub-tab, presets, full-screen field), `EditorLayerGestureTest` (Layer moves and undo, header drag, pinch/twist/drag away from a small text clip, taps), `ToolbarAlignmentTest` (85%, 100%, 130%: icon centres level, labels whole, targets ≥ 48 dp).
- Slider changes in tests use the SetProgress semantics action, which ends with the release callback, so each is one undo step as on the phone.
- `NewProjectFlowTest` replaces the system pickers with a recording `ActivityResultRegistry` and the prober with file descriptions.
- `EditorKeyframeTest` (diamond button add/remove, timeline diamond tap → jump, easing, drag, curve editor, copy/paste, delete) and `EditorDragDropTest` (gap → new layer with layer numbers, row with space, magnetic main track with sound following, cancel on the original spot, one undo step) drive the real timeline canvas with touch input; snapping is off in the drag-and-drop tests so drop times are exact.
- Play isn't pressed in JVM tests (Robolectric runs Choreographer callbacks back to back).
- `ExporterTest` uses the export engine directly (the same `Exporter` the service runs); the service, notification and SAF picker are covered by the owner checklist.

## What isn't verified

Everything in Part C needs the GT 50 Pro: the feel of the lift, gap and slide animations, the haptic ticks, auto-scroll speed, touching timeline diamonds with a finger, the curve editor's control points, and smooth keyframed playback on the device. Part B2 rows not yet confirmed by the owner (TXT-06, VID-02, VID-07, UI-05, EXP-04) stay TESTED.

## Known gaps

- **PRV-04:** playback speed isn't built.
- **EXP-06:** 480p isn't offered; the owner's Part D list starts at 720p.
- **EXP-08:** HEVC is not offered; export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.
- **Subtitles:** a cue can't be dragged on the preview (Position sets the track's height); cue edits on the timeline use the Timing row or trim/move.
- **Space Mono** has no category chip (the brief lists All, Imported, Sans, Serif, Handwriting, Display); it shows under All and in search.
- **Text sheet and undo:** the control row (with undo/redo) is hidden while the sheet is open; undo is available again after ✓.
- **Keyframe diamonds** are touchable only on a selected clip, in the lower half of its row; the upper half keeps the trim handles.
- **Drag-and-drop:** a lifted clip's filmstrip or waveform is drawn approximately while it slides; a subtitle cue can't be lifted onto a new track (its track style belongs to the track).
- **AAC start:** up to half an AAC frame (10.7 ms) of the measured delay can remain, under one frame.

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.3.0-m3c) from `debug-latest` over 0.3.0-m3b2 and work through the Part C checklist in airplane mode.
2. **Milestone 4 (audio)** after the owner's report; see the plan in the Part C report.
