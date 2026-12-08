# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-08, end of the Milestone 2 Part D session (new-project flow, export options, media links)._

## Where work stopped

**Milestone 2 Part D is done. Milestone 3 has not been started.**

- **Housekeeping:**
  - EXP-01, EXP-03 and EXP-04 set to VERIFIED from the owner's Part C report.
  - The photo-picker change to the Media decision is in CLAUDE.md and DECISIONS.md.
  - EXP-06, EXP-07, EXP-09 and SET-06 were moved into M2.
- **New project (PRJ-01, MED-01):**
  - Opens the photo picker straight away; Cancel creates nothing.
  - Add creates "Project yyyy-MM-dd HH.mm" with the picks in order on the main track and opens the editor.
  - The format comes from the first video (`AutoFormat`).
  - Rename by tapping the name in the editor.
  - The new-project resolution and fps settings are removed.
- **Export sheet (EXP-04, 06, 07, 09; SET-06):**
  - Editable name; 720p/1080p/2K/4K with runtime encoder limits and the "won't add detail" note.
  - 24–60 fps by nearest frame; Auto/Smaller/Standard/High with a live estimate.
  - Saves to the gallery (MediaStore `Movies/VEDIT Studio`) or a picked document.
  - Defaults are in Settings.
- **Media links (MED-09, MED-10, TL-08):**
  - Add media uses the photo picker; Add audio uses SAF in the Audio section.
  - Offline files: a friendly sentence (raw errors only in the log), "Offline: name" on the timeline, and a relink card in the preview (shared `RelinkFlow`).
  - Re-checked when the editor returns to the foreground.
- **Version:** versionCode 5, `0.2.0-m2d`. The manifest schema is unchanged (v2), so there is no migration.

## What builds

- **Local:** yes, this session. I installed the Android SDK in the container and accepted the licences. Maven Central often answers HTTP 429, so Gradle runs in a retry wrapper.
- **Local run (2026-12-08):** `assembleDebug testDebugUnitTest :core:model:test :core:project:test --continue`: BUILD SUCCESSFUL.
  - 254 unit tests, 0 failed: core:model 106, core:project 42, core:data 5, engine:audio 16, engine:export 17, engine:media 21, engine:render 19, feature:editor 22, feature:media 3, feature:projects 3.
  - The debug APK was built locally (`app/build/outputs/apk/debug/app-debug.apk`).
- **CI push run 48013358752 (commit e8c3b85):**
  - Build, unit tests and debug-latest: success.
  - 258 tests, 258 passed, 0 failed (the 254 above plus the buildSrc manifest-policy tests).
  - Manifest policy OK: no INTERNET, allowBackup=false, cloud backup excluded. The APK INTERNET check passed.
  - APK published to the `debug-latest` pre-release as `vedit-studio-debug.apk` (79,659,784 bytes, SHA-256 `ac629c33…2586`), versionCode 5, `0.2.0-m2d`.
  - The instrumented job was skipped (manual only).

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
- `NewProjectFlowTest` replaces the system pickers with a recording `ActivityResultRegistry` and the prober with file descriptions.
- Play isn't pressed in JVM tests (Robolectric runs Choreographer callbacks back to back).
- `ExporterTest` uses the export engine directly (the same `Exporter` the service runs); the service, notification and SAF picker are covered by the owner checklist.

## What isn't verified

Everything in Part D needs the GT 50 Pro, in particular:
- the photo picker's order and its links surviving a rename
- the SAF audio picker opening in Audio
- gallery saving
- Auto quality on the 6.7 MB TikTok clip (the unit test only checks the formula against its numbers)
- frame-rate conversion smoothness
- the encoder limits shown for 4K

## Known gaps

- **PRV-04:** playback speed isn't built.
- **EXP-06:** 480p isn't offered; the owner's Part D list starts at 720p.
- **EXP-08:** HEVC is not offered; export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.
- **Instrumented tests:** the emulator's H.264 decoder returns no frames (see above), so that job stays manual.

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.2.0-m2d) from `debug-latest` over 0.2.0-m2c and work through the Part D checklist.
2. **Milestone 3** (layers, text, keyframes), only after the owner's report.
