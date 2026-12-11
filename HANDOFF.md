# HANDOFF.md — start here

_Last updated: 2026-12-11 17:10 UTC, on branch `claude/project-thread-5fs6nx` (Milestone 5 Part C, colour; build job green, one emulator colour test red and being diagnosed)._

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
| `main` | `0.5.0-m5b` (versionCode 16) | Milestone 5 Parts A and B merged (PR #14, PR #15); the owner checked both on the phone (2026-12-11). |
| `claude/project-thread-5fs6nx` | `0.5.0-m5c` (versionCode 17) | Milestone 5 Part C: colour (COL-01..COL-08, PRV-09, VID-11, KF-05 colour). In progress; build green, emulator job has one red colour test. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part C (colour), in progress:** Adjust and Chroma key are effect clips (`ColorDefs`, not in the effects library), drawn by `ColorRenderer` inside `Compositor.renderFrame`. Grade maths in `ColorMath` (CPU reference the shader follows), curves (`ToneCurve`), `.cube` LUTs (`CubeLut`, library `LutStore` in app storage), 14 built-in filters (`ColorPresets`), before/after (`ColorEdits.withoutGrading`, preview only). Manifest schema v12 (`VideoEffect.lutId`, `Migrations.v11ToV12`). Editor: Filters and Adjust in the main toolbar, Filters/Adjust/Chroma key on a picture clip, colour panel with Filters, Adjust, HSL, Curves, Wheels and LUT tabs and a hold-to-compare button. `Compositor.kt` split (`CompositorChains.kt`), now 382 lines.
- Local runs (JVM modules only, no Android SDK here): `:core:model:test` and `:core:project:test` all passed; colour shaders compile with glslangValidator.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch). The emulator log filter now includes `ColorRenderTest`.
- **This branch:** run 48823215740 (workflow_dispatch, commit 9dcbe0e). Build job green: 691 unit tests, 688 passed, 0 failed, 3 skipped; APK 0.5.0-m5c (versionCode 17) on `debug-latest`. Emulator job red: 37 tests, 35 passed, 1 failed, 1 skipped. The failure is `ColorRenderTest.renderFrameMatchesTheCpuReferenceOnEveryPatch`: patch #202020 GPU differs from ColorMath by 4.84/255 (limit 4). The other colour tests passed (export PSNR 44.57 dB YUV, keyframed exposure, chroma key).
- The next commit changes that test to feed ColorMath the GPU's own ungraded pixel (so file decode differences don't count) and to log every patch before asserting, then re-runs the emulator job.
- `main` (0.5.0-m5b): green (run 48799006558).

## Open problems

- `renderFrameMatchesTheCpuReferenceOnEveryPatch` failed on a dark patch (4.84/255). Cause not confirmed yet: the input pixel may differ after decode, or the shader may lose precision in the dark range.
- A 4K export with effects, transitions or colour has never run (the emulator can't encode 4K).
- LUT files live in the app's LUT library, not in `.vedit` archives; a restored project on a fresh install reports its LUT missing until it is imported again.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Read the per-patch log of the re-run emulator job and fix the cause of the dark-patch difference (do not loosen the limit without evidence; log any change in DECISIONS.md).
2. Set FEATURES.md statuses to TESTED from the green run and update DEVELOPMENT_STATUS.md.
3. Open the PR into `main` and merge it once both jobs are green (owner's standing approval, 2026-12-11).
