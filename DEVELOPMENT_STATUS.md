# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-09, Milestone 4 Part B (audio effects and the track icon fix). Milestone 5 and TXT-13 not started._

## Where milestone work stopped

**Milestone 4 Part B is complete and passes CI** (run 48292694806, workflow_dispatch, commit 65708fe: both jobs success). Awaiting the owner's check on the GT 50 Pro.

- **Housekeeping:** TL-05 set VERIFIED (owner, 2026-12-09). The Part A dialog memory runaway is explained and fixed (see "Fixed on the way").
- **Track icons (TL-03, TL-04):** the header column's inner Column was measured with the clipped box's height, so rows below the box got the remaining space (none) and were squeezed to zero height; the offset then only moved squeezed rows. Every row now keeps its full height, the column scrolls with the tracks, swiping the icons scrolls the tracks, and long-press drag still moves a track. `EditorTrackHeadersTest` (10 tracks) passed in CI.
- **Model (`:core:model`):** `AudioEffects` per clip (equalizer, pitch, reverb, echo, Even out, ducking, voice preset and strength), `MasterSound` (export loudness and its last measurement), `AudioEffectEdits` (clamped, one undo step each, normalize scales volume and keyframes); voiceover takes start with ducking on. Manifest schema v9 (`Migrations.v8ToV9`, fixture).
- **Engine (`:engine:audio`):** `MixEngine` (one per mixer, preview and export): voices with pooled effect chains (`ClipChain`: pitch, EQ, Even out, voice tone, volume, voice space, echo, reverb), ducking bus, master gain, master limiter (−1 dBFS, 5 ms look-ahead), seek pre-roll, reverb and echo tails; `LoudnessMeter` (BS.1770), `LoudnessScan`. No allocation in steady-state mixing.
- **Export (`:engine:export`):** Loudness pass before encoding ("Measuring loudness… N%"), measured value saved to the project and used by the preview.
- **Editor:** clip tools **Voice effects** and **Audio effects** after Channels; Voice effects panel (4-per-row tiles, None first, white outline, tap applies and plays, Strength ruler); Audio effects tabs Equalizer, Pitch, Reverb, Echo, Even out, Ducking, Normalize; export sheet **Loudness** chips.
- **Docs:** docs/EDITOR.md "Audio effects", DECISIONS.md entries dated 2026-12-09 (effect order, parameters, pitch method, pre-roll, ducking, loudness, voice recipes, schema v9, typing dialogs), DEPENDENCIES.md (no new library).
- **Version:** versionCode 14, `0.4.0-m4b`, same key.

## What builds

- **Local:** `assembleDebug` BUILD SUCCESSFUL. `:engine:audio` unit tests (including `AudioEffectsMixTest` 12/12, `ClipSoundTest` 9/9) and `:core:model` tests (including `AudioEffectEditsTest` 6/6) passed. `:engine:export:compileDebugAndroidTestKotlin` succeeded.
- **Not run locally:** the Robolectric editor tests (Maven Central answers 429 for a Robolectric runtime jar here); they run in CI.
- **CI, run 48287136054 (commit 779b7d4), build job: success.** `assembleDebug testDebugUnitTest`: 557 tests, 557 passed, 0 failed, 0 skipped. Manifest policy OK (no INTERNET, allowBackup=false, cloud backup excluded). APK gate passed (apksigner v2, project certificate, versionCode 14, `0.4.0-m4b`, minSdk 35, zipalign). Published to `debug-latest` as `vedit-studio-debug.apk`, 28 193 510 bytes, SHA-256 6982483591cc6628… (run 48292694806 rebuilt the same bytes).
- **Fixed on the way (CI runs 48282483679 → 48287136054):**
  - **Dialog memory runaway (Part A):** `TextInputDialog` put its description in the outlined field's floating label; a label too long for one line never settles, so the field re-measured on every frame and, under Robolectric, every window layout allocated a native surface. A diagnostic in CI showed the dialog window laying out every 15 ms with nothing changing, each pass rewriting Material's stored label size. The description is now text above the field. `TypingDialogsTest` opens Volume (5×), Fade in and out, Strength, Bass, Transform › Advanced X and Y (3× each) and a dialog with a very long description (5×), failing if a window lays out more than 8 times in a second: passed.
  - **Real bug:** the Volume, Fade, Voice effects and Audio effects panels collected the project and view state without reading it, so a chip, tile or undo didn't redraw them (CI: "+6 dB" expected, "0 dB" shown). They read it now.
  - `EditorLayoutTest` expects the two new clip tools; the export Loudness test scrolls the sheet the way the other export tests do.

