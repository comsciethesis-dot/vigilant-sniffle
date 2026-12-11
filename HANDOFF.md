# HANDOFF.md — start here

_Last updated: 2026-12-11 23:05 UTC, on branch `claude/project-thread-ln1zm6` (docs only: Milestone 6 complete, CI results recorded after PR #19 merged)._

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
| `main` | `0.6.1-m6b` (versionCode 20) | Milestone 6 complete: Part A preview performance (PR #18) and Part B export options (PR #19), both merged 2026-12-11 on fully green CI. Not yet checked on the phone. |
| `claude/project-thread-ln1zm6` | `0.6.1-m6b` | Docs only: FEATURES.md statuses and CI results for Milestone 6. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 6 Part B (export options), merged in PR #19 (CI run 48885547256 green).** User doc: [docs/EXPORT.md](docs/EXPORT.md); owner-run tests: [docs/BENCHMARK.md](docs/BENCHMARK.md); design: DECISIONS.md 2026-12-11 "HEVC bitrates", "Ranges, sound alone, queue and history", "Copy media into project".
  - Options model: `core/model/ExportOptions.kt` (`VideoCodec`, `ExportFormat`, `ExportRangeKind`); planning: `ExportPlanner.plan(..., selection)`, `plan/ExportRanges.kt`, HEVC share in `ExportBitrates`; encoders per codec: `EncoderSupport`, `EncoderChoice.limits`.
  - Encoding: `Exporter` (range offset for picture, sound and loudness), `SoundExport.kt` (M4A via `MuxerSink` audio-only, WAV via `WavWriter`), `GallerySave` (Music/ for sound).
  - Queue and history: `ExportJobs` (queue, `next`, `remove`), `ExportService` (runs the queue in one service, records every ending), `ExportHistoryStore` + `core/model/export/ExportHistory.kt`.
  - UI: `ExportSetupForm` (Make, Part, Codec, encoder limits, Add to queue), `ExportQueueHistory.kt`, `ExportSheet`; Settings › Export defaults › Codec.
  - MED-16: `core/model/media/MediaCopies.kt`, `MediaLibrary.copyIntoProject`, `ProjectStore.mediaDir` + `Recordings.relocateCopies`, editor `MediaCopyActions` (menu item, progress badge).
  - Tests: listed in DEVELOPMENT_STATUS.md "Milestone 6 Part B".
- **Milestone 6 Part A (preview performance)** merged in PR #18 (0.6.0-m6a). Details: [docs/PERFORMANCE.md](docs/PERFORMANCE.md), DEVELOPMENT_STATUS.md.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push; emulator job only on workflow_dispatch). Since PR #19 the build step compiles first, stops the Kotlin compile daemon, then runs unit tests (run 48883405714 ran the runner out of memory otherwise).
- `main` (0.6.1-m6b): green, run 48885547256 on the PR #19 branch: unit 735 tests, 732 passed, 3 skipped; emulator 52 tests, 50 passed, 2 skipped (the 4K export, and HEVC: the emulator's HEVC encoder stops at 512×512). Measured: 10-minute export, video and audio both 600 000 000 µs, picture and tone 1 µs apart; range tone at 499 999 µs (500 000 expected); WAV onset at sample 72 000 exactly; multi-track parity 49.0–50.8 dB.
- Part A: run 48865365671 (unit 720, 717 passed, 3 skipped; emulator 44, 43 passed, 1 skipped).

## Open problems

- The export queue (EXP-14) has no automated end-to-end test. A real HEVC export has not been observed (emulator limit). This environment has no Android SDK.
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

1. Milestone 7 (offline AI) when the coordinator starts it, branched from `main`.
2. Owner's phone checks: DEVELOPMENT_STATUS.md lists for Milestone 6 Parts A and B, colour and the transition follow-ups; QA-03 and QA-05 in docs/BENCHMARK.md.
