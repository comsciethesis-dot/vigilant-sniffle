# Feature completion report (QA-08)

Where VEDIT Studio stands at the end of Milestone 9 (release), counted from [FEATURES.md](../FEATURES.md). The tables below are checked by `FeatureReportTest` in `:core:model`, which fails when they no longer match FEATURES.md. After changing a status, regenerate them with `WRITE_COMPLETION_TABLES=1 ./gradlew :core:model:test --tests '*FeatureReportTest'` and paste `core/model/build/completion-tables.md` over the tables here.

What the statuses mean is in [CLAUDE.md](../CLAUDE.md) ("Statuses"). In short: **VERIFIED** the owner confirmed it on the GT 50 Pro; **TESTED** automated tests ran and passed on CI; **IMPLEMENTED** it builds and is reachable in the app, checked by hand or on the phone only; **BLOCKED** it can't be built as specified (the reason is in FEATURES.md); **DROPPED** the owner decided against it.

## Milestones

| M | Milestone | Merged in |
|---|---|---|
| 1 | Foundation | PR #1 |
| 2 | Core editor and render pipeline | PRs #2 to #5 |
| 3 | Layers, text, keyframes | PRs #6 to #11 |
| 4 | Audio | PRs #12 and #13 |
| 5 | Effects, transitions, colour | PRs #14 to #17 |
| 6 | Export, proxies, performance | PRs #18 to #20 |
| 7 | Offline AI | PRs #21 to #23 |
| 8 | Advanced | PRs #24 to #29 |
| 9 | Release: accessibility, docs, licences, this report | PR #30 (Part A) and Part B |

## Totals

<!-- tables:start -->
| Status | Features |
|---|---|
| VERIFIED | 86 |
| TESTED | 84 |
| IMPLEMENTED | 36 |
| IN PROGRESS | 3 |
| NOT STARTED | 5 |
| BLOCKED | 5 |
| DROPPED | 1 |
| **Total** | **220** |

| Milestone | VERIFIED | TESTED | IMPLEMENTED | IN PROGRESS | NOT STARTED | BLOCKED | DROPPED |
|---|---|---|---|---|---|---|---|
| 1 | 22 | 6 | 22 | 0 | 0 | 0 | 0 |
| 2 | 21 | 19 | 4 | 1 | 0 | 0 | 0 |
| 3 | 21 | 9 | 1 | 0 | 4 | 0 | 0 |
| 4 | 10 | 4 | 0 | 0 | 0 | 0 | 0 |
| 5 | 12 | 11 | 0 | 0 | 0 | 0 | 0 |
| 6 | 0 | 13 | 3 | 2 | 0 | 0 | 0 |
| 7 | 0 | 9 | 2 | 0 | 0 | 0 | 0 |
| 8 | 0 | 11 | 1 | 0 | 0 | 5 | 0 |
| 9 | 0 | 1 | 3 | 0 | 0 | 0 | 1 |
| 7 → 8 | 0 | 1 | 0 | 0 | 0 | 0 | 0 |
| every | 0 | 0 | 0 | 0 | 1 | 0 | 0 |

| ID | Feature | M | Priority | Status |
|---|---|---|---|---|
| AI-11 | Voice isolation from music | 8 | STRETCH | BLOCKED |
| AI-15 | Subtitle translation with a local model | 8 | STRETCH | BLOCKED |
| AI-16 | Script assistance with a local language model | 8 | STRETCH | BLOCKED |
| EXP-15 | MOV container | 8 | STRETCH | BLOCKED |
| VID-17 | Optical-flow frame interpolation | 8 | STRETCH | BLOCKED |
| PRV-04 | Loop playback and preview playback speed | 2 | SHOULD | IN PROGRESS |
| QA-03 | Large-file test: 10-minute 4K source | 6 | MUST | IN PROGRESS |
| QA-05 | Benchmark on the GT 50 Pro with a report template | 6 | MUST | IN PROGRESS |
| PRJ-20 | Project templates | 3 | SHOULD | NOT STARTED |
| QA-01 | Owner runs each milestone's phone checklist in airplane mode | every | MUST | NOT STARTED |
| TL-06 | Collapse tracks | 3 | SHOULD | NOT STARTED |
| TL-15 | Group and ungroup clips | 3 | SHOULD | NOT STARTED |
| TXT-13 | Text animations, effect-heavy set (88 presets, M3 Part E) | 3 | MUST | NOT STARTED |
| SET-08 | Language | 9 | SHOULD | DROPPED |
<!-- tables:end -->

## What is still open, and why

- **BLOCKED (5):** VID-17 optical-flow interpolation, AI-11 voice isolation, AI-15 subtitle translation, AI-16 script assistance: the allowed AI runtimes (sherpa-onnx, MediaPipe Tasks) have no model for them; each needs the owner to choose another runtime or model. EXP-15 MOV: MediaMuxer can't write MOV and MOV export is out of scope under the locked rendering decisions.
- **Owner-run (QA-01, QA-03, QA-05):** the phone checklist in airplane mode, the 10-minute 4K test and the benchmark need the GT 50 Pro; procedures are in [BENCHMARK.md](BENCHMARK.md) and the checks in [DEVELOPMENT_STATUS.md](../DEVELOPMENT_STATUS.md).
- **Postponed by the owner:** TXT-13, the effect-heavy text animation set (2026-12-09), now first in the post-Milestone 9 backlog.
- **Optional (SHOULD) items not built:** PRJ-20 project templates, TL-06 collapse tracks, TL-15 group clips, the speed half of PRV-04. None is needed for a milestone to count as done.
- **DROPPED:** SET-08 language setting (owner, 2026-12-12: English only).

## Tests

Every push runs the unit tests (JVM and Robolectric) on GitHub Actions; the emulator tests (API 36) run when the workflow is started by hand, and both must be green before a merge. The latest totals are in [HANDOFF.md](../HANDOFF.md) and in the notes of the `debug-latest` release.
