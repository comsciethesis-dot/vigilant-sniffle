# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, end of the Milestone 2 Part C session (export and owner fixes). Milestone 2 is complete as far as this environment can test it._

## Where work stopped

**Milestone 2 is done. Milestone 3 has not been started.**

- **Owner-verified from Part B (2026-12-08):** UI-05, PRV-01, PRV-02, PRV-03, PRV-05, AUD-01, AUD-02, VID-01, TL-04 are VERIFIED.
- **Part C fixes (step 0), all in this build:**
  - The playhead stops at the end of the last clip; dragging a clip past the end extends the timeline.
  - The time shows MM:SS / MM:SS.
  - CapCut-style scrollable toolbar with in-place levels; More sheet removed.
  - "Original" aspect ratio (default) and the Aspect ratio tool (undoable).
  - Preview about 50% of the height; the canvas re-fits and redraws on every resize.
- **Export:** `:engine:export` and the Export sheet.
  - EXP-01..05 and DEV-03 are IMPLEMENTED; see "Instrumented tests" for what the emulator showed.
  - DEV-04 export side: encoder chosen from `MediaCodecList`.
  - Thermal pause (SHOULD): built.
- **Not done:**
  - PRV-04 playback speed (SHOULD).
  - The flash/beep sync test (SHOULD). A/V track lengths are checked instead, and sync is on the owner checklist.
- **New module:** `:engine:export`. No new third-party dependency (own sinc resampler).

## What builds

- **Local:** not this session. The SDK licence acceptance was not allowed in this container, and Maven Central answered HTTP 429 for the Kotlin Compose plugin, so every build ran in CI (CLAUDE.md "Build environment").
- **CI push run 47898996195 (commit b1c55c7):**
  - `assembleDebug testDebugUnitTest :core:model:test :core:project:test`: BUILD SUCCESSFUL.
  - 231 unit tests, 231 passed, 0 failed, including the buildSrc manifest-policy tests.
  - Manifest policy OK: no INTERNET, allowBackup=false, cloud backup excluded.
  - aapt2 permissions: FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PROCESSING, POST_NOTIFICATIONS, WAKE_LOCK and the dynamic-receiver permission.
  - APK published to the `debug-latest` pre-release as `vedit-studio-debug.apk`: versionCode 4, versionName `0.2.0-m2c`.
- **Earlier runs of this session:**
  - 47896756837: compiled; 4 test failures (new toolbar test assumptions, `originalAspect` in the migration JSON check).
  - 47897961987: 1 failure (a scroll test ran into the new end-of-timeline clamp, which is correct behaviour).
  - Both were fixed in the tests.

## Instrumented tests

Emulator: API 36, x86_64, swiftshader GPU, CI workflow_dispatch.

- **Runs:**
  - 47899780580 stayed queued and never started.
  - 47903133927 was cancelled by my own status push (the workflow's cancel-in-progress rule), not by infrastructure.
  - 47905632904, 47909908667 and 47914015338 ran.
- **Last run, 47914015338:** 16 tests, 11 passed, 5 failed.
  - `:engine:media` and `:feature:media`: all 10 passed.
  - `ExporterTest.copyToTheDestinationDeletesTheTempFile` passed.
  - The other 5 `ExporterTest` tests failed for one reason: "The video decoder c2.goldfish.h264.decoder stopped producing frames."
- **Diagnosis:** the new `previewPathDrawsEveryFixtureWithoutAnEncoder` fails the same way. It runs the preview path alone, with no encoder, and the emulator's host-backed decoder returns no frames to a SurfaceTexture under swiftshader. The owner verified the same decode path on the GT 50 Pro on 2026-12-08 (PRV-01).
- **Result:** the emulator export checks (size, fps, frame times, A/V lengths, AAC, PSNR parity, cancel, forced failure) did not run to completion. Following the brief, EXP items stay IMPLEMENTED, not TESTED.
- **Fix for next time:** let the instrumented test pick the software decoder `c2.android.avc.decoder` (a test-only decoder override in `VideoClipDecoder`), or run `ExporterTest` on the phone with `./gradlew :engine:export:connectedDebugAndroidTest`.

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- Toolbar buttons are found inside the toolbar and scrolled into view. Going back to the main level from clip tools deselects, so the tests reselect a clip before dragging it.
- Play isn't pressed in JVM tests (Robolectric runs Choreographer callbacks back to back).
- `ExporterTest` uses the export engine directly (the same `Exporter` the service runs); the service, notification and SAF picker are covered by the owner checklist.

## What isn't verified

Everything new in Part C needs the GT 50 Pro, in particular:
- the hardware encoder at 1080p and 4K
- HDR sources in export
- screen-off export and the notification
- the thermal pause
- the share sheet
- the Original canvas from a real portrait phone video

## Known gaps

- **PRV-04:** playback speed isn't built.
- **Export options:** export is at the project's own size and frame rate only. The resolution, fps, HEVC and quality choices are Milestone 6 (EXP-06..09).
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits (preview and export alike).

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.2.0-m2c) from `debug-latest` over 0.2.0-m2b and work through the Part C checklist.
2. **Milestone 3** (layers, text, keyframes), only after the owner's report. Plan in the end-of-milestone report.
