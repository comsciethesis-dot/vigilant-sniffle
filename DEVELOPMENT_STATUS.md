# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-09, Milestone 4 Part A (audio mixing and voiceover). Part B not started._

## Where milestone work stopped

**Milestone 4 Part A is complete and passes CI (run 48257299027, commit 5e33746), both jobs.** Awaiting the owner's check on the GT 50 Pro. Part B (equalizer, compressor and limiter, loudness, ducking, reverb and echo, pitch and voice effects) is not started, as the owner asked.

- **Postponed by the owner:** TXT-13 (M3 Part E, 88 effect-heavy text animations) waits until after Milestone 4 (2026-12-09).
- **Owner test 2026-12-09 (0.3.0-m3d, Part D checklist):** TXT-07, PRJ-12 and KF-01 set VERIFIED.
- **Model (`:core:model`):** clip `volume` (0–10 = 0–1000%), `fadeInUs` / `fadeOutUs`, `channels`, volume keyframes (`KeyValues.volume`), `Track.solo`; `AudioGain` (dB, p² fade curve, dB keyframe interpolation with a −60 dB floor), `AudioEdits` (volume, fades, channels, extract, solo, diamond), `RecordingEdits` (voiceover placement). Manifest schema v8 (`Migrations.v7ToV8`, fixture, `ManifestV8Test`).
- **Engine (`:engine:audio`):** one mixer for preview and export (`TimelineMixer` + `ClipSound` + `AudioMixPlan`); windowed-sinc resampler in both; ITU downmix; hard clip above full scale; underruns logged. Voiceover: `AndroidMic` (AudioRecord, timestamps), `WavWriter` (synced about once a second, repairable), `VoiceoverRecorder`, `VoiceoverService` (foreground type microphone).
- **Project (`:core:project`):** recordings in `projects/<id>/recordings/`, written into `.vedit` files and relocated on open, duplicate and import (owner decision 2026-12-09, DECISIONS.md).
- **Editor:** main toolbar **Audio** (Add audio, Extract, Record); clip tools **Volume**, **Fade**, **Channels**, **Extract audio**; Volume and Fade panels; diamond keys volume while Volume is open; volume line, fade ramps and volume-scaled waveforms on the timeline; Solo in the audio track menu; main-track speaker button; Record panel with live take.
- **Docs:** docs/EDITOR.md "Audio", nine DECISIONS.md entries dated 2026-12-09.
- **Version:** versionCode 13, `0.4.0-m4a`, same key.

## What builds

- **Local:** `assembleDebug` BUILD SUCCESSFUL; merged manifest: RECORD_AUDIO and FOREGROUND_SERVICE_MICROPHONE added, no INTERNET, manifest policy OK. `:core:model` 240 tests and `:core:project` 63 tests, 0 failed; `:engine:audio` `VoiceoverRecorderTest` 7/7. `:engine:export:compileDebugAndroidTestKotlin` succeeded.
- **Not run locally:** the Robolectric editor tests; Maven Central answered 429 for a Robolectric runtime jar in this environment all session. They ran in CI (above).
- **CI, run 48257299027 (workflow_dispatch, commit 5e33746): both jobs success.** `assembleDebug testDebugUnitTest`: 528 tests, 528 passed, 0 failed, 0 skipped (`EditorAudioTest` 8, `EditorRecordTest` 3, `EditorLayoutTest` 4 among them); manifest policy OK (no INTERNET, allowBackup=false, cloud backup excluded); APK gate passed (apksigner v2, versionCode 13, `0.4.0-m4a`). Published to `debug-latest` (`vedit-studio-debug.apk`, 28 078 822 bytes).
- **Fixed on the way (CI runs 48234885871 → 48256056349):**
  - `EditorAudioTest` read toolbar labels from the merged semantics tree (always empty); now the unmerged tree.
  - **Real bug:** the clip sound tools read the selection from the view model's StateFlow, which Compose doesn't observe, so after selecting a video's sound the toolbar still showed the video's Extract audio. They now take the view and timeline as parameters.
  - **Likely bug:** in three runs the editor test JVM's memory climbed until the CI runner was killed, each time in the test that first opens the Volume typing dialog, with the main thread measuring that dialog's label (the only label long enough to wrap: "Percent: 0 is silent, …"). It is now "Percent, 0 to 1000", and the next run passed with no runaway. That points at the label but doesn't prove it; typing a volume on the phone is on the checklist.
  - `EditorRecordTest`: recording played the video, and with real playback (and the live take updating every tick) Robolectric never went idle; the test counts the play request and holds the Compose clock while recording.
  - `EditorLayoutTest` now expects the sound tools on a video clip.
  - CI memory: the runner has 7.9 GB; Kotlin daemon capped at 2 GB, `--max-workers=2`, a fresh editor test JVM every 4 classes, and a watchdog that dumps the test threads when memory runs low and stops only a test JVM below 500 MB (DECISIONS.md).

