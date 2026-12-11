# HANDOFF.md — start here

_Last updated: 2026-12-11 13:45 UTC, on branch `claude/project-thread-8jefzm` (Milestone 5 Part B, transitions and presets, first push)._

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
| `main` | `0.5.0-m5a` (versionCode 15) | Milestone 5 Part A, merged (PR #14), CI green. Not yet checked by the owner on the phone. |
| `claude/project-thread-8jefzm` | `0.5.0-m5b` (versionCode 16) | Milestone 5 Part B: transitions (FX-08..FX-10) and presets (FX-11). Pushed to run CI; no PR yet. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Milestone 5 Part B (transitions, presets):** FX-08..FX-11 written, status IN PROGRESS until CI builds and tests them. 16 transitions in 4 tabs, centred on the cut, timeline length kept, edge frame held where a clip has no footage past the cut (owner decision 2026-12-11). Sound crossfade in the shared mixer. Effect and transition presets in `fx-presets.json`. Manifest schema v11 (`Track.transitions`). Details: docs/TRANSITIONS.md, DECISIONS.md (2026-12-11 entries), FEATURES.md rows FX-08..FX-11.
- **Checked locally (no Android SDK here, so only the pure-Kotlin parts):** `:core:model`, `:core:project`, the mixer (`engine/audio` mix and dsp) and the render planner (`engine/render` plan, transition shader) were compiled and their unit tests run with a stand-alone Gradle build outside the repo: all passed, including the new `TransitionsTest`, `TransitionAudioTest`, `PresetEditsTest`, `TransitionsDocFileTest`, `ManifestV11Test`, `FxPresetStoreTest`, `TransitionMixTest`, `TransitionPlanTest`, `TransitionShaderTest` (shader compiled with glslangValidator 15.1). The Android modules (Compositor, editor UI, `EditorTransitionsTest`, emulator `TransitionsRenderTest`) have not been compiled yet: CI is the first build.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch).
- **This branch:** run 48789688808 (23ba5f3): all app code compiled; a test typo stopped the build. Run 48791942560 (f506903): 112 editor tests, 2 failed in `EditorTransitionsTest`: the settings area didn't recompose after a change of transition (it only took the stable view model; now it takes the transition), and a test scrolled to a button outside a scroll container. Both fixed in the next commit, result not seen yet.
- `main` (0.5.0-m5a): green (run 48777153070: unit 611 passed, 1 skipped; emulator 31 passed, 1 skipped).

## Open problems

- Part B unit and emulator tests have not run on Android yet (see above).
- Milestone 5 Part A has not been checked by the owner on the phone (checklist in DEVELOPMENT_STATUS.md). A Part A phone bug takes priority over Part B.
- RGB Split's export parity (37.82 dB YUV) is about 6 dB below the next lowest effect; check on the phone.
- A 4K export with effects or transitions has never run (the emulator can't encode 4K).
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Get the Part B build green on CI (build job), then run the emulator job by hand (workflow_dispatch) for `TransitionsRenderTest`; set FX-08..FX-11 to TESTED with the run number.
2. Ask the owner before opening the PR into `main`.
3. Owner: phone checklist for Parts A and B (DEVELOPMENT_STATUS.md, "Exact next step").
4. Then Part C: colour (COL-01..COL-08, PRV-09, VID-11).

## Read next, in this order

1. [CLAUDE.md](CLAUDE.md): rules, locked decisions, how to work, the report format.
2. [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md): detailed status, build and test results, known gaps.
3. [FEATURES.md](FEATURES.md): every feature with its milestone and status.
4. [DECISIONS.md](DECISIONS.md), [DEPENDENCIES.md](DEPENDENCIES.md), [docs/](docs/) (BUILD, INSTALL, EDITOR, EFFECTS, TRANSITIONS, TEXT_ANIMATIONS).
