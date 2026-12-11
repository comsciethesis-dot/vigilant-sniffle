# HANDOFF.md — start here

_Last updated: 2026-12-11 12:45 UTC, on branch `claude/project-thread-ujxipc` (fuoghn at 4386991, plus this file and the Milestone 5 Part A status update)._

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
| `claude/project-thread-fuoghn` | `0.5.0-m5a` (versionCode 15) | Milestone 5 Part A code and the RGB Split parity fix (4386991). CI green. |
| `claude/project-thread-ujxipc` | same as above | fuoghn plus HANDOFF.md, the CLAUDE.md rule and the Part A status update. The PR into main comes from this branch. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part A (effects):** FX-01..FX-07, KF-05, UI-07 are TESTED (CI run 48777153070). 52 effects in `EffectRegistry`, Effects tracks with Apply to, effect passes inside `Compositor.renderFrame`, editor Effects panel, Effects Studio section, manifest schema v10. Details: FEATURES.md rows FX-01..FX-07, docs/EFFECTS.md, DEVELOPMENT_STATUS.md.
- **Last commits:** 4386991 judges effect export parity in YUV 4:2:0 (RGB Split's colour fringes are lost to the encoder's chroma subsampling); then FEATURES.md and DEVELOPMENT_STATUS.md updated for 0.5.0-m5a.

## CI status

- Workflow: `.github/workflows/android.yml` (build job: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job: instrumented tests on API 36).
- **Run 48777153070** (workflow_dispatch, commit 4386991): **both jobs success.** Unit tests 612: 611 passed, 0 failed, 1 skipped (almost certainly the glslang shader check; no `glslangValidator` on the runner). Emulator 32: 31 passed, 0 failed, 1 skipped (the 4K export; the emulator's H.264 encoder stops at 2048×2048). `debug-latest` holds 0.5.0-m5a, 28 422 945 bytes, SHA-256 ce4d294efee8a47c….
- Later commits are docs only (`[skip ci]`).
- Check the latest: `gh api 'repos/comsciethesis-dot/vigilant-sniffle/actions/runs?branch=claude/project-thread-ujxipc&per_page=5'`.

## Open problems

- Milestone 5 Part A has not been checked by the owner on the phone (checklist in DEVELOPMENT_STATUS.md, "Exact next step").
- RGB Split's export parity (37.82 dB YUV) is about 6 dB below the next lowest effect; a small sub-pixel mismatch can't be ruled out. Check on the phone.
- A 4K export with effects has never run (emulator can't encode 4K).
- Known gaps carried from earlier milestones: see "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Owner reviews and merges the Part A PR into main, then works through the Part A phone checklist with 0.5.0-m5a from `debug-latest`.
2. Then Milestone 5 Part B: transitions (FX-08..FX-10) and presets (FX-11), all NOT STARTED. Part C: colour (COL-01..COL-08, PRV-09, VID-11). See DEVELOPMENT_STATUS.md, "What remains for Milestone 5".
