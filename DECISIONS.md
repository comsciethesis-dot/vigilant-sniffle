# DECISIONS.md

Decisions not already covered by CLAUDE.md's locked decisions. Newest last.

### 2026-12-06 — Kotlin pinned to 2.4.21
Kotlin 2.5.0 was the newest stable release, but Hilt 2.61 (the newest) fails to read 2.5.0 class metadata. Kotlin is pinned to 2.4.21, the newest version Hilt supports. Revisit at a milestone boundary once Hilt supports 2.5.

### 2026-12-06 — compileSdk 37 minor level 2
Compose BOM 2026.12.00 requires compileSdk 37.1 or newer. The project compiles against API 37.2 (`compileSdk { version = release(37) { minorApiLevel = 2 } }`) and targets 37. minSdk stays 35.

### 2026-12-06 — KSP incremental processing off
KSP 2.3.15 with AGP 9.5 intermittently failed with "Number of loaded files in snapshots differs". `ksp.incremental=false` in `gradle.properties` fixes this. Builds are slightly slower.

### 2026-12-06 — Device capability probe lives in `:engine:media`
DEV-01 needs MediaCodecList, EGL and thermal APIs, which `:engine:*` will reuse to cap decoders and lower quality when the device is hot. The probe sits in `:engine:media` instead of a new module, because CLAUDE.md allows no extra modules.

### 2026-12-06 — Logging facade in `:core:model`, file sink in `:core:data`
`VLog` is a pure-Kotlin facade, so pure modules can log. The app installs `FileLogSink` (`files/logs/vedit.log`, rotated at 1 MB, never uploaded) at startup.

### 2026-12-06 — Room indexes projects only in M1
Media lives only in each project's manifest; the media grid reads it from the open project. Room holds a project index (name, folder, dates, size, thumbnail, load error) that is rebuilt from the manifests on every launch (PRJ-17). Its schema uses a destructive migration fallback, because it can always be rebuilt.

### 2026-12-06 — `lastOpenedAtMs` stored in the manifest
Recent projects (PRJ-08) sort by `lastOpenedAtMs`. It is stored in the manifest so it survives an index rebuild.

### 2026-12-06 — Backup schedule
A backup is a byte-exact copy of `project.json` named `backup-<ms>.json` in the project's `backups/` folder. One is taken when a project opens and at most every 5 minutes while it is open. Identical content is skipped. Rotation keeps the newest N (Settings, 1–20, default 5). Restoring first snapshots the current state, so a restore can be undone.

### 2026-12-06 — Accepted and refused containers
The container is sniffed from the file's first bytes, never from its extension. Accepted beyond the required list, where the device has a decoder: HEIF/AVIF images, Ogg, 3GP, M4A, MKV and WebM (MED-14). Refused, with the reason named: AVI, GIF, BMP, TIFF, FLV, MPEG-TS/PS, ASF/WMV and AMR. The render engine (M2) won't handle these through MediaExtractor reliably, and v1 has no FFmpeg.

### 2026-12-06 — Persisted URI grants are kept after removing media
Removing media from a project doesn't release its persisted read grant. Other projects, or this project's backups, may still refer to the same URI. Android caps persisted grants at 512 per app; garbage-collecting grants is planned for later.

### 2026-12-06 — Backup mirror format (PRJ-19)
Mirroring writes one `<name>-<id>.vedit` per project to the chosen SAF folder. It writes `.partial` first, then renames. These are the same archives as PRJ-16 export, so they import directly after a reinstall.

### 2026-12-06 — HDR detection in M1
Video HDR is flagged from the track's color transfer (PQ/HLG). An Ultra HDR JPEG is flagged when its gainmap is present. M1 only shows the flag; tone mapping is an M2 render decision.

### 2026-12-06 — Test-only constructor for `MediaLibrary`
The instrumented test uses `file://` URIs, which can't take persistable permissions. `MediaLibrary` has an internal constructor that takes the grant function as a parameter; production uses the Hilt constructor, which calls `takePersistableUriPermission`.

### 2026-12-06 — CI test results in the release notes
The `debug-latest` release notes include the unit and instrumented test totals, so the owner can read them on the phone without opening Actions logs. CI uses the SDK manager preinstalled on the runner, because `android-actions/setup-android@v3` failed trying to install the removed `tools` package.

### 2026-12-06 — Instrumented tests run only by hand in CI
At the owner's request, the emulator job runs only on a manual `workflow_dispatch`, not on every push. Two attempts failed before any test ran: first the runner lost contact, then the emulator lacked disk space. A third attempt, with more disk freed, was cancelled. Push builds still build the APK, run unit tests and the manifest policy check, and publish `debug-latest`. Their release notes say that instrumented tests were not run.
