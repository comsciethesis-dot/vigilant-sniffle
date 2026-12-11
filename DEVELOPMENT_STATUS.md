# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-11, Milestone 5 Part A (video effects, Effects Studio), 0.5.0-m5a. Milestone 5 Parts B and C and TXT-13 not started._

## Where milestone work stopped

**Milestone 5 Part A is complete and passes CI** (run 48777153070, workflow_dispatch, commit 4386991 on `claude/project-thread-fuoghn`: both jobs success). It is not merged into `main` yet (`main` is still 0.4.0-m4b, 86dddd9). Awaiting the owner's check on the GT 50 Pro.

- **Housekeeping:** TL-03, TL-04, AUD-03, AUD-07, AUD-08..13 and AUD-17 set VERIFIED (owner, 2026-12-09, 0.4.0-m4b).
- **Model (`:core:model`):** `EffectRegistry`, 52 effects in 9 groups with typed, keyframable settings (number, angle, colour, choice, point); effect clips on Effects tracks (`videoEffect`: id, values, Apply to target and layer, seed, time offset, disabled); effect edits (add, Adjust, Replace keeps shared settings, Split carries the movement on). Manifest schema v10 (`Migrations.v9ToV10`); an unknown effect id loads as a disabled clip that keeps its values.
- **Engine (`:engine:render`):** `EffectRenderer` runs each effect's GLSL passes (`EffectPasses`, shared `EffectGlsl` header) inside `Compositor.renderFrame`, so preview, export and tiles share one path. `EffectPlanner` handles Apply to (All layers below / Main track only / One layer); layers above an Effects track are never changed. `FramebufferPool` is capped by `EffectMemory` (1/16 of physical RAM, 192–768 MB); a buffer beyond the budget gives a readable error, never a crash or a silent skip.
- **Editor:** main toolbar **Effects** panel (search, bookmarks, group tabs, moving tiles); selected effect clip tools Replace, Adjust, Apply to, Split, Duplicate, Delete; video and photo clips get an **Effects** button that applies to that clip's layer only.
- **Effects Studio (UI-07):** Effects section in the bottom navigation, every effect with larger tiles, description and settings; **Try on my video** (photo picker, video or photo, nothing imported, no permission kept) and **Add to project** (opens the last project at the last playhead).
- **Settings:** Preview › Show preview speed (frames drawn in the last second, a Compose label outside the GL picture, so it never reaches an export).
- **Docs:** docs/EFFECTS.md (table checked by `EffectsDocFileTest`), docs/EDITOR.md "Video effects", DECISIONS.md entries dated 2026-12-09 (framework, Apply to, memory budget, tiles, schema v10, Studio hand-over, preview speed, version) and 2026-12-11 (parity in YUV 4:2:0), DEPENDENCIES.md (no new library).
- **Version:** versionCode 15, `0.5.0-m5a`, same key.

## What builds

- **CI, run 48777153070 (commit 4386991), build job: success.** `assembleDebug testDebugUnitTest`: 612 tests, 611 passed, 0 failed, 1 skipped. The skip is almost certainly `EffectPassesTest.everyShaderCompilesAsGlslEs300`, the only unit test with an assumption (it needs `glslangValidator`, which the runner lacks); the emulator compiles every shader on a real GL ES driver instead. Manifest policy OK (no INTERNET, allowBackup=false, cloud backup excluded). APK gate passed (apksigner v2, project certificate, versionCode 15, `0.5.0-m5a`). Published to `debug-latest` as `vedit-studio-debug.apk`, 28 422 945 bytes, SHA-256 ce4d294efee8a47c….
- **Fixed on the way (CI runs 48342276262 → 48777153070):**
  - `EffectsRenderTest` judged export parity in RGB, and RGB Split's one-pixel colour fringes are lost to the export's 4:2:0 chroma subsampling whatever the renderer does (27.25 dB RGB, below the 30 dB bar). Parity is now measured in YUV 4:2:0 (≥ 30 dB) with RGB logged beside it (DECISIONS.md 2026-12-11).
  - Parity effects run on 0.6 s clips and export at 720p; the 4K frames are rendered before the encoder check.
  - UI-07: the try-on loop and the preview speed label stay off the frame clock; the settings test finds the switch by its merged toggle node.

## Instrumented tests