## Instrumented tests

Run 48257299027 (commit 5e33746): **28 tests, 28 passed.**
- `AudioMixExportTest.volumeFadesKeyframesMuteSoloAndExtractAreHeardAsSetInTheExport` (1 kHz tone at 44.1 kHz through the resampler, exported by `Exporter`, AAC decoded back), relative to the tone at 100%:
  - 1.0 s, 50%: −6.07 dB (expected −6.02);
  - 2.5 s, fade-in midpoint: −12.04 dB (−12.04);
  - 3.5 s, after the fade: −0.01 dB (0);
  - 4.5 s, 100%→0% keyframe ramp midpoint: −30.02 dB (−30.14);
  - 7.0 s, extracted clip: −0.03 dB (0);
  - 5.1–5.95 s, after the 0% keyframe, with a muted+soloed track and an un-soloed track playing the tone: peak 6.1e−5 (−84 dBFS, the AAC noise floor), RMS below −60 dB;
  - the extracted sound starts at 6 010 000 µs for its picture at 6 000 000 µs (10 ms, under one frame at 30 fps).
- Earlier parity and export tests unchanged and passing (`ExporterTest`, `LookParityTest`, `TextParityTest`, `KeyframeParityTest`, `TextAnimationParityTest`).

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- `EditorRecordTest` swaps the microphone for a test input, the foreground service for a stub and video playback for a counter, and grants or refuses the permission through a fake `ActivityResultRegistry`. Real recording, the notification and delay compensation on the phone are on the owner checklist.
- `VoiceoverRecorderTest` uses a fake microphone with a 47 ms input delay and timestamps; the take lands within one frame of the picture.
- `AudioMixExportTest` (emulator) checks levels within 1 dB at five times plus silence at a sixth (RMS below −60 dB, peak below 1e−3), and the extracted sound's start against its picture within one frame.
- Earlier notes still apply: toolbar buttons are scrolled into view inside the toolbar; Play isn't pressed in JVM tests; slider changes use SetProgress (one undo step).

## What isn't verified

All of Part A on the GT 50 Pro: the sound of volume, fades and keyframes, the downmix of a real 5.1 file, A/V sync on the speaker, wired earphones and Bluetooth, smoothness with 6 sounding tracks, voiceover alignment with the real microphone delay, the permission flow, the notification, and recordings surviving a `.vedit` export and import.

## Known gaps

- **Above 100%** the mix is clipped hard; Part B adds a limiter.
- **Voiceover** is mono 16-bit WAV at 48 kHz. Without input timestamps from the phone the take is placed at the playhead uncompensated (logged).
- **Solo** is for audio tracks; the main track's sound is muted with its speaker button instead.
- **Captions timing** is estimated from each word's share of the letters; real word timing waits for speech recognition (Milestone 7).
- **PRV-04:** playback speed isn't built. **EXP-06:** 480p isn't offered. **EXP-08:** export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.
- **Keyframe diamonds** are touchable only on a selected clip, in the lower half of its row.
- **AAC start:** up to half an AAC frame (10.7 ms) of the measured delay can remain, under one frame.

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.4.0-m4a) from `debug-latest` over 0.3.0-m3d and work through the Part A checklist in airplane mode.
2. **Milestone 4 Part B** (equalizer, compressor and limiter, loudness, ducking, reverb and echo, pitch and voice effects) after the owner's report; then TXT-13 (M3 Part E).
