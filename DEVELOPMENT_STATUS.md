# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-07, end of the Milestone 2 Part A session._

## Corrections

- 2026-12-07: the Milestone 1 report said "TESTED (20)", but it listed 16 IDs, and FEATURES.md had 16 TESTED features. The 16 is right: INF-05, INF-06, PRJ-01, PRJ-03–PRJ-08, PRJ-10, PRJ-12, PRJ-14–PRJ-16, MED-06, MED-08. This session re-ran every one of those tests locally (58 JVM tests and 4 buildSrc tests, all passed). Of the 16, 9 are now VERIFIED from the owner's phone report. PRJ-10's note now says the test covers only which media item is chosen as the thumbnail.

## Where work stopped

**Milestone 2 Part A (timeline and editor, no playback or export) is complete. Part B has not been started.**

- **Done:** every Part A MUST and SHOULD is TESTED, except three that stay IMPLEMENTED:
  - MED-15 waveforms and TL-24 thumbnail strips: real decoding needs a device.
  - PRJ-21 (open `.vedit` from a file manager): no automated test.
- **Not created yet:** `:engine:render`, `:engine:audio` and `:engine:export`, as instructed.

## What builds

- **Local, this session:**
  - Toolchain: JDK 21, SDK platform 37.2, build-tools 37.0.0.
  - `./gradlew --max-workers=2 --no-parallel assembleDebug testDebugUnitTest :core:model:test :core:project:test` succeeded. `verifyDebugManifestPolicy` ran as part of the build.
  - JVM tests: 164 run, 0 failed (core:model 80, core:project 42, core:data 4, engine:media 21, feature:editor 15, feature:media 2). buildSrc: 4 run, 0 failed.
  - The editor tests (including the two Robolectric UI test classes) were run 5 more times in a row: 15/15 every time.
- **Build environment notes:**
  - `--max-workers=2 --no-parallel` is needed here because Maven Central rate-limits parallel downloads through the proxy.
  - This session was moved to a network environment that allows `dl.google.com`, for the SDK and Google Maven.
- **CI:**
  - Run 47821800689 on 5463f16 (the last code commit) passed: assembleDebug, 168 unit tests with 0 failed, manifest policy OK. The APK was published to `debug-latest`, and the instrumented job was skipped (manual).
  - Earlier Part A commits: runs 47810260799 (fb228c1) and 47814146165 (8049e33) passed.
  - The commit that records this only changes this file.
- **APK:** the debug APK is about 79 MB, because debug builds aren't shrunk. It is version 2 (`0.2.0-m2a`) and installs over Milestone 1.

## Fixed this session, found by tests

- **Ripple and linked sound (TL-12, TL-20, TL-25):** ripple delete and ripple trim moved later clips only on the edited tracks, so a later video's linked sound on another track fell out of sync.
  - Now linked clips always move together; if that would overlap something, the edit is refused with the reason.
  - The random-edit test now checks this on every edit (`RippleLinkTest` plus the link-drift check in `UndoHistoryTest`).
- **Preview before the first frame:** it said "No video or photo under the playhead" while the first frame was still loading. It now shows only the spinner.
- **Timeline drawing outside its area:** markers and labels left of the visible area were drawn over the track headers. The canvas is now clipped.
- **Banner style:** confirmations ("Copied 1 clip…", "Linked…", "Deleted track…") showed in the red error banner. They now use an info banner. Refusals and failures stay red.

## What isn't verified

- No owner report for Part A yet, so nothing from M2 is VERIFIED.
- **Real media on a device:**
  - Not exercised by any automated test: waveform decoding (MediaExtractor + MediaCodec), thumbnail strips and preview frames (MediaMetadataRetriever). Robolectric has no codecs, and the instrumented CI job only runs by hand.
  - The UI tests confirm that failures are reported (an undecodable file shows the decoder's reason). They can't show a real frame or waveform.
- **Screen density in the UI tests:** they assume the phone's 2644×1208 screen at 480 dpi (881×403 dp). The real density may differ.
- Instrumented tests (`:engine:media`, `:feature:media`) have still never run.

## Known gaps

- **Mute:** stored and shown, but nothing is audible until playback (Part B).
- **Preview:**
  - Shows the topmost visible clip's frame from MediaMetadataRetriever (`OPTION_CLOSEST`). No compositing.
  - Part B replaces it with `Compositor.renderFrame`. Until then, a frame may differ by one source frame from what export will use.
- **Relinking** a file with a different duration doesn't update the length of clips made from it.
- **Media panel:** shows about one item at a time in landscape (it scrolls). The owner should say whether it is too cramped.
- **Compose test API:** the UI tests use `createComposeRule`, which is deprecated in favour of the v2 API (a compiler warning only).
- **From M1:** project search (PRJ-09) has no automated test; `SettingsScreen` uses a deprecated `Slider` overload.

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` from `debug-latest` over M1 and work through the Part A checklist in the report.
2. **Part B** (only after the owner's report), in this order:
   - **`:engine:render` (PRV-01, DEV-04):** MediaExtractor + MediaCodec decoding into SurfaceTexture, then the OpenGL ES 3 compositor, with one `Compositor.renderFrame(timeline, timeUs, target, scale)`. It replaces the still-frame preview.
   - **`:engine:audio` (AUD-01, AUD-02):** decode and resample to 48 kHz float, then a mixer that honours mute; AudioTrack output.
   - **Playback (PRV-02, PRV-03):** play and pause with the audio clock as master; frame-accurate seeking.
   - **`:engine:export` (EXP-01–05, DEV-03):** 1080p30 H.264 + AAC MP4 through the same compositor, in a `mediaProcessing` foreground service with progress and cancel; temp file, then copy.
   - **DEV-05:** memory-pressure handling.
   - **SHOULDs:** PRV-04 and PRV-05.
