# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, Milestone 3 Part D (text animations, basic set). Part E (TXT-13) not started._

## Where milestone work stopped

**Milestone 3 Part D is complete and passes CI (run 48187190979, commit 4fb9d91), both jobs.** Awaiting the owner's check on the GT 50 Pro. Part E (88 effect-heavy presets, TXT-13) is not started.

- **TXT-07** moved to Milestone 3 MUST and widened to 148 presets: 65 In, 43 Out, 30 Loop, 10 Captions, in the owner's names and order. **TXT-13** added for Part E (NOT STARTED).
- **Panel:** text sheet tab **Animations** between Styles and Presets, also reachable from the toolbar (**Animation** on a text clip, **Track animation** on a subtitle track). Search (all tabs), bookmarks (app settings, long-press a tile or the bookmark filter), tabs In / Out / Loop / Captions, 4 moving GPU tiles per row with None first, white outline on the chosen one; tapping applies and plays that part once. Duration bar (teal In from the left, red Out from the right, value while dragging), Loop speed slider (Slow 0.5× to Fast 2×), highlight colour for Highlight Box, Simple Karaoke and Word Highlight.
- **Model:** `TextAnimation` on clips and subtitle tracks, manifest schema v7 (`Migrations.v6ToV7`, fixture). Unknown preset id → None with a log entry. Presets, `TextAnimator`, `EstimatedWordTiming` (replaceable `WordTimingSource`), `TextAnimEdits` (split, duplicate, In+Out ≤ clip), all in `:core:model` `text.anim`. Animations sit on top of keyframes and never write into them.
- **Engine:** drawn piece by piece (ICU grapheme clusters) inside `Compositor.renderFrame` through `AnimatedTextDrawer` and the shared `EffectProgram` / `Transform3D`; back atlas (outline, shadow, glow) and front atlas (fill, underline) cut from the real layout. Box behaviour in letter/word/line presets: drawn once behind the whole text (DECISIONS.md).
- **Docs:** docs/TEXT_ANIMATIONS.md (one line per preset, generated and checked by `TextAnimationsDocTest`), docs/EDITOR.md "Text animations", six DECISIONS.md entries.
- **Version:** versionCode 12, `0.3.0-m3d`, same key.

## What builds

- **Local:** `assembleDebug testDebugUnitTest` BUILD SUCCESSFUL after the last fix (APK 27 980 410 bytes); `:core:model` + `:core:project`: 273 tests, 0 failed; `TextPiecesLayoutTest` 4/4, `EditorAnimationsTest` 6/6.
- **CI, run 48187190979 (workflow_dispatch, commit 4fb9d91): both jobs success.** `assembleDebug testDebugUnitTest`: 471 tests, 471 passed, 0 failed, 0 skipped; manifest policy OK (no INTERNET, allowBackup=false, cloud backup excluded); APK gate passed (zip integrity, apksigner v2, one signer). Published to `debug-latest` as `vedit-studio-debug.apk`, 27 980 410 bytes, SHA-256 `b94f19ca56818630a28f628eabad4f918f409da3d1fca1f74a3a482a33c02e56`.
- **CI fixes on the way:** run 48182828253 (commit 5b42c07): build and unit tests passed; the emulator job failed 1 of 27: `every148PresetDrawsThroughRenderFrameAndMoves` sampled one moment, and Line by Line and Basic Pop are legitimately at their normal look then (the line has faded in; the first word's pop has ended). The check now samples five moments and requires one to differ (4fb9d91).

## Instrumented tests

Run 48187190979 (commit 4fb9d91): **27 tests, 27 passed.**
- `TextAnimationParityTest.twelveFamiliesExportWhatRenderFrameDraws` (fade, wipe, slide, zoom, flip, letters, words, donut, blur, shake, karaoke, combined In+Loop+Out; 3 times each): export vs renderFrame PSNR 44.95–45.33 dB, karaoke 42.51 / 39.75 / 38.30; lowest 38.30 dB over 36 frames (threshold 30).
- `every148PresetDrawsThroughRenderFrameAndMoves`: all 148 draw; the most different of 5 moments vs the still text: In 21.29–30.93 dB, Out 22.55–27.71, Loop 22.20–28.79, Captions 22.90–31.98 (still text would be 99).
- `theGpuTilesDraw`: None, Fade In, Donut and Simple Karaoke tiles have their text, and the animated ones change between frames.
- Earlier parity tests unchanged: `ExporterTest` 45.03–47.06 dB, `KeyframeParityTest` 35.77–44.28, `LookParityTest` 46.99–47.41, `TextParityTest` from 40.70.

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- Toolbar buttons are found inside the toolbar and scrolled into view. Going back to the main level from clip tools deselects, so the tests reselect a clip before dragging it.
- `EditorTextTest` covers text, tap-to-select, the relink banner (the preview stays touchable under it), labels at every level, SRT and font import. `EditorLargeFontTest` checks labels at 130% font size (Android's non-linear font scaling).
- `EditorTextSheetTest` (handle, tabs, every Styles sub-tab, presets, full-screen field), `EditorLayerGestureTest` (Layer moves and undo, header drag, pinch/twist/drag away from a small text clip, taps), `ToolbarAlignmentTest` (85%, 100%, 130%: icon centres level, labels whole, targets ≥ 48 dp).
- Slider changes in tests use the SetProgress semantics action, which ends with the release callback, so each is one undo step as on the phone.
- `NewProjectFlowTest` replaces the system pickers with a recording `ActivityResultRegistry` and the prober with file descriptions.
- `EditorKeyframeTest` (diamond button add/remove, timeline diamond tap → jump, easing, drag, curve editor, copy/paste, delete) and `EditorDragDropTest` (gap → new layer with layer numbers, row with space, magnetic main track with sound following, cancel on the original spot, one undo step) drive the real timeline canvas with touch input; snapping is off in the drag-and-drop tests so drop times are exact.
- Play isn't pressed in JVM tests (Robolectric runs Choreographer callbacks back to back).
- `EditorAnimationsTest` swaps the tile renderer for a stand-in and the play-once player for a recorder (Robolectric's audio clock never advances); the GPU tiles and real playback are covered by the emulator test and the owner checklist.
- `ExporterTest` uses the export engine directly (the same `Exporter` the service runs); the service, notification and SAF picker are covered by the owner checklist.

## What isn't verified

Part D on the GT 50 Pro: smoothness with 3 animated texts, tile animation and scrolling, the feel of the duration bar and speed slider, the look of every preset next to CapCut's, and export matching the preview on the device. Earlier: Everything in Part C needs the GT 50 Pro: the feel of the lift, gap and slide animations, the haptic ticks, auto-scroll speed, touching timeline diamonds with a finger, the curve editor's control points, and smooth keyframed playback on the device. Part B2 rows not yet confirmed by the owner (TXT-06, VID-02, VID-07, UI-05, EXP-04) stay TESTED.

## Known gaps

- **Captions timing** is estimated from each word's share of the letters; real word timing waits for speech recognition (Milestone 7), through `WordTimingSource`.
- **Text animations** apply to text and subtitles only; video clips and stickers are out of scope for Part D.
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

1. **Owner:** install `vedit-studio-debug.apk` (0.3.0-m3d) from `debug-latest` over 0.3.0-m3c2 and work through the Part D checklist in airplane mode.
2. **Milestone 3 Part E** (TXT-13, 88 effect-heavy presets) after the owner's report.
