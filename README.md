# VEDIT Studio

An offline, multi-track video editor for Android, built for one owner's personal use on an Infinix GT 50 Pro. Portrait, CapCut-style editing with keyframes, text and subtitles, effects, transitions, colour grading, an audio mixer and on-device AI, all without accounts, cloud services or internet access.

- **Fully offline.** The app has no `INTERNET` permission (a build check enforces it), never downloads anything and never uploads anything. AI models are files you import yourself.
- **Your media is read-only.** Videos and photos come in through Android's photo picker, other files through the file picker; the app never changes, moves or deletes them.
- **One renderer for preview and export.** Every frame, in the preview and in the exported MP4, is drawn by the same OpenGL ES compositor, so what you see is what you export.
- **Safe projects.** Saves are atomic, with autosave and rolling backups; a crash or force-stop never corrupts a project.

## Get the app

Download `vedit-studio-debug.apk` from the [debug-latest release](../../releases/tag/debug-latest) and install it over the previous version. Read [docs/INSTALL.md](docs/INSTALL.md) first: never uninstall to update, or your projects are lost.

## Use it

[docs/USER_GUIDE.md](docs/USER_GUIDE.md) lists every guide by task: editing, text, audio, effects, colour, AI, export and settings.

## Build it

Kotlin, Jetpack Compose, Hilt, Room, kotlinx.serialization; `minSdk 35`. See [docs/BUILD.md](docs/BUILD.md). Every push builds the APK, runs the unit tests and the permission check on GitHub Actions and publishes the APK to the debug-latest release.

## For contributors (people and AI)

Start with [CLAUDE.md](CLAUDE.md) (rules and locked decisions), then [HANDOFF.md](HANDOFF.md) (where the work stands). [FEATURES.md](FEATURES.md) holds every feature and its status, [docs/COMPLETION_REPORT.md](docs/COMPLETION_REPORT.md) the totals, [DECISIONS.md](DECISIONS.md) the decisions and [DEPENDENCIES.md](DEPENDENCIES.md) every library with its licence.
