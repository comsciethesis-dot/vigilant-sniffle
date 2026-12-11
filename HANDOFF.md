# HANDOFF.md — start here

_Last updated: 2026-12-11 16:40 UTC, on branch `claude/project-thread-5fs6nx` (Milestone 5 Part C, colour, first push, CI not yet run)._

This is the short entry point for any AI (or person) picking up VEDIT Studio. It says where things stand right now and points to the files that hold the detail. Do not copy their content here; link to it.

**Every commit must update this file** (see CLAUDE.md, "Files you keep up to date"). Change the date line and every section that the commit makes out of date.

## Read next, in this order

1. [CLAUDE.md](CLAUDE.md): rules, locked decisions, how to work, the report format.
2. [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md): detailed status, build and test results, known gaps.
3. [FEATURES.md](FEATURES.md): every feature with its milestone and status.
4. [DECISIONS.md](DECISIONS.md), [DEPENDENCIES.md](DEPENDENCIES.md), [docs/](docs/) (BUILD, INSTALL, EDITOR, EFFECTS, TRANSITIONS, TEXT_ANIMATIONS).

## Branches and version

| Branch | Version | State |
|---|---|---|
| `main` | `0.5.0-m5b` (versionCode 16) | Milestone 5 Parts A and B merged (PR #14, PR #15); the owner checked both on the phone (2026-12-11). |
| `claude/project-thread-5fs6nx` | `0.5.0-m5c` (versionCode 17) | Milestone 5 Part C: colour (COL-01..COL-08, PRV-09, VID-11, KF-05 colour). In progress; waiting for CI. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part C (colour), in progress:** Adjust and Chroma key are effect clips (`ColorDefs`, not in the effects library), drawn by `ColorRenderer` inside `Compositor.renderFrame`. Grade maths in `ColorMath` (CPU reference the shader follows), curves (`ToneCurve`), `.cube` LUTs (`CubeLut`, library `LutStore` in app storage), 14 built-in filters (`ColorPresets`), before/after (`ColorEdits.withoutGrading`, preview only). Manifest schema v12 (`VideoEffect.lutId`, `Migrations.v11ToV12`). Editor: Filters and Adjust in the main toolbar, Filters/Adjust/Chroma key on a picture clip, colour panel with Filters, Adjust, HSL, Curves, Wheels and LUT tabs and a hold-to-compare button. `Compositor.kt` split (`CompositorChains.kt`), now 382 lines.
- Local runs (JVM modules only, no Android SDK here): `:core:model:test` and `:core:project:test` all passed; colour shaders compile with glslangValidator.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch). The emulator log filter now includes `ColorRenderTest`.
- **This branch:** first push; CI not run yet.
- `main` (0.5.0-m5b): green (run 48799006558).

## Open problems

- Part C has not compiled on CI yet (Android modules can't build here).
- A 4K export with effects, transitions or colour has never run (the emulator can't encode 4K).
- LUT files live in the app's LUT library, not in `.vedit` archives; a restored project on a fresh install reports its LUT missing until it is imported again.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Get CI green on this branch (build job, then the emulator job by workflow_dispatch, which runs `ColorRenderTest`).
2. Update FEATURES.md, DEVELOPMENT_STATUS.md, DECISIONS.md and docs (COLOR.md, EDITOR.md) with the results.
3. Open the PR into `main` and merge it once both jobs are green (owner's standing approval, 2026-12-11).
