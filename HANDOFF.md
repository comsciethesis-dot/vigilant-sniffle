# HANDOFF.md — start here

_Last updated: 2026-12-11 18:00 UTC, on branch `claude/project-thread-5fs6nx` (Milestone 5 Part C, colour, 0.5.2-m5c; `main` with PR #16 merged in; LUT texture fix, CI re-run pending)._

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
| `claude/project-thread-5fs6nx` | `0.5.2-m5c` (versionCode 18) | Milestone 5 Part C: colour (COL-01..COL-08, PRV-09, VID-11, KF-05 colour). `main` merged in; waiting for CI. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part C (colour), in progress:** Adjust and Chroma key are effect clips (`ColorDefs`, not in the effects library), drawn by `ColorRenderer` inside `Compositor.renderFrame`. Grade maths in `ColorMath` (CPU reference the shader follows), curves (`ToneCurve`), `.cube` LUTs (`CubeLut`, library `LutStore` in app storage), 14 built-in filters (`ColorPresets`), before/after (`ColorEdits.withoutGrading`, preview only). Manifest schema v12 (`VideoEffect.lutId`, `Migrations.v11ToV12`). Editor: Filters and Adjust in the main toolbar, Filters/Adjust/Chroma key on a picture clip, colour panel with Filters, Adjust, HSL, Curves, Wheels and LUT tabs and a hold-to-compare button. Details: docs/COLOR.md.
- `main` merged in after PR #16 (transition follow-ups: split clips, preview hold, cut button; see docs/TRANSITIONS.md). Version moved to 0.5.2-m5c, versionCode 18 (DECISIONS.md). `Compositor.kt` is 396 lines after the merge (`CompositorChains.kt` holds the effect and transition chains).
- Local runs (JVM modules only, no Android SDK here): `:core:model:test` and `:core:project:test` all passed; colour shaders compile with glslangValidator.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch). The emulator log filter includes `ColorRenderTest`.
- **This branch, before the merge:** run 48823215740 (commit 9dcbe0e): build job green, 691 unit tests, 688 passed, 0 failed, 3 skipped. Emulator job red on `ColorRenderTest.renderFrameMatchesTheCpuReferenceOnEveryPatch`.
- Run 48831268820 (commit 664ec4c, test logs every patch, input taken from the GPU's ungraded frame): build green; emulator 37 tests, 35 passed, 1 failed, 1 skipped. Every patch was off, by up to 212/255, with hues rotated in a pattern that changes with the colour; the input was exact (0/255 drawn difference). Diagnosis: the LUT's RGB16F 3D texture upload was misread (texel stride), so this commit uploads RGBA16F. The test now also checks the LUT alone and the grade without the LUT (`eachPartOfTheGradeMatchesTheCpuReference`); the log tail is 800 lines.
- `main` (0.5.1-m5b): green (run 48822184241 on the PR branch).

## Open problems

- The colour GPU-vs-CPU mismatch above: the LUT texture fix is not yet confirmed by CI.
- A 4K export with effects, transitions or colour has never run (the emulator can't encode 4K).
- LUT files live in the app's LUT library, not in `.vedit` archives; a restored project on a fresh install reports its LUT missing until it is imported again.
- The transition follow-ups (PR #16) haven't been checked on the phone.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Get both CI jobs green on the merged branch (fix the dark-patch difference from the per-patch log; do not loosen the limit without evidence, log any change in DECISIONS.md).
2. Set FEATURES.md statuses to TESTED from the green run and update DEVELOPMENT_STATUS.md.
3. Open the PR into `main` and merge it once both jobs are green (owner's standing approval, 2026-12-11).
4. Owner: phone check of the transition follow-ups and of colour (list in DEVELOPMENT_STATUS.md "Exact next step").
