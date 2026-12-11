# HANDOFF.md — start here

_Last updated: 2026-12-11 21:10 UTC, on branch `claude/project-thread-ln1zm6` (Milestone 6 Part A, preview performance, 0.6.0-m6a: fix for the first CI run pushed, CI pending)._

This is the short entry point for any AI (or person) picking up VEDIT Studio. It says where things stand right now and points to the files that hold the detail. Do not copy their content here; link to it.

**Every commit must update this file** (see CLAUDE.md, "Files you keep up to date"). Change the date line and every section that the commit makes out of date.

## Read next, in this order

1. [CLAUDE.md](CLAUDE.md): rules, locked decisions, how to work, the report format.
2. [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md): detailed status, build and test results, known gaps.
3. [FEATURES.md](FEATURES.md): every feature with its milestone and status.
4. [DECISIONS.md](DECISIONS.md), [DEPENDENCIES.md](DEPENDENCIES.md), [docs/](docs/) (BUILD, INSTALL, EDITOR, EFFECTS, TRANSITIONS, TEXT_ANIMATIONS, COLOR).

## Branches and version

| Branch | Version | State |
|---|---|---|
| `main` | `0.5.2-m5c` (versionCode 18) | Milestone 5 complete: Parts A and B (VERIFIED 2026-12-11), transition follow-ups (PR #16) and Part C colour (PR #17); the last two not yet checked on the phone. |
| `claude/project-thread-ln1zm6` | `0.6.0-m6a` (versionCode 19) | Milestone 6 Part A: proxies (PRV-08), adaptive preview resolution (PRV-07), rendering status (PRV-10), heat (DEV-06), preview settings (SET-05), 500-clip test (TL-26), low-memory test (QA-04). Branched from `main` after PR #17. CI pending. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 6 Part A (preview performance), IMPLEMENTED, CI pending.** Plan and rules: DECISIONS.md 2026-12-11 entries from "Milestone 6 in two parts"; user doc: [docs/PERFORMANCE.md](docs/PERFORMANCE.md).
  - Proxies: `core/model/proxy/Proxies.kt` (sizes, bitrate, file name by fingerprint, Automatic rule), `engine/export/proxy/` (`ProxyMaker`, `ProxyJobs`, `ProxyService`), `engine/media/proxy/ProxyStore.kt`; the preview decodes them through `RenderProject.proxies` → `LayerSources` (damaged proxy → original); export clears them (`ExportController`).
  - Adaptive resolution: `Compositor.renderScale`, `plan/AdaptiveScale.kt`, `PreviewRenderer.setResolution`. Frame-layer choice moved to `FrameLayers.kt` (Compositor stays under 400 lines).
  - Heat: `core/model/perf/Performance.kt` (`ThermalPolicy`, `Heat`, `PreviewResolution`, `CodecPreference`), `engine/render/device/ThermalMonitor.kt`, export rests when warm (`Exporter`), proxies too.
  - Editor: `PerformanceActions` (settings → preview, automatic proxies, heat), `PerformanceBadges` (status label, heat, proxy progress), project menu › Make proxies. Settings: `PreviewSettings.kt`.
  - Tests: `ProxiesTest`, `ThermalPolicyTest`, `LargeTimelineTest`, `AdaptiveScaleTest`, `LargeTimelinePlanTest`, `RenderingStatusTest` (unit); `PerformanceRenderTest` (emulator, 6 tests). Local JVM runs (no Android SDK here): `:core:model` and the render/export plan tests all passed except the three doc-file tests, which only fail because the local harness runs outside the repo root.
- **Milestone 5 Part C (colour)** merged in PR #17 (0.5.2-m5c). Details: docs/COLOR.md.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch). The emulator log filter now includes `PerformanceRenderTest` and `ProxyMaker`.
- `main` (0.5.2-m5c): green, run 48849308964 on the PR #17 branch (build 701 unit tests, 698 passed, 3 skipped; emulator 38 tests, 37 passed, 1 skipped).
- This branch: run 48863380133 compiled everything but `:feature:editor:testDebugUnitTest` failed 95 of 121 tests, all with `RuntimeException: Thermal status listener failed to set` (Robolectric refuses `PowerManager.addThermalStatusListener`). Fixed: `ThermalMonitor.start` now treats a refused listener as "poll only" (the 10 s poll reads the status too). Re-run pending.

## Open problems

- Part A compiles on CI (run 48863380133); unit tests and the emulator job still have to pass. This environment has no Android SDK.
- Colour, the transition follow-ups and everything in Part A haven't been checked on the phone (list in DEVELOPMENT_STATUS.md).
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

1. Get Part A fully green on CI (push build, then the emulator job by workflow_dispatch), fix what fails, merge into `main` (owner's standing authorization).
2. Milestone 6 Part B: EXP-08 HEVC, EXP-10 hardware limits, EXP-11 history, EXP-12 range/clips, EXP-13 audio-only, EXP-14 queue, MED-16 copy into project, AUD-14 drift test, QA-02 multi-track parity, QA-03 large file, QA-05 benchmark report.
3. Then tell the coordinator so Milestone 7 can start.
