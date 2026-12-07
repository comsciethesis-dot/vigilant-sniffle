# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-07, end of the Milestone 2 Part B session (portrait editor and playback)._

## Where work stopped

**Milestone 2 Part B is complete as far as this environment can test it. Part C (export) has not been started; `:engine:export` does not exist and no export button is shown.**

- **Owner-verified from Part A (2026-12-07):** PRJ-13, TL-24, TL-25, MED-15 are VERIFIED.
- **Housekeeping done:** portrait editor decision in CLAUDE.md, UI-05 and DECISIONS.md; relinking to a file of a different length clamps or removes clips as one undoable edit and names them (`RelinkEditsTest`, `RelinkMessagesTest`); relinking to a different media type is refused.
- **Part B features:**
  - TESTED: UI-05 (portrait editor), AUD-02.
  - IMPLEMENTED (pure parts unit-tested; the decoding, GL and AudioTrack paths only run on a device): PRV-01, PRV-02, PRV-03, PRV-05, AUD-01, DEV-04, DEV-05.
  - IN PROGRESS: PRV-04 (SHOULD). Loop is built; playback speed is not (DECISIONS.md, "Playback speed deferred").
- **New modules:** `:engine:render`, `:engine:audio`. No new third-party dependencies.

## What builds

- **Local, this session:**
  - Toolchain: JDK 21, Android SDK at `/opt/android-sdk` (platform 37.2, build-tools 37.0.0).
  - `./gradlew --max-workers=2 --no-parallel assembleDebug testDebugUnitTest :core:model:test :core:project:test` succeeded on commit 91f1676. `verifyDebugManifestPolicy` ran. aapt2 shows only `WAKE_LOCK` and the dynamic-receiver permission (no INTERNET).
  - JVM tests: 199 run, 0 failed:
    - core:model 84
    - core:project 42
    - core:data 4
    - engine:media 21
    - engine:render 15
    - engine:audio 12
    - feature:editor 18
    - feature:media 3
  - APK: `app/build/outputs/apk/debug/app-debug.apk`, about 79 MB; versionCode 3, versionName `0.2.0-m2b`.
- **CI:** run 47868215192 on 91f1676 passed: assembleDebug, 203 unit tests (incl. 4 buildSrc), 0 failed, manifest policy OK; APK published to `debug-latest`. Instrumented job, run by hand:
    - Run 47869515283 was cancelled before it started, by the workflow's `cancel-in-progress` concurrency rule: the push run for the same commit started right after it.
    - Run 47870469048 (b947e9a) ran it: 10 instrumented tests (`:engine:media`, `:feature:media`) on an API 36 emulator, 10 passed, 0 failed. The same run's build job had 203 unit tests, 0 failed.

## Test notes

- The editor UI tests run on Robolectric at the phone's portrait size, `w403dp-h881dp-port-xxhdpi` (≈1209×2643 px for 1208×2644).
- The timeline is narrower in portrait (351 dp after the 52 dp track icons), so the ported tests zoom to 15 dp/s instead of 30.
  - Two drags were lengthened from 1 s to 2 s (30 dp), because Robolectric's touch slop turned a 15 dp swipe into a tap.
  - One ruler tap was moved 2 s away from a marker, because 1 s (15 dp) is inside the 20 dp marker tap area. That is correct behaviour.
- **Play isn't pressed in JVM tests.** Robolectric has no display, so it runs the playback loop's per-refresh Choreographer callbacks back to back and the test never goes idle. Play, sync and the GL preview are checked on the phone.
- The compositor, decoders, AudioTrack and real codec lists don't run on the JVM. Their pure decision logic is unit-tested:
  - `FramePlanTest`, `PlacementTest`, `TexCoordsTest`, `KeepUpMeterTest`
  - `AudioMixTest`, `PlaybackClockTest`

## What isn't verified

- **Nothing in Part B is VERIFIED.** It needs the owner's checklist on the GT 50 Pro, in particular:
  - A/V sync
  - the HDR tone-mapping look
  - 4K decode budget behaviour
  - full-screen rotation
  - release and restore after leaving the app
- **No instrumented tests yet for `:engine:render` and `:engine:audio`.** The existing 10 instrumented tests (`:engine:media`, `:feature:media`) passed on an emulator for the first time this session. An emulator decode/GL smoke test for the compositor would be a good addition in Part C.

## Known gaps

- **PRV-04:** playback speed isn't built.
- **Resampling:** linear interpolation. Good enough for preview; Part C must decide whether export needs a better resampler (DECISIONS.md).
- **HDR:** static metadata (MaxCLL) isn't read; every source is assumed to peak at 1000 nits.
- **Timeline during playback:** the playhead stays centred and the timeline scrolls under it. There is no auto-pause when another app takes audio focus; audio focus isn't requested in v1 preview.
- **Robolectric API:** the UI tests use the deprecated `createComposeRule` (a warning only).

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.2.0-m2b) from `debug-latest` over 0.2.0-m2a, and work through the Part B checklist in the report.
2. **Part C** (export), only after the owner's report:
   - Create `:engine:export`: encoder input surface as a `RenderTarget`, then `Compositor.renderFrame(timeline, timeUs, target, 1f)` unchanged.
   - Video: H.264 1080p30 MediaCodec encoder (sizes and profiles checked at runtime, DEV-04).
   - Audio: the same mixer feeding an AAC encoder (decide on the resampler first).
   - MediaMuxer to a temp file, then copy through SAF.
   - A `mediaProcessing` foreground service with progress and cancel; cancel deletes the partial output.
   - Thermal throttling (DEV-03).
   - Export button and screen only once it works.
