# HANDOFF.md — start here

_Last updated: 2026-12-11 12:00 UTC, on branch `claude/project-thread-f43dtp` (based on `claude/project-thread-fuoghn` at 4386991)._

This is the short entry point for any AI (or person) picking up VEDIT Studio. It says where things stand right now and points to the files that hold the detail. Do not copy their content here; link to it.

**Every commit must update this file** (see CLAUDE.md, "Files you keep up to date"). Change the date line and every section that the commit makes out of date.

## Read next, in this order

1. [CLAUDE.md](CLAUDE.md): rules, locked decisions, how to work, the report format.
2. [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md): detailed status, build and test results, known gaps.
3. [FEATURES.md](FEATURES.md): every feature with its milestone and status.
4. [DECISIONS.md](DECISIONS.md), [DEPENDENCIES.md](DEPENDENCIES.md), [docs/](docs/) (BUILD, INSTALL, EDITOR, EFFECTS, TEXT_ANIMATIONS).

## Branches and version

| Branch | Version | State |
|---|---|---|
| `main` | `0.4.0-m4b` (versionCode 14) | Milestone 4 Part B, merged (PR #13). Owner verified Part B on the GT 50 Pro, 2026-12-09. |
| `claude/project-thread-fuoghn` | `0.5.0-m5a` (versionCode 15) | Milestone 5 Part A (effects). Not merged to main, no PR yet. Holds the code. |
| `claude/project-thread-f43dtp` | same as above | fuoghn plus this file and the CLAUDE.md rule. To be folded into the Milestone 5 branch. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part A (effects):** FX-01..FX-07, KF-05, UI-07 are IMPLEMENTED (not yet TESTED). 52 effects in `EffectRegistry`, Effects tracks with Apply to, effect passes inside `Compositor.renderFrame`, editor Effects panel, Effects Studio section, manifest schema v10. Details: FEATURES.md rows FX-01..FX-07, docs/EFFECTS.md.
- **Last commits (fuoghn):** fixes to the emulator effect-parity test (`EffectsRenderTest`). The newest, 4386991, judges export parity in YUV 4:2:0 because RGB Split's colour fringes are lost to the encoder's chroma subsampling.

## CI status

- Workflow: `.github/workflows/android.yml` (build job: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job: instrumented tests on API 36).
- **Run 48777153070** (workflow_dispatch, commit 4386991): **in progress** at the time of writing. The push run for the same commit (48777104201) was cancelled in its favour.
- Last fully green run: 48292694806 on main's Part B code (build 557/557, emulator 29/29).
- Check the latest: `gh api 'repos/comsciethesis-dot/vigilant-sniffle/actions/runs?branch=claude/project-thread-fuoghn&per_page=5'`.

## Open problems

- Whether the RGB Split parity fix passes on the emulator is not known until run 48777153070 finishes.
- DEVELOPMENT_STATUS.md on the Milestone 5 branch still describes Milestone 4 Part B (last updated 2026-12-09). It needs a Milestone 5 Part A section with the CI results once they are in.
- Milestone 5 Part A has not been checked by the owner on the phone.
- Known gaps carried from earlier milestones: see "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Wait for run 48777153070. If the emulator job fails, fix the named test and re-run only that.
2. When green: set FX-01..FX-07, KF-05, UI-07 to TESTED with the run number, update DEVELOPMENT_STATUS.md, update this file.
3. Open a PR from the Milestone 5 branch to main (ask the owner first) and send the owner the Part A phone checklist.
4. Then Milestone 5 Part B: transitions (FX-08..FX-10) and presets (FX-11), all NOT STARTED.
