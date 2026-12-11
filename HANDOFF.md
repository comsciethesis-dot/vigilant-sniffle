# HANDOFF.md — start here

_Last updated: 2026-12-11 16:55 UTC, on branch `claude/project-thread-8jefzm` (transition follow-ups 0.5.1-m5b, CI green; PR #16 being merged by Claude under the owner's standing authorization)._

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
| `main` | `0.5.0-m5b` (versionCode 16) | Milestone 5 Parts A and B, merged (PR #14, PR #15), CI green (run 48806864476). Checked by the owner on the GT 50 Pro, 2026-12-11. |
| `claude/project-thread-8jefzm` | `0.5.1-m5b` (versionCode 17) | The owner's phone results (status files) plus three transition follow-ups the owner asked for: split clips, smoother 4K preview, a cut button on the timeline. PR #16 into `main`; CI green (run 48822184241); merged on green CI under the owner's authorization of 2026-12-11. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Transition follow-ups (owner request 2026-12-11), FX-08 TESTED on CI run 48822184241:**
  - Split clips: on a cut inside one continuous video each side plays its own frames at half speed (`Transitions.continuous`, `Transitions.sideSourceUs`, used by `FramePlanner.plan` and `upcoming`); the sound runs on unbroken (`TransitionAudio` skips such cuts); the panel says so (`TransitionActions.CONTINUOUS_NOTE`).
  - Smoother 4K preview: during preview playback, an over-budget transition holds one side still (`plan/TransitionHold.kt`, `Compositor.holdTransitions`, set by `PreviewRenderer` while playing); badge "Transition preview simplified · export is full". Export unchanged.
  - Cut button: a white button on every cut between touching pictures (`CutButtons`, `Hit.OnCut`, `TransitionActions.openAt`); hidden next to a selected clip.
  - CI run 48822184241 (2f1231e): build 655 unit tests, 653 passed, 0 failed, 2 skipped (glslang checks); APK 0.5.1-m5b, 28 537 629 bytes, SHA-256 09a7624b…, on `debug-latest`. Emulator 34 tests, 33 passed, 1 skipped (4K export). `TransitionsRenderTest` now logs its figures: all 16 transitions 99 dB (identical) before and after, 4.6–10.2 dB from either picture midway; export parity for six, YUV 47.67–51.31 dB.

- **Owner's phone check, 2026-12-11, 0.5.0-m5b on the GT 50 Pro:** Part A and Part B checklists passed ("all goods"). FX-01..FX-11, KF-05 and UI-07 set VERIFIED in FEATURES.md. 4K export re-checked: a 21 s 4K 60 fps Standard export of real video was 2160×3840, 171.8 MB (about 65 Mbps against the 68 Mbps target); a still-photo 4K export was only 4.7 MB because the encoder spends few bits on a picture that doesn't change (no constant-bitrate mode is set, by design).
- **Found on the phone (not fixed, deferred by the owner):** on a cut inside one continuous video (a split clip), both sides of the transition show the same frame, because each side uses footage past its edge (the keep-length design). Crossfade, Dissolve, Wipe, Clock Wipe, Circle, Slide and Push are then invisible; Fade, the dips, Zoom, Spin, Blur and Glitch still show. Between different videos all transitions work (owner confirmed Clock Wipe).
- **Milestone 5 Part B (transitions, presets):** merged in PR #15. Details: docs/TRANSITIONS.md, DECISIONS.md (2026-12-11 entries), DEVELOPMENT_STATUS.md.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch).
- `main` (0.5.0-m5b): green. Run 48806864476 (merge of PR #15): 645 unit tests, 643 passed, 0 failed, 2 skipped. Emulator on run 48799006558 (same code): 34 tests, 33 passed, 1 skipped (4K export). `debug-latest` holds 0.5.0-m5b (28 521 249 bytes, SHA-256 99e5db13…).
- This branch: green (run 48822184241, see Latest work). This status commit only changes docs.

## Open problems

- The three transition follow-ups pass CI but haven't been checked on the phone. The emulator has no test for a split or for the preview hold (both are covered by unit tests: `SplitTransitionTest`, `TransitionHoldTest`).
- `Compositor.kt` is ~491 lines, above the ~400 guideline. Part C (colour) is being built in a separate thread at the same time and will touch it; split it there, and expect a small merge in `Compositor.kt`, `FEATURES.md`, `HANDOFF.md` and the version code.
- Earlier Part A CI on `main` (run 48784523365) failed once on `EffectsStudioTest.everyGroupListsItsEffectsWithLargeTilesDescriptionsAndSettings` (CalledFromWrongThreadException while the runner was low on memory); it passed in the five runs since. Watch for it.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Owner: on the phone, try Clock Wipe on a split clip, a transition between two 4K 60 fps videos (smooth, grey badge), and the white button on a cut.
2. Part C (colour) continues in its own thread; it merges `main` (with these changes) before its own merge.
