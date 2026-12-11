# HANDOFF.md — start here

_Last updated: 2026-12-11 14:55 UTC, on branch `claude/project-thread-8jefzm` (Milestone 5 Part B, transitions and presets, CI green, PR #15 open)._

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
| `main` | `0.5.0-m5a` (versionCode 15) | Milestone 5 Part A, merged (PR #14), CI green. Not yet checked by the owner on the phone. |
| `claude/project-thread-8jefzm` | `0.5.0-m5b` (versionCode 16) | Milestone 5 Part B: transitions (FX-08..FX-10) and presets (FX-11). CI green (run 48799006558); PR #15 into `main` open, waiting for the owner to merge. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part B (transitions, presets):** FX-08..FX-11 TESTED on CI (run 48799006558). 16 transitions in 4 tabs, centred on the cut, timeline length kept, edge frame held where a clip has no footage past the cut (owner decision 2026-12-11). Sound crossfade in the shared mixer. Effect and transition presets in `fx-presets.json`. Manifest schema v11 (`Track.transitions`). Details: docs/TRANSITIONS.md, DECISIONS.md (2026-12-11 entries), FEATURES.md rows FX-08..FX-11.
- **Fixed on CI:** a test typo; a real panel bug (the transition settings area didn't recompose after a change of transition, because it only took the stable view model; it now takes the transition); two test clicks on buttons outside scroll containers.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch).
- **This branch: green.** Run 48799006558 (workflow_dispatch, a94646f): build job 645 unit tests, 643 passed, 0 failed, 2 skipped (almost certainly the two glslang shader tests, which need a tool the runner lacks); manifest policy and APK gate passed; `debug-latest` now holds 0.5.0-m5b (28 521 249 bytes, SHA-256 99e5db13…). Emulator job: 34 tests, 33 passed, 0 failed, 1 skipped (the 4K export, as in Part A); the two new `TransitionsRenderTest` tests passed. Their dB figures weren't printed because the workflow's logcat filter lacks the tag; added for the next run.
- `main` (0.5.0-m5a): green (run 48777153070: unit 611 passed, 1 skipped; emulator 31 passed, 1 skipped).

## Open problems

- Part B has not been checked on the phone. `Compositor.kt` is ~477 lines, above the ~400 guideline; split it before Part C adds colour.
- Milestone 5 Part A has not been checked by the owner on the phone (checklist in DEVELOPMENT_STATUS.md). A Part A phone bug takes priority over Part B.
- RGB Split's export parity (37.82 dB YUV) is about 6 dB below the next lowest effect; check on the phone.
- A 4K export with effects or transitions has never run (the emulator can't encode 4K).
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Owner: merge PR #15 (https://github.com/comsciethesis-dot/vigilant-sniffle/pull/15) when ready.
2. Owner: phone checklist for Parts A and B (DEVELOPMENT_STATUS.md, "Exact next step").
3. Then Part C: colour (COL-01..COL-08, PRV-09, VID-11); split `Compositor.kt` first.
