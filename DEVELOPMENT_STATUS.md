# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-06, end of Milestone 1 session._

## Corrections

- 2026-12-07: the Milestone 1 report said "TESTED (20)", but it listed 16 IDs, and FEATURES.md had 16 TESTED features. The 16 is right: INF-05, INF-06, PRJ-01, PRJ-03–PRJ-08, PRJ-10, PRJ-12, PRJ-14–PRJ-16, MED-06, MED-08. This session re-ran every one of those tests locally (58 JVM tests and 4 buildSrc tests, all passed). Of the 16, 9 are now VERIFIED from the owner's phone report. PRJ-10's note now says the test covers only which media item is chosen as the thumbnail.

## Where work stopped

Milestone 1 (Foundation) code is complete: every M1 MUST and SHOULD in FEATURES.md is IMPLEMENTED or TESTED. Milestone 2 has not been started.

## What builds

- Local, this session: `./gradlew assembleDebug testDebugUnitTest :core:model:test :core:project:test` succeeded (JDK 21, SDK platform 37.2, build-tools 37.0.0).
- Unit tests, run locally:
  - JVM tests: 58 run, 0 failed (core:model 9, core:project 35, core:data 2, engine:media 10, feature:media 2).
  - buildSrc ManifestPolicyTest: 4 run, 0 failed.
- The APK is signed with the project keystore (SHA-256 C6:4D:5D:27…AD:7F).
- CI: the build job passed on runs 47704756180, 47711291290 and 47714172995: assembleDebug, 62/62 unit tests, manifest policy OK. The APK is on the `debug-latest` release.
- Instrumented tests have **never run**. Attempt 1: the runner lost contact. Attempt 2: the emulator could not start for lack of disk (6.9 GB free, 7.4 GB needed). Attempt 3 (with the disk fix) was cancelled at the owner's request. The job now runs only when the workflow is started by hand.

## What isn't verified

- No owner report yet, so nothing is VERIFIED.
- Instrumented tests (`:engine:media`, `:feature:media`) have not run anywhere. This container has no KVM, and the CI emulator job is manual. Until they run, MED-02, 03, 04, 05, 09, 10 and DEV-01 stay IMPLEMENTED, not TESTED.
- The UI has not been exercised on a device or emulator in this session. The screens compile, but nobody has looked at them yet.

## Known gaps

- Project search (PRJ-09) has no automated test; sort and recents do.
- `SettingsScreen` uses a deprecated `Slider` overload (compiler warning only).

## Exact next step

1. Run the instrumented job by hand (Actions → Android CI → Run workflow on this branch), check whether the disk fix lets the emulator boot, and move the covered features to TESTED if they pass.
2. Owner: install `vedit-studio-debug.apk` from the `debug-latest` release and work through the checklist in the M1 report. Report the results.
3. Fix anything the owner reports, then start Milestone 2:
   - PRJ-13: migration v1 → v2 adding the timeline (the first real migration, with a fixture test).
   - `:core:model` timeline and edit operations.
   - `:engine:render` compositor.
   - Preview and 1080p export.
