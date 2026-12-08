# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, end of the Milestone 3 Part B session (text and subtitles, plus the owner's fixes)._

## Where work stopped

**Milestone 3 Part B is done. Part C (keyframes) has not been started.**

- **Housekeeping:** VID-02..VID-10, VID-19, TL-14 and PRV-06 set to VERIFIED from the owner's Part A report (2026-12-08, 0.3.0-m3a).
- **AAC sync (EXP-01):** the encoder+decoder delay is measured on the device, whole priming units are dropped, units are timestamped by count, padding past the end is dropped, and both tracks end with an end-of-stream sample at the exact end time.
- **Model (`:core:model`):** Text and Subtitles track kinds, text clips and cues, `TextStyle`, `TextPresets`, `BundledFonts`, `TextEdits`, `Srt` (parse with line-numbered problems, write), `PreviewHitTest`, `PivotGesture`.
- **Project (`:core:project`):** schema v4, migration `v3ToV4` with fixture; `fonts` list.
- **Render (`:engine:render`):** `FontRegistry` (bundled OFL fonts, imported TTF/OTF in `files/fonts`), `TextRenderer` (StaticLayout in reference units, cached), `TextTextures`, `TextPlanner`; text drawn inside `Compositor.renderFrame` after the pictures.
- **Editor:** Text and Subtitles on the main level; text panel (Edit text, Font, Style › Colour/Size/Bold/Italic/Stroke/Shadow/Box, Alignment, Presets, Transform, Opacity, Blend); cue tools (Timing, Track style, Position, Add cue, Export SRT); SRT import/export and font import through SAF; tap-to-select on the preview; pinch/twist about the fingers; relink banner at the top; toolbar labels 12 sp, wrapping, never cut.
- **Version:** versionCode 7, `0.3.0-m3b`.

## What builds

- **Local:** `assembleDebug testDebugUnitTest :core:model:test :core:project:test`: BUILD SUCCESSFUL. 352 unit tests, 0 failed (core:model 162, core:project 48, core:data 5, engine:audio 21, engine:export 21, engine:media 21, engine:render 31, feature:editor 37, feature:media 3, feature:projects 3). The APK's badging shows versionCode 7, 0.3.0-m3b, and no INTERNET permission.
  - Maven Central answered 429 for Robolectric's `nativeruntime-dist-compat` jar here; the jar was fetched once by hand (SHA-1 checked against Central) and served to Gradle from a local repository through an init script kept outside the repository. CI is unaffected.
- **CI:** run 48050889439 (commit 62263c5, workflow_dispatch; the push run for the same commit was cancelled by it):
  - Build, unit tests, debug-latest: success. 356 unit tests, 356 passed (the 352 plus the buildSrc manifest-policy tests). Manifest policy OK.
  - APK on the `debug-latest` pre-release: `vedit-studio-debug.apk`, 81,359,423 bytes, SHA-256 `b4b027e7…caa30`, versionCode 7, `0.3.0-m3b`.
  - Instrumented tests: failed (below).

## Instrumented tests

Emulator: API 36, x86_64, swiftshader, one manual run as asked (not repeated: the failure is in our tests or code, not the infrastructure).

- **Summary:** 14 tests reported, 12 passed, 2 failed. All `:engine:media` and `:feature:media` tests passed.
- **Failed:** `ExporterTest.soundStartsAtTimeZeroAndEndsWithTheVideo` ("Test failed with status -1") and "Instrumentation run failed due to Process crashed". The test process crashed in the first export test, so **no other `:engine:export` test ran**: not `ExporterTest`'s other tests, not `LookParityTest`, not the new `TextParityTest`. So acceptance 2 (AAC length and start) and acceptance 5 (text parity PSNR) are **not shown**.
- **Cause: unknown.** The crash log is only on the device and in the uploaded artifacts, which can't be downloaded from this environment, and the AOSP sources (MediaMuxer, MPEG4Writer) couldn't be fetched to check. The suspects are the new code that runs before or during the first export: the AAC delay probe (`AacDelay`, its own encoder and decoder) and the zero-size end-of-stream sample written to the muxer (`MuxerSink.endTrack`); a native abort in the muxer would kill the process, which a Kotlin `catch` can't stop.
- **Changed after the run:** the instrumented job now prints the device's crash buffer and the test tags (PSNR, AAC delay) into the job log, so the next run shows the cause.

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- Toolbar buttons are found inside the toolbar and scrolled into view. Going back to the main level from clip tools deselects, so the tests reselect a clip before dragging it.
- `EditorTextTest` covers text, tap-to-select, the relink banner (the preview stays touchable under it), labels at every level, SRT and font import. `EditorLargeFontTest` checks labels at 130% font size (Android's non-linear font scaling).
- `NewProjectFlowTest` replaces the system pickers with a recording `ActivityResultRegistry` and the prober with file descriptions.
- Play isn't pressed in JVM tests (Robolectric runs Choreographer callbacks back to back).
- `ExporterTest` uses the export engine directly (the same `Exporter` the service runs); the service, notification and SAF picker are covered by the owner checklist.

## What isn't verified

Everything in M3 Part B needs the GT 50 Pro, in particular:
- typing and the keyboard with the text field in the toolbar
- the feel of tap-to-select and the pivoting pinch/twist
- fonts and emoji as the phone renders them, imported fonts from the phone's storage
- the SRT and font pickers (SAF) on XOS
- sound sync at the start and end of a real export

## Known gaps

- **PRV-04:** playback speed isn't built.
- **EXP-06:** 480p isn't offered; the owner's Part D list starts at 720p.
- **EXP-08:** HEVC is not offered; export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.
- **TXT-05:** text has a fixed transform and opacity; keyframes are Part C.
- **Subtitles:** a cue can't be dragged on the preview (Position sets the track's height); cue edits on the timeline use the Timing row or trim/move.
- **Export on the emulator crashes** (above): until it's understood, exports on the phone may fail the same way. The owner's export check (item 8) is the first real test.
- **AAC start:** up to half an AAC frame (10.7 ms) of the measured delay can remain, under one frame.

## Exact next step

1. **Next session, first:** run the manual emulator job once, read the "Device crash log" group, and fix the export crash (if it is the end-of-stream sample, drop it and trim the audio by the last unit's duration instead; if it is the probe, move it out of the export's path). Then confirm acceptance 2 and 5 (`ExporterTest`, `TextParityTest`).
2. **Owner:** install `vedit-studio-debug.apk` (0.3.0-m3b) from `debug-latest` over 0.3.0-m3a and work through the M3 Part B checklist.
3. **Milestone 3 Part C (keyframes)**, only after the owner's report and the export fix.
