# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, Milestone 3 Part C2 (keyframe rotation fix, Transform panel). Milestone 4 (audio) not started._

## Where milestone work stopped

**Milestone 3 Part C2 is complete and passes CI (run 48155557774, commit d3589d1).** Awaiting the owner's check on the GT 50 Pro.

- **Housekeeping:** KF-01 set to VERIFIED (owner test, 2026-12-09). `WriteV5FixtureTmp.kt` is not in the repository or its history, and no other temporary file is tracked (`DEVICE_REPORT.txt` is the owner's upload and stays).
- **Rotation bug, cause:** a touch on the timeline stops a fling by cancelling it, and the cancelled fling skipped `settle()`, so the playhead could rest a few milliseconds before a keyframe. The diamond then looked at the previous frame (empty), and a twist or Rotate added a new keyframe there, while the look at the playhead came almost entirely from the old 0° keyframe: the angle snapped back, Rotate read 0.0, and playback showed the turn for one frame. Fixed at both ends: the fling settles in `finally`, and edits, the diamond and the shown values use the keyframe within half a frame (`KeyframeEdits.keyframeNear`, `lookAt`, `offsetNear`).
- **Unbounded rotation:** no wrapping in `clamped()`, raw interpolation (0 → 1080 = three turns), Rotate +90, snapping to the nearest multiple of 90 of the current angle within 3°, angle readout on the preview while twisting. No schema change.
- **Transform:** sub-toolbar Rotate / Mirror / Advanced; Advanced panel (`TransformPanel`, `TickRuler`) with Position, Zoom and Rotate tabs, live preview, haptic ticks, typed values (`RotationText`), Reset per tab, ✓ and back. Scale X/Y moved to a new **Stretch** tool. Works for main-track clips, overlays and text.
- **Version:** versionCode 11, `0.3.0-m3c2`, same key.

## What builds

- **Local:** `assembleDebug` BUILD SUCCESSFUL. `:core:model:test` and `:core:project:test`: 253 tests, 0 failed (new: `RotationKeyframeTest` 5, `RotationTextTest` 3; updated: `KeyframeInterpolationTest`, `VisualGeometryTest`, `OverlayReplaceVisualTest`). `:feature:editor:compileDebugUnitTestKotlin` BUILD SUCCESSFUL. The Robolectric suites can't run here: Maven Central answers 429 for `nativeruntime-dist-compat-1.0.20.jar`; they run in CI.
- **CI, run 48155557774 (workflow_dispatch, commit d3589d1): both jobs success.** `assembleDebug testDebugUnitTest`: 440 tests, 440 passed, 0 failed, 0 skipped; manifest policy OK (no INTERNET, allowBackup=false); APK gate passed (zip integrity, apksigner v2, one signer). Published to `debug-latest` as `vedit-studio-debug.apk`, 27 800 198 bytes, SHA-256 `1f6df560564eeb5ea4ccc281305e337329172709595a7f0c4ec8de125286188b`.
- **CI fixes on the way:** run 48128441521 (commit 98c64a5) failed 3 `EditorTransformTest` tests: the Advanced panel's readout didn't refresh during a ruler drag or after Reset (the panel now collects the live look and the manifest itself; f3799d2), and the twist test's 1e-9 scale tolerance was tighter than a real two-finger turn (now 1e-3). Run 48152969737 failed 2 because the 48 dp value target hid the readout's test tag in merged semantics (tag moved to the target; 7979951). Run 48154229557 failed 1: the test expected over 30° from a 400 px Rotate drag, but the ruler is 1° per 5 dp (about 24°); threshold corrected (d3589d1).

## Instrumented tests

Run 48155557774 (commit d3589d1): **success**.
- `KeyframeParityTest.spinningMirroredOverlayExportsWhatRenderFrameDraws` (new; overlay mirrored, 0° → 720° with zoom 100% → 90%): export vs renderFrame PSNR 35.77 dB (frame 10, 144°), 44.28 (frame 25, 360°), 36.30 (frame 33, 475.2°, between keyframes past one turn), 42.04 (frame 50, 720°). Frames 10 and 33 differ (13.99 dB), so it really spins.
- The earlier parity tests passed again with the same values (`KeyframeParityTest` 36.80–39.95 dB, `ExporterTest` 45.03–47.06, `LookParityTest` 46.99–47.41, `TextParityTest` from 40.70).

Run 48112306664 (workflow_dispatch, commit 971b866): **both jobs success**, the connected tasks BUILD SUCCESSFUL.
- `KeyframeParityTest` (new): an overlay photo (3 keyframes, ease in-out, position, scale, scale X, rotation, opacity) and a text clip (fade 0 → 100%, growing, moving, turning, ease out); export vs renderFrame PSNR 37.74 dB (frame 15, between), 39.95 (frame 30, on a keyframe), 38.21 (35, between), 37.37 (40, on a keyframe), 36.80 (50, between). Frames 15 and 50 differ (11.08 dB), so the clips really move.
- `ExporterTest`: preview vs export PSNR 45.03, 45.22, 47.06 dB; a deleted source fails with its reason.
- `LookParityTest`: overlay PSNR 46.99–47.41 dB. `TextParityTest`: text PSNR from 40.70 dB.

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

1. **Owner:** install `vedit-studio-debug.apk` (0.3.0-m3c2) from `debug-latest` over 0.3.0-m3c and work through the Part C2 checklist in airplane mode.
2. **Milestone 4 (audio)** after the owner's report.
