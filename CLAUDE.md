# CLAUDE.md — VEDIT Studio

Read this file at the start of every session, then `HANDOFF.md` for the current state. This file holds the rules and the decisions already made. `FEATURES.md` holds every feature, its milestone and its status.

## The product

VEDIT Studio is an offline, multi-track video editor for Android, built for one owner's personal use.

- Kotlin, Jetpack Compose, MVVM with clean architecture, Hilt, Coroutines and Flow.
- Primary device, as reported by the owner: Infinix GT 50 Pro (X6891), MediaTek Dimensity 8400 Ultimate, Mali-G720 MC7, 12 GB RAM, Android 16 / XOS 16. Treat these as expectations to confirm at runtime, not facts to code against.
- Fully offline: no accounts, cloud services, analytics, downloads or network-dependent features.

## Hard rules

1. **No fake UI.** Every visible control works. Sections from later milestones stay hidden until they work: no "coming soon" buttons, no empty tabs.
2. **No simulated results.** If processing fails, or a format or codec isn't supported, show a real error with the actual reason.
3. **No silent substitutions.** If a feature can't be built as specified, mark it BLOCKED in FEATURES.md with the reason and say so in your report.
4. **Original media is read-only.** Never modify, move or delete imported files.
5. **No INTERNET permission.** The merged manifest must not contain it, and a build check enforces this. If a library adds it, strip it with `tools:node="remove"` and note it in DEPENDENCIES.md.
6. **No cloud backup.** `android:allowBackup="false"` plus data-extraction rules that exclude cloud backup.
7. **Detect, don't assume.** Query codecs, memory and thermal state at runtime before relying on them.
8. **Project integrity beats performance.** Saves are atomic; a crash or force-stop must never corrupt a project.
9. **Always buildable.** Every commit builds. Work on one large subsystem at a time.
10. **Report only what you observed.** Never claim a build, APK, test pass or working feature you didn't actually see. Quote the real result.
11. **Locked decisions stay locked.** To change anything under "Locked decisions", stop and ask the owner first, then log it in DECISIONS.md.

## Files you keep up to date

- `HANDOFF.md` — short entry point for whoever continues the work: current branch and version, latest work, CI status, open problems, next steps. **Update it in every commit, before every push.** Link to the files below rather than copying them.
- `FEATURES.md` — status of every feature. Update it in the same commit as the code.
- `DEVELOPMENT_STATUS.md` — where work stopped, what builds, what's broken, the exact next step. Update it at the end of every session and whenever context is running low.
- `DECISIONS.md` — dated, one-paragraph entries for any decision not covered below.
- `DEPENDENCIES.md` — every third-party dependency: version, license, why it's needed.
- `docs/` — build, install and user documentation.

## Statuses

- **NOT STARTED**
- **IN PROGRESS**
- **IMPLEMENTED** — compiles and is reachable in the app.
- **TESTED** — automated tests for it ran and passed, and you saw the output.
- **VERIFIED** — the owner confirmed it works on the GT 50 Pro. Set only from the owner's report, with the date.
- **BLOCKED** — can't be done as specified; reason in Notes.
- **DROPPED** — the owner decided not to have it; the date and the owner's words in Notes.

You never set VERIFIED on your own.

## Locked decisions

### Build and delivery

- Gradle Kotlin DSL with a version catalog (`gradle/libs.versions.toml`). Pin the latest stable versions at setup; don't upgrade mid-milestone.
- KSP, not kapt, for Room and Hilt.
- `minSdk 35`; compile and target the latest stable SDK. This is a single-device app, so no compatibility code below 35.
- One project-specific debug keystore committed at `keystore/vedit-debug.keystore`, used for every build, local and CI. Projects live in app storage, which Android wipes on uninstall; a changing signature would force an uninstall to update. Never switch keys without the owner's approval and a backup plan.
- GitHub Actions on every push: build the debug APK, run unit tests, run the INTERNET-permission check, and attach the APK to a `debug-latest` pre-release so the owner can download it straight to the phone.

### Modules

Create a module only when its milestone starts. No empty modules.

| Module | Holds |
|---|---|
| `:app` | entry point, navigation, DI wiring |
| `:core:model` | pure Kotlin: timeline model, time math, edit operations (no Android imports) |
| `:core:project` | manifest, serialization, migrations, autosave, backups |
| `:core:data` | Room, DataStore, repositories |
| `:core:ui` | theme and shared Compose components |
| `:feature:*` | projects, media, editor, settings, effects, ai |
| `:engine:media` | probing, thumbnails, waveforms, decoding |
| `:engine:render` | OpenGL ES compositor |
| `:engine:audio` | mixer, DSP, recording |
| `:engine:export` | encoding and muxing |
| `:ai:*` | model manager, inference wrappers |

Keep source files under roughly 400 lines; split by responsibility.

### Time

- All timeline times are `Long` microseconds.
- Frame rates are rationals (for example 30000/1001). All frame ↔ time conversion goes through one tested helper in `:core:model`. No floating point for timeline positions.

### Projects

- A project's source of truth is its `project.json` manifest (kotlinx.serialization) with a `schemaVersion`. Room only indexes projects, media and history for lists and search, and can be rebuilt from the manifests.
- A `.vedit` file is a zip of the manifest plus thumbnails, never media. It is used for export, import and backups.
- Save = write a temp file → flush and sync → atomic rename. Autosave after edits (debounced), on an interval, and in `onStop`.
- Rolling backups, with the count set in Settings. On launch, detect an unclean shutdown and offer the newest valid save.
- Migrations: one function per version step, each with a fixture test. A manifest from a newer, unknown version is refused with a clear message, never guessed at.