Run 48777153070: emulator job (API 36) **32 tests, 31 passed, 0 failed, 1 skipped.**
- `EffectsRenderTest`, export vs `renderFrame`, lowest of 3 times per effect, YUV 4:2:0 / RGB in dB: blur 47.54/41.74, vignette 46.78/37.25, bloom 46.83/37.28, lens_blur 50.04/43.30, zoom_blur 49.86/42.71, fisheye 47.53/38.23, light_leaks 47.11/37.58, **rgb_split 37.82/27.25**, pixelate 45.78/35.73, zoom_pulse 47.15/37.50, swirl 43.78/33.37, kaleidoscope 49.16/41.66, split_4 43.52/33.13, rainbow_light 45.98/36.07, snow 47.04/37.42.
- Vignette Strength keyframed 0 → 100: start and end frames 14.07 dB apart.
- All 52 effects change the plain test frame and differ from each other; most alike pair: film_scratches and sparkle, 31.46 dB.
- **Skipped:** the 4K export with three stacked effects. The emulator's H.264 encoders stop at 2048×2048 ("c2.android.avc.encoder (software) supports up to 2048×2048, not 3840×2160"). The 4K frames did render (2 frames). It needs the phone.
- Earlier emulator tests (text, keyframe and audio parity) still pass.

## What isn't verified

All of Part A on the GT 50 Pro: how the effects look, preview speed with stacked effects, a real 4K export with effects (never run anywhere), the memory budget on 12 GB, Try on my video with the owner's own files, and RGB Split in an export. RGB Split is about 6 dB below the next lowest effect in YUV, more than an off-device x264 simulation predicted, so a small sub-pixel mismatch between preview and export can't be ruled out yet.

## Known gaps

- **Colour settings of effects** are keyframed like the rest, but colour grading (COL) and its keyframes come in Part C.
- **Preview loudness** uses the last export measurement; after later edits it is stale until the next export with Loudness on.
- **Normalize** can't go above 1000% volume, so a very quiet clip may stay below −14 LUFS.
- **Voiceover** is mono 16-bit WAV at 48 kHz, placed at the playhead uncompensated.
- **Captions timing** is estimated from each word's share of the letters until speech recognition (Milestone 7).
- **PRV-04:** playback speed isn't built. **EXP-06:** 480p isn't offered. **EXP-08:** export is H.264 only.
- **Thermal:** export only pauses at SEVERE; it doesn't slow down at MODERATE.
- **HDR:** static metadata (MaxCLL) isn't read; sources are assumed to peak at 1000 nits.

## What remains for Milestone 5

Proposed split; the owner may reorder it.

- **Part B, transitions (FX-08..FX-11):** transition framework with overlap, duration and easing (MUST); fade, dissolve, crossfade with audio crossfade, dip to black (MUST); slide, wipe, zoom, spin, blur, glitch, whip pan (SHOULD); saving and loading effect and transition presets (SHOULD).
- **Part C, colour (COL-01..COL-08, KF-05 colour, PRV-09, VID-11):** exposure, brightness, contrast, saturation, temperature, tint and highlights, shadows, whites, blacks (MUST); `.cube` LUT import with intensity (MUST); colour preview-vs-export test (MUST); HSL, RGB curves, colour wheels, colour presets (SHOULD); before/after comparison (SHOULD); chroma key (SHOULD).
- Milestone 5 counts as done when every MUST above is at least TESTED. TXT-13 (M3 Part E) is still postponed.

## Exact next step

1. **Merge Part A:** open a PR from `claude/project-thread-fuoghn` (Part A plus the parity fix and this status update) into `main`.
2. **Owner:** install `vedit-studio-debug.apk` (0.5.0-m5a) from `debug-latest` over 0.4.0-m4b and check, in airplane mode:
   1. Main toolbar › Effects: tiles move, search and bookmarks work, a tap adds a 3 s effect clip and plays it.
   2. Adjust, Replace and Apply to on an effect clip; the keyframe diamond animates a setting.
   3. A video clip's own Effects button changes only that clip.
   4. Export a short 1080p and a 4K project with three stacked effects; the export looks like the preview, RGB Split in particular.
   5. Effects Studio: Try on my video with a video and a photo; Add to project lands at the last playhead.
   6. Settings › Show preview speed with several effects stacked during playback.
   7. Old projects open unchanged (schema v10).
3. After the owner's report: Milestone 5 Part B (transitions).
