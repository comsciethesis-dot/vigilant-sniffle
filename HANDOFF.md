# HANDOFF.md — start here

_Last updated: 2026-12-11 19:30 UTC, on branch `claude/project-thread-5fs6nx` (Milestone 5 Part C, colour, 0.5.2-m5c: CI fully green, PR into `main` next)._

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
| `main` | `0.5.1-m5b` (versionCode 17) | Milestone 5 Parts A and B (VERIFIED by the owner 2026-12-11) plus the transition follow-ups (PR #16, not yet checked on the phone). |
| `claude/project-thread-5fs6nx` | `0.5.2-m5c` (versionCode 18) | Milestone 5 Part C: colour (COL-01..COL-08, PRV-09, VID-11, KF-05 colour). `main` merged in; CI green (run 48849308964); PR into `main` being merged. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part C (colour), complete and TESTED:** Adjust and Chroma key are effect clips (`ColorDefs`, not in the effects library), drawn by `ColorRenderer` inside `Compositor.renderFrame`. Grade maths in `ColorMath` (CPU reference the shader follows), curves (`ToneCurve`), `.cube` LUTs (`CubeLut`, library `LutStore` in app storage), 14 built-in filters (`ColorPresets`), before/after (`ColorEdits.withoutGrading`, preview only). Manifest schema v12 (`VideoEffect.lutId`, `Migrations.v11ToV12`). Editor: Filters and Adjust in the main toolbar, Filters/Adjust/Chroma key on a picture clip, colour panel with Filters, Adjust, HSL, Curves, Wheels and LUT tabs and a hold-to-compare button. Details: docs/COLOR.md.
- `main` merged in after PR #16 (transition follow-ups: split clips, preview hold, cut button; see docs/TRANSITIONS.md). Version moved to 0.5.2-m5c, versionCode 18 (DECISIONS.md). `Compositor.kt` is 396 lines after the merge (`CompositorChains.kt` holds the effect and transition chains).
- Local runs (JVM modules only, no Android SDK here): `:core:model:test` and `:core:project:test` all passed; colour shaders compile with glslangValidator.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch). The emulator log filter includes `ColorRenderTest`.
- **This branch, before the merge:** run 48823215740 (commit 9dcbe0e): build job green, 691 unit tests, 688 passed, 0 failed, 3 skipped. Emulator job red on `ColorRenderTest.renderFrameMatchesTheCpuReferenceOnEveryPatch`.
- Run 48831268820 (commit 664ec4c): emulator red, every patch off by up to 212/255 with hues rotated; input exact.
- Run 48840133397: LUT alone matched (0.50/255), the grade without LUT did not (up to 229/255): the HSL band lookup.
- **Run 48849308964 (commit 90d4704), fully green.** Build job: 701 unit tests, 698 passed, 0 failed, 3 skipped; APK 0.5.2-m5c on `debug-latest` (SHA-256 952c7d05…). Emulator: 38 tests, 37 passed, 0 failed, 1 skipped (4K export). `ColorRenderTest` GPU vs ColorMath worst 0.54/255 (full grade; LUT, HSL, wheels, curves, sliders alone ≤ 0.51); export parity YUV 44.42–44.60 dB; keyframed exposure 14.28 dB apart; chroma key correct.
- `main` (0.5.1-m5b): green (run 48822184241 on the PR branch).

## Open problems

- Colour hasn't been checked on the phone yet (owner checklist in DEVELOPMENT_STATUS.md).
- A 4K export with effects, transitions or colour has never run (the emulator can't encode 4K).
- LUT files live in the app's LUT library, not in `.vedit` archives; a restored project on a fresh install reports its LUT missing until it is imported again.
- The transition follow-ups (PR #16) haven't been checked on the phone.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Roadmap and working rules (owner, 2026-12-11)

- **Order:** finish Milestone 5 (Part C colour, this branch), then Milestones 6 to 9 in order (table in [FEATURES.md](FEATURES.md) "Milestones"): 6 export, proxies, performance; 7 offline AI (AI Studio appears); 8 advanced (masks, speed ramps, reverse, stabilization, tracking); 9 release (full test pass, docs, licensing review, completion report). TXT-13 (effect-heavy text animations) stays postponed until after Milestone 9.
- **Autonomous merge rule:** the owner authorized Claude (2026-12-11) to merge each finished milestone part into `main` by itself, but only when CI is fully green: the push build job and the emulator job (run by workflow_dispatch). Never merge on red or partial CI; never skip or disable a test to get green. If `main` moved, merge it into the branch and re-run CI first. Report each merge to the owner. One milestone (or milestone part) per PR.
- **Backlog after Milestone 9 (owner request 2026-12-11, not before):**
  1. Many more text animations: In, Out and Loop sets (includes TXT-13), plus more effects and transitions, all in the one render path with preview/export parity tests.
  2. Alight Motion-style keyframe animation with an easing curve graph. Extend the existing keyframe system (KF-01..KF-08: `Clip.keyframes`, `BezierCurve`, the curve editor), do not build a second one. Wanted: a pure Kotlin engine in `:core:model` (no Android imports) used by both preview and export through `Compositor.renderFrame`; per-property tracks for position X/Y, scale X/Y, rotation and opacity with add, update, move and delete; a cubic-bezier solver (Newton-Raphson with bisection fallback) that allows y overshoot (KF-02 currently clamps control points to 0..1, so this changes it and needs a manifest migration); presets Linear, Ease in, Ease out, Ease in-out, Overshoot; a layer evaluator that binary-searches the surrounding keyframes and returns one transform state; a Compose Canvas graph editor (grid, live curve, preset chips, two handles with x kept in 0..1). The owner's spec says `timestampMs`; timeline times are locked to `Long` microseconds (CLAUDE.md "Time"), so the engine takes microseconds and any milliseconds stay at the UI edge.
- The owner asked that everything stays smooth on the GT 50 Pro; Milestone 6 (proxies, thermal, memory, benchmarks) is where that is measured.

## Next steps

1. Merge the Part C PR into `main` once this commit's push build is green (owner's standing approval, 2026-12-11).
2. Start Milestone 6 (export, proxies, performance) from `main` in a new branch.
3. Owner: phone check of the transition follow-ups and of colour (list in DEVELOPMENT_STATUS.md "Exact next step").
