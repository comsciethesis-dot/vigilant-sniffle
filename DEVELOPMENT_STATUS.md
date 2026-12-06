# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-06, end of Milestone 1 session._

## Where work stopped

Milestone 1 (Foundation) code is complete: every M1 MUST and SHOULD in FEATURES.md is IMPLEMENTED or TESTED. Milestone 2 has not been started.

## What builds

- Local, this session: `./gradlew assembleDebug testDebugUnitTest :core:model:test :core:project:test` succeeded (JDK 21, SDK platform 37.2, build-tools 37.0.0).
- Unit tests, run locally:
  - JVM tests: 58 run, 0 failed (core:model 9, core:project 35, core:data 2, engine:media 10, feature:media 2).
  - buildSrc ManifestPolicyTest: 4 run, 0 failed.
- The APK is signed with the project keystore (SHA-256 C6:4D:5D:27…AD:7F).
- CI: run https://github.com/comsciethesis-dot/vigilant-sniffle/actions/runs/47704546487 was in progress at the time of this commit; see the `debug-latest` release notes for its result.

## What isn't verified

- No owner report yet, so nothing is VERIFIED.
- Instrumented tests (`:engine:media`, `:feature:media`) need an emulator. This container has no KVM, so they run only in CI; see the CI line above.
- The UI has not been exercised on a device or emulator in this session. The screens compile, but nobody has looked at them yet.

## Known gaps

- Project search (PRJ-09) has no automated test; sort and recents do.
- `SettingsScreen` uses a deprecated `Slider` overload (compiler warning only).

## Exact next step

1. Owner: install `vedit-studio-debug.apk` from the `debug-latest` release and work through the checklist in the M1 report. Report the results.
2. Fix anything the owner reports, then start Milestone 2:
   - PRJ-13: migration v1 → v2 adding the timeline (the first real migration, with a fixture test).
   - `:core:model` timeline and edit operations.
   - `:engine:render` compositor.
   - Preview and 1080p export.
