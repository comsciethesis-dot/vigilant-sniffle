# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, end of the Milestone 3 Part A session (overlays, transforms, canvas, speed, freeze)._

## Where work stopped

**Milestone 3 Part A is done. Part B (text) and Part C (keyframes) have not been started.**

- **Housekeeping:** PRJ-01, EXP-02, EXP-05, EXP-06, EXP-07, EXP-09, SET-06, MED-09 and MED-10 set to VERIFIED from the owner's report (2026-12-08). VID-19 added. Emulators now decode with a software decoder (`DecoderChoice`, `EmulatorCheck`); real devices keep hardware.
- **Model (`:core:model`):** `ClipVisual` (position, scale, rotation, flips, crop, opacity, fit, background, blend), speed and keep pitch, freeze frames; `VisualEdits`, `SpeedEdits`, `ReplaceEdits`, `ClipPlacement.addOverlay`; `VisualGeometry`, `Snapping2D`, `CropDrag`, `BlendMath`, `AutoCrop`.
- **Project (`:core:project`):** schema v3 with migration `v2ToV3` and a fixture test.
- **Render (`:engine:render`):** offscreen canvas with two FBOs; transforms, crop, flips, opacity, blend modes, colour and blur backgrounds, all inside `Compositor.renderFrame`.
- **Audio (`:engine:audio`):** `SpeedStage`, WSOLA keep-pitch or varispeed, used by preview and export.
- **Editor:** Overlay on the main level; clip sub-levels Transform, Crop, Flip, Opacity, Canvas, Speed, Blend (each with ←), plus Freeze and Replace; on-preview box with drag, pinch, rotate, snapping guides and haptics; crop handles; Auto-crop; Edit options › Safe area.
- **Version:** versionCode 6, `0.3.0-m3a`.

## What builds

- **Local:** `assembleDebug testDebugUnitTest :core:model:test :core:project:test`: BUILD SUCCESSFUL. 310 unit tests, 0 failed (core:model 143, core:project 45, core:data 5, engine:audio 21, engine:export 17, engine:media 21, engine:render 23, feature:editor 29, feature:media 3, feature:projects 3).
- **CI run 48028668887 (commit b1e5e93, workflow_dispatch):**
  - Build, unit tests, debug-latest: success. 314 tests, 314 passed (the 310 plus the buildSrc manifest-policy tests). Manifest policy OK.
  - APK on the `debug-latest` pre-release: `vedit-studio-debug.apk`, 79,938,316 bytes, SHA-256 `01605d26…984b`, versionCode 6, `0.3.0-m3a`.
  - Instrumented tests (emulator API 36): 18 tests, 17 passed, 1 failed (below).
- **Earlier runs this session:**
  - 48024600526: the instrumented APKs didn't compile (`MediaLibraryTest` still used the pre-Part-D constructor). Fixed.
  - 48026559737 and its one re-run: `NewProjectFlowTest` failed with "Failed to inject touch input", a race with the project list loading. Fixed: the test waits for the list.

## Instrumented tests

Emulator: API 36, x86_64, swiftshader, CI workflow_dispatch. With the software decoder, the emulator decodes for the first time.

- **Passed:**
  - `LookParityTest.transformedOverlayExportsWhatThePreviewDraws` (PSNR ≥ 30 dB at 3 times).
  - `LookParityTest.blendShadersMatchTheCpuReference`.
  - `ExporterTest`: parity, preview path, cancel, forced failure and copy.
  - All `:engine:media` and `:feature:media` tests.
- **Failed:** `ExporterTest.exportsH264AndAacAtTheProjectSizeAndRate`: "audio 5064000 vs video 5000000". The AAC track is 64 ms (three AAC frames) longer than the 5 s video; the limit is one video frame.
  - The mixer feeds exactly 5 s of samples, so the extra length is the encoder's priming and padding, written without an edit list.
  - The test had never run before (no decoding on the emulator), so this is not new in M3A. The test timeline has no speed changes.
  - Not fixed this session.
- The PSNR values are only in logcat, which CI doesn't keep. The artifact host is blocked from this environment.

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- Toolbar buttons are found inside the toolbar and scrolled into view. Going back to the main level from clip tools deselects, so the tests reselect a clip before dragging it.
- `EditorVisualTest` removes the sample's offline song first, because its relink card covers the middle of the preview.
- `NewProjectFlowTest` replaces the system pickers with a recording `ActivityResultRegistry` and the prober with file descriptions.
- Play isn't pressed in JVM tests (Robolectric runs Choreographer callbacks back to back).
- `ExporterTest` uses the export engine directly (the same `Exporter` the service runs); the service, notification and SAF picker are covered by the owner checklist.

## What isn't verified

Everything in M3 Part A needs the GT 50 Pro, in particular:
- the gestures' feel and the haptic tick
- crop handles on a real screen
- Auto-crop on the black-barred screen recording (frame sampling is only tested on generated frames)
- keep-pitch sound quality at 0.25x and 4x
- blur and colour backgrounds
- export of all of it

## Known gaps

- **PRV-04:** playback speed isn't built.
- **EXP-06:** 480p isn't offered; the owner's Part D list starts at 720p.
- **EXP-08:** HEVC is not offered; export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.
- **Export audio length:** the AAC track runs 64 ms past the video on the emulator (see above).
- **Gestures under the offline card:** while a file is offline, its relink card sits over the middle of the preview and takes touches there.
- **Not built:** a gesture rotates about the clip's centre, not about the fingers; a tap on the preview doesn't select the clip under it.

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.3.0-m3a) from `debug-latest` over 0.2.0-m2d and work through the M3 Part A checklist.
2. Investigate the AAC length: trim the last packet's padding, or write the priming as an edit list if MediaMuxer allows it.
3. **Milestone 3 Part B (text)**, only after the owner's report.
