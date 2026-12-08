# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, end of Milestone 3 Part B2. Part C (keyframes) not started._

## Where milestone work stopped

**Milestone 3 Part B2 is done. Part C (keyframes) has not been started.**

- **Housekeeping:** TXT-01, 02, 03, 04, 06, 08, 09, 10, 11, 12 and EXP-01 set to VERIFIED from the owner's report on 0.3.0-m3b-fix1 (2026-12-08). Rows changed again by Part B2 (TXT-03, TXT-04, TXT-06, VID-02, VID-07, UI-05, EXP-04) are back to TESTED until the owner checks the new build.
- **Emulator export crash, explained and fixed:** a JNI abort in `MediaCodec.native_configure` from the test helper `DecodedSound.onsetUs`, which put a null `KEY_FRAME_RATE` into a MediaFormat. Test-only; the exporter was not at fault.
- **Export file name:** the date is appended only when the project name has none (`ExportFileNameTest`).
- **Text:** schema v5 (glow, underline, case, text opacity, shadow opacity and angle, box padding; `v4ToV5` with fixture). The renderer draws box, glow, shadow, stroke, letters; case is applied before layout.
- **Text sheet:** field with full-screen editor and check mark; handle with collapsed / half / nearly full; Fonts (search, chips, 3-column grid, Import font first), Styles (quick "Aa" chips; 8 sub-tabs, controls stacked, wrapping palettes, custom HSV colour), Presets (built-ins, Save current style, delete). Old text toolbar levels removed.
- **Layers:** picture and text stack by track order (`DrawOrder`); Layer sub-level (Bring forward, Send backward, Bring to front, Send to back); headers show the layer number and reorder by long-press drag.
- **Gestures:** with a clip selected, drag, pinch and twist anywhere on the preview; a tap selects or deselects.
- **Toolbar:** icons on one line, labels below, never ellipsized, buttons ≥ 48 dp.
- **Version:** versionCode 9, `0.3.0-m3b2`, same key.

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
- Play isn't pressed in JVM tests (Robolectric runs Choreographer callbacks back to back).
- `ExporterTest` uses the export engine directly (the same `Exporter` the service runs); the service, notification and SAF picker are covered by the owner checklist.

## What isn't verified

Everything in Part B2 needs the GT 50 Pro: the sheet with the keyboard up (the sheet shrinks with the editor), the handle's feel, fonts drawn in the grid, glow and underline on the phone and in its export, gestures away from the clip, header drag, and the toolbar line at the owner's font size.

## Known gaps

- **PRV-04:** playback speed isn't built.
- **EXP-06:** 480p isn't offered; the owner's Part D list starts at 720p.
- **EXP-08:** HEVC is not offered; export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.
- **TXT-05:** text has a fixed transform and opacity; keyframes are Part C.
- **Subtitles:** a cue can't be dragged on the preview (Position sets the track's height); cue edits on the timeline use the Timing row or trim/move.
- **Space Mono** has no category chip (the brief lists All, Imported, Sans, Serif, Handwriting, Display); it shows under All and in search.
- **Text sheet and undo:** the control row (with undo/redo) is hidden while the sheet is open; undo is available again after ✓.
- **AAC start:** up to half an AAC frame (10.7 ms) of the measured delay can remain, under one frame.

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.3.0-m3b2) from `debug-latest` over 0.3.0-m3b-fix1 and work through the Part B2 checklist in airplane mode.
2. **Milestone 3 Part C (keyframes)** after the owner's report: keyframe model in `:core:model` (per-property tracks of time → value with easing, microsecond times), interpolation helper with tests, manifest v6 + migration, evaluation inside `Compositor.renderFrame` for transform and opacity (TXT-05, VID keyframes), keyframe markers on the timeline and an add/remove button in the control row.
