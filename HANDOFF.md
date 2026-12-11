# HANDOFF.md — start here

_Last updated: 2026-12-11 21:00 UTC, on branch `claude/project-thread-ln1zm6` (Milestone 6 Part B, export options, 0.6.1-m6b: CI memory fix pushed, CI pending)._

This is the short entry point for any AI (or person) picking up VEDIT Studio. It says where things stand right now and points to the files that hold the detail. Do not copy their content here; link to it.

**Every commit must update this file** (see CLAUDE.md, "Files you keep up to date"). Change the date line and every section that the commit makes out of date.

## Read next, in this order

1. [CLAUDE.md](CLAUDE.md): rules, locked decisions, how to work, the report format.
2. [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md): detailed status, build and test results, known gaps.
3. [FEATURES.md](FEATURES.md): every feature with its milestone and status.
4. [DECISIONS.md](DECISIONS.md), [DEPENDENCIES.md](DEPENDENCIES.md), [docs/](docs/) (BUILD, INSTALL, EDITOR, EFFECTS, TRANSITIONS, TEXT_ANIMATIONS, COLOR, PERFORMANCE, EXPORT, BENCHMARK).

## Branches and version

| Branch | Version | State |
|---|---|---|
| `main` | `0.6.0-m6a` (versionCode 19) | Milestone 5 complete, plus Milestone 6 Part A, preview performance (PR #18, merged 2026-12-11 on fully green CI). Part A, colour and the transition follow-ups not yet checked on the phone. |
| `claude/project-thread-ln1zm6` | `0.6.1-m6b` (versionCode 20) | Milestone 6 Part B: export options (EXP-08, EXP-10..EXP-14), copy media into project (MED-16), codec default (SET-06), drift test (AUD-14), multi-track parity (QA-02); QA-03/QA-05 owner-run. Restarted from `main` after PR #18. CI pending. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 6 Part B (export options), IMPLEMENTED, CI pending.** User doc: [docs/EXPORT.md](docs/EXPORT.md); owner-run tests: [docs/BENCHMARK.md](docs/BENCHMARK.md); design: DECISIONS.md 2026-12-11 "HEVC bitrates", "Ranges, sound alone, queue and history", "Copy media into project".
  - Options model: `core/model/ExportOptions.kt` (`VideoCodec`, `ExportFormat`, `ExportRangeKind`); planning: `ExportPlanner.plan(..., selection)`, `plan/ExportRanges.kt`, HEVC share in `ExportBitrates`; encoders per codec: `EncoderSupport`, `EncoderChoice.limits`.
  - Encoding: `Exporter` (range offset for picture, sound and loudness), `SoundExport.kt` (M4A via `MuxerSink` audio-only, WAV via `WavWriter`), `GallerySave` (Music/ for sound).
  - Queue and history: `ExportJobs` (queue, `next`, `remove`), `ExportService` (runs the queue in one service, records every ending), `ExportHistoryStore` + `core/model/export/ExportHistory.kt`.
  - UI: `ExportSetupForm` (Make, Part, Codec, encoder limits, Add to queue), `ExportQueueHistory.kt`, `ExportSheet`; Settings › Export defaults › Codec.
  - MED-16: `core/model/media/MediaCopies.kt`, `MediaLibrary.copyIntoProject`, `ProjectStore.mediaDir` + `Recordings.relocateCopies`, editor `MediaCopyActions` (menu item, progress badge).
  - Tests: listed in DEVELOPMENT_STATUS.md "Milestone 6 Part B".
- **Milestone 6 Part A (preview performance)** merged in PR #18 (0.6.0-m6a). Details: [docs/PERFORMANCE.md](docs/PERFORMANCE.md), DEVELOPMENT_STATUS.md.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch). The emulator log filter now includes `PerformanceRenderTest` and `ProxyMaker`.
- `main` (0.6.0-m6a): green, run 48865365671 on the PR #18 branch (unit 720 tests, 717 passed, 3 skipped; emulator 44 tests, 43 passed, 1 skipped).
- This branch (Part B): run 48873100932 failed to compile (`VideoEncoder` parameter shadowing; fixed). Run 48874037280: build green, unit 735 tests, 732 passed, 3 skipped; emulator 52 tests, 48 passed, 2 skipped, 2 failed. Both failures were the test's own picture check: it read the centre pixel, and the photo fixture has a white disc in the centre, so the photo already counted as "white". The measured values were right: range tone at 499 999 µs (500 000 expected), WAV onset at sample 72 000 exactly, 10-minute export 18 000 frames, video and audio both 600 000 000 µs, tone at 598 499 999 µs (598 500 000 expected), multi-track PSNR 49.0–50.8 dB. The check now reads a corner quadrant. HEVC was skipped: the emulator's only HEVC encoder stops at 512×512. Run 48883405714 (same unit-test code as the green run before it): the runner's memory watchdog stopped an editor test JVM at 471 MB free, with the Kotlin compile daemon still holding about 1.8 GB. The build step now compiles first, stops the Kotlin daemon, then runs the unit tests. Re-run pending. The emulator log filter now includes `ExportPartBTest`, `MultiTrackParityTest` and `SoundExport`.

## Open problems

- Part B is not built yet: this environment has no Android SDK; CI is the first build. The export queue has no automated end-to-end test.
- Colour, the transition follow-ups, Part A and Part B haven't been checked on the phone (lists in DEVELOPMENT_STATUS.md); QA-03 and QA-05 need the owner (docs/BENCHMARK.md).
- A 4K export with effects, transitions or colour has never run (the emulator can't encode 4K).
- LUT files live in the app's LUT library, not in `.vedit` archives; a restored project on a fresh install reports its LUT missing until it is imported again.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Roadmap and working rules (owner, 2026-12-11)

- **Order:** Milestone 5 is merged; Milestones 6 to 9 in order (table in [FEATURES.md](FEATURES.md) "Milestones"): 6 export, proxies, performance; 7 offline AI (AI Studio appears); 8 advanced (masks, speed ramps, reverse, stabilization, tracking); 9 release (full test pass, docs, licensing review, completion report). TXT-13 (effect-heavy text animations) stays postponed until after Milestone 9.
- **Autonomous merge rule:** the owner authorized Claude (2026-12-11) to merge each finished milestone part into `main` by itself, but only when CI is fully green: the push build job and the emulator job (run by workflow_dispatch). Never merge on red or partial CI; never skip or disable a test to get green. If `main` moved, merge it into the branch and re-run CI first. Report each merge to the owner. One milestone (or milestone part) per PR.
- **Backlog after Milestone 9 (owner request 2026-12-11, not before):**
  1. Many more text animations: In, Out and Loop sets (includes TXT-13), plus more effects and transitions, all in the one render path with preview/export parity tests.
  2. Alight Motion-style keyframe animation with an easing curve graph. Extend the existing keyframe system (KF-01..KF-08: `Clip.keyframes`, `BezierCurve`, the curve editor), do not build a second one. Wanted: a pure Kotlin engine in `:core:model` (no Android imports) used by both preview and export through `Compositor.renderFrame`; per-property tracks for position X/Y, scale X/Y, rotation and opacity with add, update, move and delete; a cubic-bezier solver (Newton-Raphson with bisection fallback) that allows y overshoot (KF-02 currently clamps control points to 0..1, so this changes it and needs a manifest migration); presets Linear, Ease in, Ease out, Ease in-out, Overshoot; a layer evaluator that binary-searches the surrounding keyframes and returns one transform state; a Compose Canvas graph editor (grid, live curve, preset chips, two handles with x kept in 0..1). The owner's spec says `timestampMs`; timeline times are locked to `Long` microseconds (CLAUDE.md "Time"), so the engine takes microseconds and any milliseconds stay at the UI edge.
- The owner asked that everything stays smooth on the GT 50 Pro; Milestone 6 (proxies, thermal, memory, benchmarks) is where that is measured.

## Next steps

1. Get Part B fully green on CI (push build, then the emulator job by workflow_dispatch), fix what fails, merge into `main` (owner's standing authorization).
2. Then tell the coordinator Milestone 6 is merged so Milestone 7 (offline AI) can start.
