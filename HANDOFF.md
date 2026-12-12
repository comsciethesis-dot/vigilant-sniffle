# HANDOFF.md — start here

_Last updated: 2026-12-12, on branch `claude/project-thread-vhkfai` (Milestone 8 Part B2, 0.8.2-m8b2, reverse; CI pending)._

This is the short entry point for any AI (or person) picking up VEDIT Studio. It says where things stand right now and points to the files that hold the detail. Do not copy their content here; link to it.

**Every commit must update this file** (see CLAUDE.md, "Files you keep up to date"). Change the date line and every section that the commit makes out of date.

## Read next, in this order

1. [CLAUDE.md](CLAUDE.md): rules, locked decisions, how to work, the report format.
2. [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md): detailed status, build and test results, known gaps.
3. [FEATURES.md](FEATURES.md): every feature with its milestone and status.
4. [DECISIONS.md](DECISIONS.md), [DEPENDENCIES.md](DEPENDENCIES.md), [docs/](docs/) (BUILD, INSTALL, EDITOR, EFFECTS, TRANSITIONS, TEXT_ANIMATIONS, COLOR, PERFORMANCE, EXPORT, BENCHMARK, AI).

## Branches and version

| Branch | Version | State |
|---|---|---|
| `main` | `0.8.1-m8b` (versionCode 25) | Milestones 1 to 7 and Milestone 8 Parts A and B1 merged (PR #25 merged 2026-12-12, merge 29980cd; CI run 48972317619 fully green: unit 822, 819 passed, 3 skipped; emulator 60, 58 passed, 2 skipped). |
| `claude/project-thread-vhkfai` | `0.8.2-m8b2` (versionCode 26) | Milestone 8 Part B2: VID-15 reverse, IMPLEMENTED; manifest schema 16. CI pending. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 8 Part B2 (reverse), 0.8.2-m8b2, CI pending.** Design: DECISIONS.md 2026-12-12 "Reverse (VID-15) as a pre-rendered copy", "Version code 26".
  - Model: `MediaMetadata.reversedFrom` (`ReversedFrom`, schema 16, `Migrations.v15ToV16`, fixture `manifest-v15.json`); `timeline/ReverseEdits.kt` (part to render, swap to the copy and back, ramp mirrored); `AiJob.ReverseVideo`, `ReversedVideo`.
  - Engine: `ai/runtime/VideoReverse.kt` and `ReverseParts.kt` (sample table, YUV copy, reversed sound, muxing), routed in `ModelJobs`.
  - Editor: video clip tool **Reverse** (`ReverseActions.kt`), after Freeze.
  - Tests: local JVM `ReverseEditsTest` 4/4, `ManifestV16Test` 3/3, all of `:core:model` and `:core:project`; emulator `ReverseVideoTest` (3, new; on CI).
- **Milestone 8 Part B1 (speed ramps), 0.8.1-m8b, PR #25, TESTED on CI (CI run 48972317619 (commit c481d8b, 0.8.1-m8b): unit 822 tests, 819 passed, 0 failed, 3 skipped; emulator 60 tests, 58 passed, 0 failed, 2 skipped).** Design: DECISIONS.md 2026-12-12 "Speed ramps (VID-14)", "Milestone 8 Part B in two PRs, version code 25".
  - Model: `timeline/SpeedCurve.kt` (`SpeedPoint`, `SpeedRamp`, `SpeedCurve`, exact `SpeedCurves` maths), `Clip.speedCurve` and the clip's mapping helpers (`sourceOffsetAt`, `sourceNeedFor`, `offsetWithin`, `offsetOfSource`, `startPercent`, `endPercent`); `timeline/RampEdits.kt` (set ramp, set/add/remove point, keyframes follow the content). Every former constant-speed call site now goes through the clip's mapping (trims, splits, transitions, transition sound, cut-outs, replace, pauses/captions, checks). Schema 15, `Migrations.v14ToV15`, fixture `manifest-v14.json`.
  - Sound: `SoundSpeed` (constant or ramp) passed to `ClipSourceOpener`; `SpeedStage` reads WSOLA or varispeed positions from the ramp's integral.
  - Editor: Speed › **Curve** (`RampTools.kt`, `ClipLevel.CURVE`), drawn from the toolbar's timeline so it redraws after each edit.
  - Tests: local JVM `SpeedCurveTest` 7/7, `RampEditsTest` 7/7, `ManifestV15Test` 3/3, all of `:core:model` and `:core:project`; `SpeedRampSoundTest` 4/4 and the existing `SpeedStageTest` 5/5 (audio mix code compiled on the JVM). Passed on CI run 48972317619: Robolectric `EditorVisualTest.curveLevelAppliesEditsAndRemovesASpeedRamp`; emulator `RampRenderTest`.
- **Milestone 8 Part A (masks and video background removal), 0.8.0-m8a, PR #24, TESTED on CI (CI run 48961017560 (commit 2a53062, 0.8.0-m8a): unit 800 tests, 797 passed, 0 failed, 3 skipped; emulator 59 tests, 57 passed, 0 failed, 2 skipped).** Plan for the whole milestone: DECISIONS.md 2026-12-12 "Milestone 8 in parts". Design: "Shape masks (VID-12)", "AI-06 as packed-alpha video, not a separate matte track", "Version code 24".
  - Model: `visual/ClipMask.kt` (`ClipMask`, `MaskShape`, `MaskMath`), `ClipVisual.mask`; `MediaMetadata.packedAlpha` (`PackedAlpha`); `ai/PackedAlphaMath.kt`; `timeline/CutoutEdits.kt`; `AiJob.RemoveVideoBackground`, `VideoCutout`. Schema 14, `Migrations.v13ToV14`, fixture `manifest-v13.json`.
  - Render: mask uniforms in every layer shader (`Shaders` MASK, `plan/MaskUniforms.kt`, `LayerProgram`); `Shaders.VIDEO_SDR_PACKED`, `TexCoords.packed`, `LayerSources` packed path; masked or packed layers never hide what is below (`FramePlan`); packed videos count double in `DecodeBudget`, get no proxies (`Proxies.helps`); thumbnails and filmstrips show only the picture half.
  - AI engine: `ai/runtime/VideoMatte.kt` (decode → segment → packed H.264, temp file + rename), `VisionJobs.removeVideoBackground`.
  - Editor: clip tool **Mask** (`MaskTools.kt`, `ClipLevel.MASK`); **Remove background** now also on video clips (`AiEditActions.removeVideoBackground`, `MediaLibrary.addGenerated(metadata = …)`).
  - Tests: local JVM `ClipMaskTest` 7/7, `PackedAlphaMathTest` 6/6, `CutoutEditsTest` 3/3, `ManifestV14Test` 3/3; all of `:core:model` and `:core:project` pass locally. Passed on CI run 48961017560: Robolectric `EditorVisualTest.maskLevelAddsInvertsAndRemovesAMask`, `EditorLayoutTest`, `EditorAiTest`; emulator `MaskRenderTest` (3) and `VisionJobsTest` (video cut-out with the real selfie model).
- **Milestone 7 Part C (MediaPipe picture tools), PR #23, TESTED on CI (CI run 48953787444 (commit 435fac7, 0.7.2-m7c): unit 780 tests, 777 passed, 0 failed, 3 skipped; emulator 56 tests, 54 passed, 0 failed, 2 skipped).** On the emulator (`VisionJobsTest`): renamed files recognised by content; cut-out of portrait.jpg in 269 ms, 51% kept, corners alpha 0, centre 255; BlazeFace found the face (score 0.92); EfficientDet-Lite0 found the cats; the GPU was refused ("Failed to compile model") and the model stayed on the CPU with that reason. User doc: [docs/AI.md](docs/AI.md). Design: DECISIONS.md 2026-12-12 "Milestone 7 Part C: MediaPipe picture models", "AI-06 moves to Milestone 8", "Version code 23".
  - Pure model: `ai/VisionModels.kt` (recognises `.tflite` kind from MediaPipe metadata in the file; `Detections`), `ModelDetector` uses it; new `AiJob`s RemoveBackground, Detect, SetAccelerator.
  - New module `:ai:vision` (MediaPipe Tasks vision 1.3.0): `MediaPipeModels` (load from a mapped buffer on CPU or GPU with a test run; subject alpha; detection boxes).
  - Engine: `ai/runtime/VisionJobs.kt`; `ModelHost` loads picture models through a loader `AiService` passes in, and reloads when the accelerator changes.
  - AI Studio: CPU/GPU chips on picture models, **Try on a photo** for detectors (`DetectionTrialCard`).
  - Editor: photo clip › **Remove background** (`AiEditActions.removeBackground`, `MediaLibrary.addGenerated`, `ReplaceEdits`).
  - Tests: local JVM `VisionModelsTest`, `ModelDetectorTest`, `ModelImportTest` pass; Robolectric `AiStudioTest` (new picture-model test), `EditorAiTest` (Remove background only on photos); emulator `VisionJobsTest` (real MediaPipe models and photos, downloaded by CI with SHA-256 checks).
- **Milestone 7 Part B (speech tools in the editor), merged in PR #22; TESTED on CI (CI run 48918161270 (commit 724d9a6, 0.7.1-m7b): unit 777 tests, 774 passed, 0 failed, 3 skipped; emulator 55 tests, 53 passed, 0 failed, 2 skipped).** User doc: [docs/AI.md](docs/AI.md) "AI tools in the editor". Design: DECISIONS.md 2026-12-12 "Milestone 7 Part B: how the speech tools work".
  - Pure model: `ai/SpeechText.kt` (tokens → words → caption cues), `ai/Silences.kt` (pauses, cut), `ai/SpeechAudio.kt` (48 kHz stereo → 16 kHz mono), `timeline/CaptionEdits.kt`, `timeline/CleanedSoundEdits.kt`, `Clip.wordTimes` (schema 13, `Migrations.v12ToV13`), `MeasuredWordTiming`; new `AiJob`s FindSpeech, Transcribe, Speak, Denoise.
  - Engine: `ai/runtime/SpeechJobs.kt` (decodes with `AudioClipReader`, writes results and WAVs via temp + rename); `:ai:runtime` now depends on `:engine:audio`.
  - Render: subtitle layers pass word times to `AnimatedTextDrawer` (`TextPlan`, `Compositor`), one path for preview and export.
  - Editor: `AiEditActions`, `AiTools.kt` (tools only when models exist, Cut pauses suggestion level, progress strip with Cancel); `EditorViewModel` takes `AiClient`.
  - Tests: local JVM `SpeechPartBTest`, `CaptionEditsTest`, `CleanedSoundEditsTest`, `SpeechAudioTest`, `ManifestV13Test` (all of `:core:model` and `:core:project` pass locally, 458 tests); Robolectric `EditorAiTest` (2) passed; emulator `SpeechJobsTest` passed: speech found at 0.39–6.21 s of the test recording, transcribed in 1.16 s ("After early nightfall the yellow lamps would light up…"), cleaned copy 6 625 000 µs of 6 625 000 µs.
- **Milestone 7 Part A (AI engine and model manager), merged in PR #21; TESTED on CI (CI run 48901517958 (commit 981dd63, 0.7.0-m7a): build job green, unit 762 tests, 759 passed, 0 failed, 3 skipped; emulator 54 tests, 52 passed, 0 failed, 2 skipped).** User doc: [docs/AI.md](docs/AI.md). Design: DECISIONS.md 2026-12-11 from "Milestone 7 in three parts" (engine process, sherpa-onnx from its GitHub release, how models are recognised and stored, CPU only for speech).
  - Pure model (`:core:model`, package `ai`): `AiModels.kt` (manifest, tasks, roles), `ModelDetector`, `ModelChecks`, `AiJobs.kt` (jobs and events sent as JSON).
  - Storage (`:core:project`, package `ai`): `ModelStore` (`files/models/<id>/model.json`, atomic commit and removal), `ModelImport` (archives via Commons Compress, SHA-256 on the way, zip-slip safe, free-space checks, Cancel).
  - New modules: `:ai:speech` (sherpa-onnx 2.0.4 AAR from GitHub releases, SHA-256 checked; `SherpaModels` builds configs per family), `:ai:runtime` (`AiService` in process `:ai`, `ModelHost`, `ModelJobs`, `AiClient`), `:feature:ai` (`AiStudioScreen`, `AiStudioViewModel`).
  - App: bottom navigation "AI"; `VeditApplication` only logs in the `:ai` process; APK carries arm64-v8a only, native libraries compressed. Settings › AI (threads, precision).
  - CI: the emulator job downloads Silero VAD, GTCRN and Moonshine tiny (SHA-256 checked) as `:ai:runtime` test assets and runs `AiEngineTest`.
- **Milestone 6** merged in PRs #18 and #19 (details in DEVELOPMENT_STATUS.md).

## CI status

- Milestone 8 Part B2 (this branch): run 48977307903 (98c5729): build job green; emulator 63 tests, 60 passed, 1 failed, 2 skipped. `ReverseVideoTest.aPartIsReversedWithItsSound` passed (frames 49 down to 10 exactly, sound head rms 0.29 vs tail 0.12); `aSilentVideoIsReversedWithoutSound` failed: "the video decoder stopped producing frames" after the group that reached the file's end (a flush after end of stream left the decoder silent). Next commit restarted the decoder after end of stream; run 48981325939 (36b22dd): same failure. Next commit: the decoder is never flushed straight after start() (that drops the codec-specific data), and a stall now reports the group, frames, samples in and out.
- Milestone 8 Part B1 (this branch): run 48964815372 (f1d82ee): `:feature:effects` Robolectric `EffectsStudioTest.everyGroupListsItsEffectsWithLargeTilesDescriptionsAndSettings` failed with CalledFromWrongThreadException: `CyclingFrames` (`:core:ui`) wrote its frame index after resuming from a background delay, and the test's frame clock ran a recomposition on that background thread. Fixed in 1468bc6: the background clock posts each step to the main thread. Run 48965785538 (1468bc6): build job green; emulator 60 tests, 57 passed, 1 failed, 2 skipped: `RampRenderTest` saw preview and export agree at every sampled frame, but in the ramp's 200% parts both showed one source frame earlier than the integral says (frame 10 for source 0.467 s). The test now also renders each source time on its own (a 100% clip starting there) and a constant 200% clip, to tell a ramp error from the renderer's own frame choice. Run 48968999386 (4f88cb1): the ramp matched the source time rendered on its own at all 10 sampled times, in preview and export; a constant 200% clip showed the same one-frame-early reading at the same source times (0.467 s and 0.933 s showed fixture frames 10 and 22, not 11 and 23, while 1.4 s and 1.867 s were exact). So it is not the ramp; the test now asserts ramp = renderer exactly and the integral coarsely (2 frames), and the early frames are listed under open problems. CI run 48972317619 (commit c481d8b, 0.8.1-m8b): unit 822 tests, 819 passed, 0 failed, 3 skipped; emulator 60 tests, 58 passed, 0 failed, 2 skipped; APK 54,771,242 bytes on `debug-latest`.
- Milestone 8 Part A (merged in PR #24): push run 48959493027 (2acbbb2) failed to compile `:ai:runtime` (`VideoCapabilities` is nullable); fixed in f8725b9. Run 48959840453 (f8725b9): everything compiled; Robolectric `EditorVisualTest.maskLevelAddsInvertsAndRemovesAMask` failed (the Mask level did not redraw after an edit: Compose skipped it); fixed in 2a53062 by drawing it from the toolbar's timeline. CI run 48961017560 (commit 2a53062, 0.8.0-m8a): unit 800 tests, 797 passed, 0 failed, 3 skipped; emulator 59 tests, 57 passed, 0 failed, 2 skipped; APK 54,740,686 bytes on `debug-latest`. On the emulator `VisionJobsTest` cut out a 30-frame 360×448 video in 1.69 s (55% kept, matte corners 0, centre 255).
- Part C: CI run 48953787444 (commit 435fac7, 0.7.2-m7c): unit 780 tests, 777 passed, 0 failed, 3 skipped; emulator 56 tests, 54 passed, 0 failed, 2 skipped. APK 54,687,722 bytes. Run 48949128684 (437faa5) failed to compile `:feature:ai` (`matchParentSize` imported as a top-level function; it is a `BoxScope` member). Fixed in the next commit. The emulator job now also downloads three MediaPipe models and two photos for `VisionJobsTest`.
- Workflow: `.github/workflows/android.yml` (build job on every push; emulator job on workflow_dispatch). The emulator job now also runs `:ai:runtime:connectedDebugAndroidTest` with downloaded test models; log filter adds `AiEngineTest`, `AiService`, `ModelHost`, `ModelJobs`.
- Part B: CI run 48918161270 (commit 724d9a6, 0.7.1-m7b): unit 777 tests, 774 passed, 0 failed, 3 skipped; emulator 55 tests, 53 passed, 0 failed, 2 skipped. Run 48914749788 (856ac25) had failed to compile `:feature:editor` (a helper name clash, fixed in 724d9a6).
- `main` (0.6.1-m6b): green, run 48885547256 on the PR #19 branch: unit 735 tests, 732 passed, 3 skipped; emulator 52 tests, 50 passed, 2 skipped (details in DEVELOPMENT_STATUS.md).
- This branch: CI run 48901517958 (commit 981dd63, 0.7.0-m7a): build job green, unit 762 tests, 759 passed, 0 failed, 3 skipped; emulator 54 tests, 52 passed, 0 failed, 2 skipped. On the emulator Moonshine tiny heard "After early nightfall, the yellow lamps would light up here and there…" (archive imported in 23.4 s, loads in 0.7 s, 146.2 MB measured), Silero VAD found the speech after a second of silence (sample 22112), GTCRN cleaned the recording; through the engine process: import, duplicate refusal, verify, rename and remove pass, and a fake model ends the engine process (an ONNX Runtime abort) while the app gets a readable failure. Earlier red runs (48896512573, 48897732423, 48899058953) were a build-script import, a return type and a test expectation, all fixed.

## Open problems

- Masks are not animated by keyframes yet (VID-12 note).
- Whether MediaPipe's GPU delegate works on the GT 50 Pro's Mali-G720 is unknown until the owner's phone check; the app keeps a model on the CPU if it doesn't.
- A model whose files make the native library abort ends the AI process during import; the app reports it and the model's entry keeps the "last load didn't finish" note for the owner to remove.
- Read aloud (AI-08) has no automated run with a real text-to-speech model (none in CI).
- From Milestone 6: the export queue (EXP-14) has no automated end-to-end test; a real HEVC export has not been observed (emulator limit). A 4K export with effects has never run.
- LUT files live in the app's LUT library, not in `.vedit` archives.
- Phone checks still open for Milestones 5 to 7 and now 8 Parts A, B1 and B2: DEVELOPMENT_STATUS.md.
- On the emulator, at some source times the renderer showed the fixture frame before the one whose start time had passed (constant 200% and ramps alike, `RampRenderTest` log, run 48968999386). Not yet traced: it may be the fixture's encoder, the grey reading, or frame choice in `VideoClipDecoder.frameAt`. Worth a check on the phone (DEVELOPMENT_STATUS.md).
- Speed ramps can't be keyframed with other properties in one graph; they have their own points (VID-14).

## Roadmap and working rules (owner, 2026-12-11)

- **Order:** Milestone 5 is merged; Milestones 6 to 9 in order (table in [FEATURES.md](FEATURES.md) "Milestones"): 6 export, proxies, performance; 7 offline AI (AI Studio appears); 8 advanced (masks, speed ramps, reverse, stabilization, tracking); 9 release (full test pass, docs, licensing review, completion report). TXT-13 (effect-heavy text animations) stays postponed until after Milestone 9.
- **Autonomous merge rule:** the owner authorized Claude (2026-12-11) to merge each finished milestone part into `main` by itself, but only when CI is fully green: the push build job and the emulator job (run by workflow_dispatch). Never merge on red or partial CI; never skip or disable a test to get green. If `main` moved, merge it into the branch and re-run CI first. Report each merge to the owner. One milestone (or milestone part) per PR.
- **Backlog after Milestone 9 (owner request 2026-12-11, not before):**
  1. Many more text animations: In, Out and Loop sets (includes TXT-13), plus more effects and transitions, all in the one render path with preview/export parity tests.
  2. Alight Motion-style keyframe animation with an easing curve graph. Extend the existing keyframe system (KF-01..KF-08: `Clip.keyframes`, `BezierCurve`, the curve editor), do not build a second one. Wanted: a pure Kotlin engine in `:core:model` (no Android imports) used by both preview and export through `Compositor.renderFrame`; per-property tracks for position X/Y, scale X/Y, rotation and opacity with add, update, move and delete; a cubic-bezier solver (Newton-Raphson with bisection fallback) that allows y overshoot (KF-02 currently clamps control points to 0..1, so this changes it and needs a manifest migration); presets Linear, Ease in, Ease out, Ease in-out, Overshoot; a layer evaluator that binary-searches the surrounding keyframes and returns one transform state; a Compose Canvas graph editor (grid, live curve, preset chips, two handles with x kept in 0..1). The owner's spec says `timestampMs`; timeline times are locked to `Long` microseconds (CLAUDE.md "Time"), so the engine takes microseconds and any milliseconds stay at the UI edge.
- The owner asked that everything stays smooth on the GT 50 Pro; Milestone 6 (proxies, thermal, memory, benchmarks) is where that is measured.

## Next steps

1. Get CI fully green on Part B2 (push build plus dispatched emulator job), open its PR, merge.
2. Milestone 8 Part C: VID-13 scene detection, AUD-15 beats to markers, AUD-16 align recordings, TL-07 group tracks.
3. Part D: VID-16 stabilization, VID-18 tracking, AI-12 smart reframe. Part E: the rest (EXP-15 MOV is locked out of scope: BLOCKED).
