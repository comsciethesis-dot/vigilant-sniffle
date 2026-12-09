# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-09, Milestone 4 Part A (audio mixing and voiceover). Part B not started._

## Where milestone work stopped

**Milestone 4 Part A is built.** CI results are below. Part B (equalizer, compressor and limiter, loudness, ducking, reverb and echo, pitch and voice effects) is not started, as the owner asked.

- **Postponed by the owner:** TXT-13 (M3 Part E, 88 effect-heavy text animations) waits until after Milestone 4 (2026-12-09).
- **Owner test 2026-12-09 (0.3.0-m3d, Part D checklist):** TXT-07, PRJ-12 and KF-01 set VERIFIED.
- **Model (`:core:model`):** clip `volume` (0–10 = 0–1000%), `fadeInUs` / `fadeOutUs`, `channels`, volume keyframes (`KeyValues.volume`), `Track.solo`; `AudioGain` (dB, p² fade curve, dB keyframe interpolation with a −60 dB floor), `AudioEdits` (volume, fades, channels, extract, solo, diamond), `RecordingEdits` (voiceover placement). Manifest schema v8 (`Migrations.v7ToV8`, fixture, `ManifestV8Test`).
- **Engine (`:engine:audio`):** one mixer for preview and export (`TimelineMixer` + `ClipSound` + `AudioMixPlan`); windowed-sinc resampler in both; ITU downmix; hard clip above full scale; underruns logged. Voiceover: `AndroidMic` (AudioRecord, timestamps), `WavWriter` (synced about once a second, repairable), `VoiceoverRecorder`, `VoiceoverService` (foreground type microphone).
- **Project (`:core:project`):** recordings in `projects/<id>/recordings/`, written into `.vedit` files and relocated on open, duplicate and import (owner decision 2026-12-09, DECISIONS.md).
- **Editor:** main toolbar **Audio** (Add audio, Extract, Record); clip tools **Volume**, **Fade**, **Channels**, **Extract audio**; Volume and Fade panels; diamond keys volume while Volume is open; volume line, fade ramps and volume-scaled waveforms on the timeline; Solo in the audio track menu; main-track speaker button; Record panel with live take.
- **Docs:** docs/EDITOR.md "Audio", eight DECISIONS.md entries dated 2026-12-09.
- **Version:** versionCode 13, `0.4.0-m4a`, same key.

## What builds

- **Local:** `assembleDebug` BUILD SUCCESSFUL; merged manifest: RECORD_AUDIO and FOREGROUND_SERVICE_MICROPHONE added, no INTERNET, manifest policy OK. `:core:model` 240 tests and `:core:project` 63 tests, 0 failed; `:engine:audio` `VoiceoverRecorderTest` 7/7. `:engine:export:compileDebugAndroidTestKotlin` succeeded.
- **Not run locally:** the Robolectric editor tests (`EditorAudioTest`, `EditorRecordTest`, `EditorLayoutTest`). Maven Central answered 429 for a Robolectric runtime jar in this environment; they run in CI.
- **CI:** run 48234885871 (workflow_dispatch, commit 2cc1de3) in progress.

## Instrumented tests

Pending: run 48234885871 includes the emulator job with `AudioMixExportTest`.

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- `EditorRecordTest` swaps the microphone for a test input and the foreground service for a stub, and grants or refuses the permission through a fake `ActivityResultRegistry`. Real recording, the notification and delay compensation on the phone are on the owner checklist.
- `VoiceoverRecorderTest` uses a fake microphone with a 47 ms input delay and timestamps; the take lands within one frame of the picture.
- `AudioMixExportTest` (emulator) exports a 1 kHz tone through `Exporter` with 50%, a 1 s fade in, a 100%→0% keyframe ramp, a muted+soloed track, an un-soloed track and an extracted clip, then decodes it and checks levels within 1 dB at five times, silence after the 0% keyframe and the extracted sound's start against its picture within one frame.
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
