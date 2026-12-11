# HANDOFF.md — start here

_Last updated: 2026-12-11 23:59 UTC, on branch `claude/project-thread-o6tq6h` (Milestone 7 Part A, AI engine and model manager, 0.7.0-m7a: first CI build pending)._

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
| `main` | `0.6.1-m6b` (versionCode 20) | Milestones 1 to 6 merged (Milestone 6 Part B in PR #19, 2026-12-11; PR #20 records its CI results). |
| `claude/project-thread-o6tq6h` | `0.7.0-m7a` (versionCode 21) | Milestone 7 Part A: AI engine, model manager, AI Studio, Settings › AI (AI-01, AI-02, AI-09 speech, UI-08, SET-07). Branched from `main` 873405e. CI pending. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 7 Part A (AI engine and model manager), IMPLEMENTED, CI pending.** User doc: [docs/AI.md](docs/AI.md). Design: DECISIONS.md 2026-12-11 from "Milestone 7 in three parts" (engine process, sherpa-onnx from its GitHub release, how models are recognised and stored, CPU only for speech).
  - Pure model (`:core:model`, package `ai`): `AiModels.kt` (manifest, tasks, roles), `ModelDetector`, `ModelChecks`, `AiJobs.kt` (jobs and events sent as JSON).
  - Storage (`:core:project`, package `ai`): `ModelStore` (`files/models/<id>/model.json`, atomic commit and removal), `ModelImport` (archives via Commons Compress, SHA-256 on the way, zip-slip safe, free-space checks, Cancel).
  - New modules: `:ai:speech` (sherpa-onnx 2.0.4 AAR from GitHub releases, SHA-256 checked; `SherpaModels` builds configs per family), `:ai:runtime` (`AiService` in process `:ai`, `ModelHost`, `ModelJobs`, `AiClient`), `:feature:ai` (`AiStudioScreen`, `AiStudioViewModel`).
  - App: bottom navigation "AI"; `VeditApplication` only logs in the `:ai` process; APK carries arm64-v8a only, native libraries compressed. Settings › AI (threads, precision).
  - CI: the emulator job downloads Silero VAD, GTCRN and Moonshine tiny (SHA-256 checked) as `:ai:runtime` test assets and runs `AiEngineTest`.
- **Milestone 6** merged in PRs #18 and #19 (details in DEVELOPMENT_STATUS.md).

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push; emulator job on workflow_dispatch). The emulator job now also runs `:ai:runtime:connectedDebugAndroidTest` with downloaded test models; log filter adds `AiEngineTest`, `AiService`, `ModelHost`, `ModelJobs`.
- `main` (0.6.1-m6b): green on the PR #19 branch (see DEVELOPMENT_STATUS.md).
- This branch: run 48896512573 stopped at configuration: `:ai:speech/build.gradle.kts` used `java.security` where `java` means the Java extension (fixed with an import). Run 48897732423: everything up to `:feature:ai` compiled; `AiClient`'s methods returned `Handler.post`'s Boolean where AI Studio's actions expect Unit (fixed). Run 48899058953: APK built; `AiStudioTest.modelsAreListedByTaskWithTheirChecksAndActions` expected the cards in the wrong order (the screen lists tasks in their own order, speech to text first); the expectation is fixed. Re-run pending. Local JVM runs (no Android SDK here): `ModelDetectorTest` 9/9, `ModelChecksTest` 6/6, `AiWireTest` 1/1, `ModelImportTest` 8/8; a real Moonshine archive (107 MB) imported locally in 10 s; `SherpaModels` compiled against the real sherpa-onnx 2.0.4 classes.

## Open problems

- Part A has not been built with the Android SDK yet; CI is the first build.
- Imported models can't be used by any tool until Part B (speech tools in the editor).
- Earlier phone checks still open: colour, transition follow-ups, Milestone 6 Parts A and B, QA-03/QA-05 (DEVELOPMENT_STATUS.md).
- A 4K export with effects, transitions or colour has never run (the emulator can't encode 4K).
- LUT files live in the app's LUT library, not in `.vedit` archives.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Roadmap and working rules (owner, 2026-12-11)

- **Order:** Milestone 5 is merged; Milestones 6 to 9 in order (table in [FEATURES.md](FEATURES.md) "Milestones"): 6 export, proxies, performance; 7 offline AI (AI Studio appears); 8 advanced (masks, speed ramps, reverse, stabilization, tracking); 9 release (full test pass, docs, licensing review, completion report). TXT-13 (effect-heavy text animations) stays postponed until after Milestone 9.
- **Autonomous merge rule:** the owner authorized Claude (2026-12-11) to merge each finished milestone part into `main` by itself, but only when CI is fully green: the push build job and the emulator job (run by workflow_dispatch). Never merge on red or partial CI; never skip or disable a test to get green. If `main` moved, merge it into the branch and re-run CI first. Report each merge to the owner. One milestone (or milestone part) per PR.
- **Backlog after Milestone 9 (owner request 2026-12-11, not before):**
  1. Many more text animations: In, Out and Loop sets (includes TXT-13), plus more effects and transitions, all in the one render path with preview/export parity tests.
  2. Alight Motion-style keyframe animation with an easing curve graph. Extend the existing keyframe system (KF-01..KF-08: `Clip.keyframes`, `BezierCurve`, the curve editor), do not build a second one. Wanted: a pure Kotlin engine in `:core:model` (no Android imports) used by both preview and export through `Compositor.renderFrame`; per-property tracks for position X/Y, scale X/Y, rotation and opacity with add, update, move and delete; a cubic-bezier solver (Newton-Raphson with bisection fallback) that allows y overshoot (KF-02 currently clamps control points to 0..1, so this changes it and needs a manifest migration); presets Linear, Ease in, Ease out, Ease in-out, Overshoot; a layer evaluator that binary-searches the surrounding keyframes and returns one transform state; a Compose Canvas graph editor (grid, live curve, preset chips, two handles with x kept in 0..1). The owner's spec says `timestampMs`; timeline times are locked to `Long` microseconds (CLAUDE.md "Time"), so the engine takes microseconds and any milliseconds stay at the UI edge.
- The owner asked that everything stays smooth on the GT 50 Pro; Milestone 6 (proxies, thermal, memory, benchmarks) is where that is measured.

## Next steps

1. Get Part A green on CI (push build, then the emulator job by workflow_dispatch), fix, open the PR and merge on fully green CI.
2. Part B: captions (AI-03, replacing the letter-share `WordTimingSource` estimate with recognised word times), silence detection with cut suggestions (AI-04), text to speech into an audio clip (AI-08), noise reduction (AI-10), all as `AiJob`s in the engine.
3. Part C: MediaPipe picture tools (AI-05, AI-06, AI-07) and the GPU choice (AI-09).