### Media

- Videos and photos are imported through Android's system photo picker (no permissions, ID-based links that survive renames; persistable). Audio and other files use the Storage Access Framework (`ACTION_OPEN_DOCUMENT`). Take persistable URI permissions either way. No broad storage permissions (owner decision 2026-12-08; see DECISIONS.md).
- Fingerprint every asset (size, duration, hash of the first and last 1 MB) for duplicate detection and relinking.
- On project open, check every asset is readable and mark unreadable ones missing. Relink through the picker with a fingerprint comparison: warn on mismatch, allow override.

### Editing

- The timeline is immutable data. Every edit is a pure function `Timeline → Timeline` in `:core:model`, with unit tests.
- Undo/redo is a bounded stack of timeline snapshots (default 200).

### Rendering: one path for preview and export

- The timeline is rendered by our own engine: MediaExtractor + MediaCodec hardware decoding to SurfaceTexture → OpenGL ES 3.x compositor → either the preview SurfaceView or the encoder's input Surface → MediaMuxer.
- Exactly one function draws frames: `Compositor.renderFrame(timeline, timeUs, target, scale)`. Preview calls it at a lower scale. Every visual feature (transforms, text, effects, transitions, color) is implemented once, inside this path, so preview and export cannot drift apart.
- Text is laid out with Android's text layout into a bitmap and uploaded as a texture, the same way for preview and export.
- 8-bit SDR (BT.709) pipeline in v1. HDR sources are detected and either tone-mapped with a documented method or flagged to the owner.
- The number of simultaneous decoders is capped by limits measured at runtime; beyond that, use proxies.
- Media3 ExoPlayer is used only for single-file previews in the media library.
- No Vulkan and no FFmpeg in v1. Formats the device can't decode are reported, not faked. MOV export is out of scope because MediaMuxer can't write MOV.

### Audio

- Internal format: 48 kHz stereo float PCM. The same mixer serves preview (AudioTrack) and export (AAC encoder).
- During preview the audio clock is the master clock; video frames follow it.

### AI (Milestone 7)

- sherpa-onnx for speech recognition, voice activity detection and text-to-speech.
- MediaPipe Tasks for face detection, object detection and segmentation (background removal).
- No other inference runtime unless a chosen model requires it; log that in DECISIONS.md.
- The owner imports models from files; the app never downloads anything. Each model has a manifest: name, size, checksum, RAM needed, accelerator. Only one large model is loaded at a time; unload on memory pressure.

### Device resources

- RAM: use `ActivityManager.MemoryInfo.totalMem` (physical memory) and never count extended/virtual RAM. Handle `onTrimMemory`. Never load whole media files into memory.
- Thermal: listen to `PowerManager` thermal status and headroom. When hot, lower preview quality, slow or pause export, and tell the owner.
- Long jobs (export, proxies, AI) run in a foreground service of type `mediaProcessing`, with progress and cancel. Cancelling deletes partial output.

## UI

- Dark Material 3 theme. Portrait everywhere, the editor included (owner decision 2026-12-07; see DECISIONS.md). Only the full-screen preview may rotate to landscape.
- Editor, top to bottom (CapCut-style): a slim top bar (back, project name, save state, Export, project menu); the preview, full width, about half the screen height by default, with the canvas fitted and centred at the project's aspect ratio; a slim control row (play/pause, time as MM:SS / MM:SS, undo, redo, full screen), which is also the draggable divider; the timeline with a fixed centre playhead, showing at least three tracks; and the bottom toolbar. The toolbar is one horizontally scrollable row of icon-and-label buttons (about five in view). Group buttons open a sub-level in place, with a back arrow fixed at the left that returns one level. Selecting a clip or marker swaps the bar to its tools, and that back arrow deselects. No pop-up sheets for tool actions; the media picker and export are full-screen sheets (owner decision 2026-12-08; see DECISIONS.md).
- Bottom navigation shows only sections that work: Projects and Settings from Milestone 1, Editor from 2 (resumes the last project), Effects Studio from 5, AI Studio from 7.
- Every async action shows progress; every failure shows a readable message.
- Content descriptions on icons; touch targets at least 48 dp.

## How to work

For each feature: implement → `./gradlew assembleDebug` → run its tests → fix → update FEATURES.md and HANDOFF.md → commit with the feature IDs in the message.

One milestone per session. Stop at the milestone boundary.

## End-of-milestone report

Keep it short; the owner reads it on a phone.

1. Implemented (feature IDs).
2. What works and how you know (test names, runs).
3. Tests passed and failed (counts; name each failure).
4. Unfinished or BLOCKED, with reasons.
5. Whether `assembleDebug` succeeded, where (local or CI), and where the APK is.
6. What the owner should check on the phone (numbered list).
7. Plan for the next milestone.

## Build environment

Needs a JDK matching the pinned Android Gradle Plugin (17 or newer), the Android SDK (platform and build-tools for the compile SDK), and access to Google's Maven and Maven Central. If the current environment lacks any of these, say so at the start, keep writing code, push to GitHub and use the CI build. Never report a build that didn't run.
