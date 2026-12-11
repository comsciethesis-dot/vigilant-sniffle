# HANDOFF.md — start here

_Last updated: 2026-12-11 16:00 UTC, on branch `claude/project-thread-8jefzm` (restarted from `main` 4588562 after PR #15 merged; owner's phone results recorded, no code change)._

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
| `claude/project-thread-8jefzm` | `0.5.0-m5b` | Status-file update only: the owner's phone results (VERIFIED rows). Small PR into `main`. |

The version lives in `app/build.gradle.kts` (`versionCode`, `versionName`). Same debug keystore for every build.

## Latest work

- **Owner's phone check, 2026-12-11, 0.5.0-m5b on the GT 50 Pro:** Part A and Part B checklists passed ("all goods"). FX-01..FX-11, KF-05 and UI-07 set VERIFIED in FEATURES.md. 4K export re-checked: a 21 s 4K 60 fps Standard export of real video was 2160×3840, 171.8 MB (about 65 Mbps against the 68 Mbps target); a still-photo 4K export was only 4.7 MB because the encoder spends few bits on a picture that doesn't change (no constant-bitrate mode is set, by design).
- **Found on the phone (not fixed, deferred by the owner):** on a cut inside one continuous video (a split clip), both sides of the transition show the same frame, because each side uses footage past its edge (the keep-length design). Crossfade, Dissolve, Wipe, Clock Wipe, Circle, Slide and Push are then invisible; Fade, the dips, Zoom, Spin, Blur and Glitch still show. Between different videos all transitions work (owner confirmed Clock Wipe).
- **Milestone 5 Part B (transitions, presets):** merged in PR #15. Details: docs/TRANSITIONS.md, DECISIONS.md (2026-12-11 entries), DEVELOPMENT_STATUS.md.

## CI status

- Workflow: `.github/workflows/android.yml` (build job on every push: `assembleDebug testDebugUnitTest`, manifest policy, APK gate, `debug-latest` release; emulator job only on workflow_dispatch).
- `main` (0.5.0-m5b): green. Run 48806864476 (merge of PR #15): 645 unit tests, 643 passed, 0 failed, 2 skipped. Emulator on run 48799006558 (same code): 34 tests, 33 passed, 1 skipped (4K export). `debug-latest` holds 0.5.0-m5b (28 521 249 bytes, SHA-256 99e5db13…).
- This branch: status files only; CI result for it not seen yet.

## Open problems

- **Split-clip transitions** (see Latest work): shape transitions show nothing on a cut inside one continuous video. Proposed fix: on such a cut, each side uses its own frames (A its last frames, B its first) so the pictures differ; length kept. Deferred by the owner, 2026-12-11; don't build it without asking.
- **Preview stutters during a transition with 4K 60 fps sources** ("Preview can't keep up" seen in the owner's recording): two 4K decoders plus the transition pass. Export is unaffected. Possible fix: decode 4K sources at a smaller size for preview. Not started.
- **The Transition tool is hard to find:** it is the last button of the clip toolbar. Proposed: a tappable mark between touching clips on the timeline that opens the panel. Not started; ask the owner.
- `Compositor.kt` is ~477 lines, above the ~400 guideline; split it before Part C adds colour.
- Earlier Part A CI on `main` (run 48784523365) failed once on `EffectsStudioTest.everyGroupListsItsEffectsWithLargeTilesDescriptionsAndSettings` (CalledFromWrongThreadException while the runner was low on memory); it passed in the five runs since. Watch for it.
- Known gaps from earlier milestones: "Known gaps" in DEVELOPMENT_STATUS.md.

## Next steps

1. Owner: merge this branch's status PR.
2. Ask the owner which follow-up comes first: split-clip transitions, the 4K preview stutter, or the timeline mark for transitions; or go straight to Part C.
3. Part C: colour (COL-01..COL-08, PRV-09, VID-11); split `Compositor.kt` first.