## Instrumented tests

Runs 48287136054 (commit 779b7d4) and 48292694806 (commit 65708fe, same code, log filter added): emulator job (API 36) **29 tests, 29 passed** both times (28 from Part A plus the new one); build job 557/557 both times.
- `AudioEffectsExportTest.equalizerPitchDuckingAndLoudnessAreHeardAsSetInTheExport`: exports a project with Bass +6 dB, Pitch +12, Even out 50% and Room reverb on music, a voice that ducks it by 12 dB, and Social media loudness, then decodes the AAC. Measured in run 48292694806:
  - loudness pass: −14.78 LUFS before the master gain;
  - equalizer: 60 Hz is 5.90 dB above 1 kHz (expected 5.92 ± 1);
  - pitch +12 on 440 Hz: peak at 877.5 Hz (expected 880 ± 1%);
  - ducking: −11.94 dB while the voice speaks, −0.00 dB after (expected −12 ± 1, 0 ± 1);
  - export: −14.09 LUFS integrated (expected −14 ± 1), peak 0.3275 (−9.70 dBFS, at or below −1 dBFS).
- Part A's `AudioMixExportTest` values are unchanged with the limiter in place: −6.07, −12.04, −0.01, −30.02, −0.03 dB; silence peak 6.1e−5; extracted sound at 6 010 000 µs.

## Test notes

- The editor UI tests run on Robolectric at `w403dp-h881dp-port-xxhdpi` (≈1208×2644 px).
- `AudioEffectsMixTest` runs the real mixer on synthetic sources (tones, noise, an amplitude-modulated voice) through a fake opener; measured values are in FEATURES.md.
- `EditorAudioEffectsTest` swaps the audition player for a recorder (playback is not started in JVM tests) and gives Normalize a fake 1 kHz source.
- Earlier notes still apply: toolbar buttons are scrolled into view inside the toolbar; Play isn't pressed in JVM tests.

## What isn't verified

All of Part B on the GT 50 Pro: how the effects sound, glitch-free preview with 6 tracks of effects (only measured on the JVM: 5 s of 6 tracks mixed in 0.185 s, no allocation), underrun logging on the phone, ducking with a real voiceover, export loudness against other social videos, and the track icon fix with the owner's 9-track project.

## Known gaps

- **Preview loudness** uses the last export measurement; after later edits it is stale until the next export with Loudness on.
- **Normalize** can't go above 1000% volume, so a very quiet clip may stay below −14 LUFS (the message says the result).
- **Voiceover** is mono 16-bit WAV at 48 kHz. Without input timestamps from the phone the take is placed at the playhead uncompensated (logged).
- **Captions timing** is estimated from each word's share of the letters; real word timing waits for speech recognition (Milestone 7).
- **PRV-04:** playback speed isn't built. **EXP-06:** 480p isn't offered. **EXP-08:** export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.

## Exact next step

1. **Owner:** install `vedit-studio-debug.apk` (0.4.0-m4b) from `debug-latest` over 0.4.0-m4a and work through the Part B checklist in airplane mode with earphones.
2. After the owner's report: TXT-13 (M3 Part E) or Milestone 5, as the owner decides. Neither is started.
