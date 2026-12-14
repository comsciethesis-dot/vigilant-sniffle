# DEVELOPMENT_STATUS.md

_Last updated: 2026-12-14, Advanced on the clip bar (KF-11 follow-up), 0.15.1-advanced, on `claude/project-thread-qfy2j2` (on top of `main` through PR #47)._

## Where milestone work stopped

## Advanced on the clip bar (KF-11 follow-up), 0.15.1-advanced

Owner report 2026-12-14: no Advanced button after tapping a clip. It was only inside Transform; now it is also on the clip bar itself, right after Transform (video, photo and text clips). Same panel, no render change. CI run 49218566019 (commit 01b666e): unit 1027 tests, 1023 passed, 0 failed, 4 skipped; emulator 89 tests, 87 passed, 0 failed, 2 skipped (the first emulator attempt never started a test: Maven Central answered 429 Too Many Requests; the re-run passed). Next step: merge PR #48.

Phone checks for the owner (GT 50 Pro):
1. Tap a video or photo clip, scroll the bottom bar a little: **Advanced** is right after **Transform**. Tap it: Position, Zoom and Rotate tabs, each with its own diamond.
2. Tap a text clip: **Advanced** is there too, after Transform.
3. Add two keyframes, then tap a diamond on the clip in the timeline › **Custom curve**: the curve editor opens.

## Style tab, part 3: Arm and leg effects (FX-16), 0.15.0-pose

Owner request 2026-12-13 (effects that follow the arms and legs, with an accurate model; the owner chose Pose Landmarker Heavy). Eight effects at the end of Style › Body effects. The owner imports `pose_landmarker_heavy.task` in AI Studio (a copy is in the project files, `ai-models/pose_landmarker_heavy.task`, 30.7 MB, SHA-256 64437af8…cbc7b, from MediaPipe's model storage); the app never downloads it. Design: DECISIONS.md 2026-12-13 "Arm and leg effects (FX-16)". Local JVM tests pass (`:core:model`, `:core:project`, `PoseUniformsTest`); the 8 shader passes compile with glslangValidator. Android build and tests come from CI. Next step: CI, merge.

Phone checks for the owner (GT 50 Pro):
1. AI Studio › Import model › pick `pose_landmarker_heavy.task`: it is listed under **Body pose** and its card shows the load time and memory. Try GPU on its card: it either switches or says why it stays on the CPU.
2. Tap a video of a person moving their arms › Style › Body effects › **Lightning Hands**: a progress card ("Tracking arms and legs…"), then bolts run along both forearms and follow the hands as they move. Note how long tracking took for how many seconds of video.
3. Try Fire Hands, Neon Skeleton, Light Trails and Energy Orb: each stays on the right body parts during fast moves; nothing is drawn in frames where the person is out of view.
4. Tap another arm and leg tile: it replaces the first at once (no second tracking).
5. Undo once: the effect and the tracking are both gone; Redo brings them back.
6. Export a short clip with Light Trails or Power Fists: the exported video matches the preview.
7. Play a 1080p clip with Neon Skeleton: playback stays smooth.

## Style tab, part 2: Body effects (FX-15), 0.14.0-body

Owner request 2026-12-13 (body effects built in, not AI-generated). A moving video clip's Style panel has a second tab, **Body effects**, with 12 effects drawn around the person. The person is found once per clip by the image segmentation model imported in AI Studio (the same job as video background removal); the clip keeps its whole picture (`Clip.bodyMatte`, schema 25). Design: DECISIONS.md 2026-12-13 "Body effects (FX-15)". Local JVM tests pass (`:core:model` 492, `:core:project` 126); the 12 shader passes compile with glslangValidator. No Android SDK here, so the build and Android tests come from CI. Next step: CI, merge, then FX-16 (arm and leg tracking with the Pose Landmarker Heavy model).

Phone checks for the owner (GT 50 Pro; import a segmentation model such as selfie_segmenter.tflite in AI Studio first):
1. Tap a video of a person › Style: the panel has two tabs, **Video effects** and **Body effects**. A photo shows only Video effects.
2. Body effects › Neon Outline: a progress card while the person is found, then a neon line around the person plays on that clip. The background is still there (not removed).
3. Try Glow Aura, Colour Pop, Background Blur and Background Colour: each follows the person as they move; hair and hands look clean enough.
4. Tap another body tile: it replaces the first without finding the person again (no second progress card).
5. Put a Video effect and a Body effect on the same clip: both show. Undo once takes the body effect and the matte off together.
6. Export a short clip with Fire Edge or Electric Edge: the export matches the preview.
7. Play a 1080p clip with Background Blur: playback stays smooth.

## Style tab, part 1: Video effects (FX-14), 0.13.0-style

Owner request 2026-12-13. A selected video or photo clip has a **Style** tool (first in its toolbar); its panel shows the Video effects tab: None and 20 new effects. Body effects (FX-15 segmentation, FX-16 pose with the Heavy model) are the next two parts. Local JVM tests pass (`:core:model` 490, `:core:project` 123); no Android SDK here, so build and Android tests come from CI. Next step: CI, merge, then FX-15.

Phone checks for the owner (GT 50 Pro):
1. Tap a video clip: **Style** is the first tool. Tap it: the Style panel shows the **Video effects** tab, a None tile and 20 moving tiles.
2. Tap a tile (for example Comic): the effect plays once on that clip only; other clips and text are unchanged.
3. Tap another tile: it replaces the first (only one purple effect bar over the clip). Move the Strength slider: the preview follows; Undo takes the whole slide back in one step.
4. Tap None: the effect is gone and the clip is selected again.
5. Export a short video with a few Style effects: the exported video looks like the preview (Light Rays, Bokeh, CRT TV, Watercolor are good ones to compare).
6. Play a clip with Oil Paint or Light Rays at 1080p: playback stays smooth (no new stutter compared with other effects).

## Video Remove background refused on phone clips (AI-06 fix), 0.12.5-cutoutfix

Cause and fix: HANDOFF.md "Latest work", DECISIONS.md 2026-12-13 "A cut-out may start less than a frame after its clip". Local JVM: `CutoutEditsTest` 4/4. CI run 49157961542 (commit 8164ba2, 0.12.5-cutoutfix, with main through PR #44): unit 1003 tests, 999 passed, 0 failed, 4 skipped; emulator 81 tests, 79 passed, 0 failed, 2 skipped.

Phone check (GT 50 Pro), pending for the owner: run Remove background on the same 3 s clip (593802.mp4); the cut-out should now replace the picture, with no red error, and the sound should stay in sync.

## Colour clips (PRJ-23), 0.12.4-colourclip

Owner report 2026-12-13: the colour picked for a new project had no item on the timeline and showed behind photos and videos that were moved or made smaller. Now the colour is a colour clip (CapCut-style) and the canvas is black. Design: DECISIONS.md 2026-12-13 "Colour clips replace the canvas colour (PRJ-23)". What builds: `:core:model` and `:core:project` compile and all their tests pass locally (495 and 129, JVM, through a side settings file; no Android SDK here), including `ColorClipsTest` 6/6 and `ManifestV24Test` 6/6. Android modules build only on CI: CI run 49147370427 (commit 3da5caf, 0.12.4-colourclip): unit 993 tests, 989 passed, 0 failed, 4 skipped; emulator 80 tests, 78 passed, 0 failed, 2 skipped (including `ColourClipRenderTest`). After merging `main` (PR #42): CI run 49151097222 (commit 9e3d15b, `main` with PR #42 merged in): unit 1002 tests, 998 passed, 0 failed, 4 skipped; emulator 81 tests, 79 passed, 0 failed, 2 skipped. Merged in PR #44. Exact next step: the phone checks below.

Phone checks for the owner (GT 50 Pro):
1. New project › 9:16 portrait › under **Or start with a colour** pick a colour (or type a hex) › **Start with this colour**: the editor opens with a 5-second block of that colour on the main track, and the preview shows the colour.
2. Tap the colour block: it is selected; drag its ends to make it longer or shorter; **Duration** sets an exact length; **Colour** changes it (try a few swatches); **Delete** removes it and the preview goes black.
3. With the playhead on the colour clip, **Add media** › pick a photo or video: it goes on the main track right after the colour, not on top of it. Move or shrink that photo or video: black shows around it, not the colour.
4. **Overlay** a photo while the playhead is on the colour clip: the photo sits on a track above the colour clip; shrink it: the colour shows around it. Export: the video matches the preview.
5. **Colour clip** on the main bar adds a new colour block at the playhead in the last colour you chose.
6. New project › **Add videos and photos**: no colour clip is made and the canvas is black.
7. Open a project you made on a coloured canvas (0.11.3 to 0.12.3): it looks the same as before; its colour is now a block on a new bottom track under everything; delete it if you don't want the colour.

## Caption languages and bigger Whisper models (AI-03, AI-01), 0.12.3-langs

The owner's answer 2026-12-13. Design: DECISIONS.md 2026-12-13 "Caption languages and every Whisper size". What builds: nothing locally (Google's Maven is blocked in this session); CI run 49143654268 (commit 58ce500, 0.12.3-langs, with main's app icon merged in): unit 988 tests, 984 passed, 0 failed, 4 skipped; emulator 81 tests, 79 passed, 0 failed, 2 skipped (`SpeechJobsTest.whisperCaptionsKeepOneLanguage`: Whisper tiny in 1.87 s, both pieces English, the chosen-English run too). Exact next step: merge PR #42.

Phone checks for the owner (GT 50 Pro):
1. Select the song clip, tap **Auto captions**: the toolbar shows Auto, Filipino, English and more. Tap **Filipino**: captions come out in Filipino. Tap Auto captions again: Filipino is marked.
2. Import `sherpa-onnx-whisper-small.tar.bz2` (from sherpa-onnx's GitHub releases, asr-models) in AI Studio: it imports and loads; captions on the same song are better than with tiny. Note how long they take.
3. Optional: import medium or large-v3 (or turbo): the import message warns that it is slow. Caption a 10-second clip and note how long it takes and whether the phone gets warm.

## Auto captions fix (AI-03), 0.12.2-captions

The owner's report 2026-12-13 (captions on a Tagalog song looked wrong). Design: DECISIONS.md 2026-12-13 "Auto captions keep one language". What builds: CI only; green in run 49143654268 with the language work (PR #42). New tests: `SpeechCleanupTest` (JVM, 4), emulator `SpeechJobsTest.whisperCaptionsKeepOneLanguage`. Exact next step: merge PR #42.

Phone checks for the owner (GT 50 Pro):
1. Run Auto captions again on the same song clip with Whisper tiny: every caption is in Tagalog-looking words (no Japanese, Korean or Vietnamese pieces), no "[Music]", "*sad*" or "kong kong kong" captions. Expect the words themselves to still be wrong in places: that is the tiny model on singing.
2. Run Auto captions on a clip of ordinary speech (English, then Tagalog): captions as good as before or better, and the timing still follows the voice.

## App icon (Iso Stack), 0.12.1-icon

The owner picked Iso Stack on 2026-12-13. Adaptive icon (background, foreground, monochrome), round icon, manifest entries; art in docs/brand/. No Android SDK in this session: the build result comes from CI.

Phone checks for the owner (GT 50 Pro):
1. After updating, the home screen and app drawer show three stacked layers (blue, purple, cyan-green) with a dark play triangle on the top one, on a dark navy background, not the default Android icon.
2. Turn on themed icons (XOS wallpaper and style settings, if offered): the icon turns one colour and stays readable.
3. Recent apps and Settings › Apps show the same icon.

## Font library (TXT-15), 0.12.0-fonts

Owner request 2026-12-13. Design: DECISIONS.md 2026-12-13 "Font library (TXT-15)"; the fonts: docs/FONTS.md. What builds: `:core:model` and `:core:project` compile and all their tests pass locally (489 and 123, JVM, through a side settings file; no Android SDK here), including `BundledFontsTest` 5/5 and `ManifestV23Test` 3/3. Android modules build only on CI: CI run 49119464593 (commit d3bdb54, 0.12.0-fonts): unit 979 tests, 975 passed, 0 failed, 4 skipped; emulator 80 tests, 78 passed, 0 failed, 2 skipped (both `FontParityTest` tests passed; their PSNR values were not in the log filter, added now); APK 80,942,681 bytes. Light theme: the owner chose to keep dark only (2026-12-13). Exact next step: merge the PR when the run on its last commit is green, then the phone checks below.

Phone checks for the owner (GT 50 Pro):
1. Add a text, open Style › Fonts: chips All, Favourites, Recent, My Fonts and the ten groups; every tile is drawn in its own font; scrolling the 150 fonts stays smooth.
2. Tap a few fonts: the preview changes at once; colour, outline, shadow and size stay as they were. Undo goes back one font at a time.
3. Star two fonts, close and reopen the app: they are under Favourites; the fonts you used are under Recent.
4. Search "script", try A–Z, and **My text** (tiles show your words).
5. Import a TTF and an OTF: they appear under My Fonts; import the same file again: "already in My Fonts". Rename one (⋮ › Rename), delete the other (⋮ › Delete).
6. Styles › Bold italic: Weight slider on Montserrat (smooth from Thin to Black) and on Lato (switches to Bold at 600); Strikethrough. Styles › Gradient: pick Fire, change a colour, add a colour, turn the angle. Spacing › Direction Right to left with Arabic or Hebrew text.
7. Export at 1080p and 4K (if offered) with several fonts, a gradient and an animated text: the video matches the preview, nothing clipped.
8. Settings › About › Open-source licences lists the fonts with their licences. Note the APK size against the previous one.

## Lasting text (TXT-14), 0.11.4-lasting

Owner request 2026-12-13. Design: DECISIONS.md 2026-12-13 "Lasting text (TXT-14)". What builds: `:core:model` and `:core:project` compile and all their tests pass locally (484 and 120, JVM, through a side settings file; no Android SDK here), including `LastingTextTest` 7/7 and `ManifestV22Test` 3/3. Android modules build only on CI. CI run 49104022390 (commit bc4becc, 0.11.4-lasting): unit 962 tests, 958 passed, 0 failed, 4 skipped; emulator 78 tests, 76 passed, 0 failed, 2 skipped; lasting text export vs renderFrame 45.22–45.29 dB. Exact next step: merge PR #39 when the run on its last commit is green, then the phone checks below.

Phone checks for the owner (GT 50 Pro):
1. Add a text, tap it: the toolbar shows **Lasting text** (Off) after Presets. Tap it: it turns On and the text's block on the timeline runs from the start to the end of the video.
2. Play the video and export it: the text shows from the first frame to the last in both.
3. Add another clip at the end, or delete one: the lasting text grows or shrinks with the video.
4. Give the text an In and an Out animation: the In plays at the start of the video, the Out at the end.
5. Trim the lasting text by hand: the switch turns Off and your trim stays. Undo turns it back On.
6. Open a project made with an older version: it looks exactly as before and no text is lasting.

## Project background colour (PRJ-22), 0.11.3-bg

Owner request 2026-12-13. Design: DECISIONS.md 2026-12-13 "Project background colour (PRJ-22)". What builds: `:core:model` and `:core:project` compile and all their tests pass locally (586, JVM, through a side settings file; no Android SDK here). Android modules build only on CI. CI run 49098017609 (commit 9902ec1, 0.11.3-bg): unit 943 tests, 939 passed, 0 failed, 4 skipped; emulator 77 tests, 75 passed, 0 failed, 2 skipped. Merged in PR #38 (green again after `main` was merged in: unit 951 tests, 0 failed; emulator 77 tests, 0 failed). Next: the owner's phone checks below.

Phone checks for the owner (GT 50 Pro):
1. Projects › New project: the sheet shows Shape, a canvas preview and 40 colour swatches; tapping a swatch, typing a hex value (for example `#FF5500`) or R, G, B values changes the preview.
2. Pick 9:16 portrait and a colour, tap **Start with just the colour**: the editor opens on an empty 1080 × 1920 project whose preview is that colour. Add a text and an overlay photo, pinch the photo smaller: the colour shows around it. Export: the video is 1080 × 1920 with the same colour around the photo.
3. New project again: the sheet starts with the shape and colour used last. **Add videos and photos** opens the photo picker as before; Cancel creates nothing.
4. In a project with a video, pinch the main clip smaller: the colour shows around it in the preview and the export.
5. Project menu › Project settings › Background colour: change it; the preview follows; Undo brings the old colour back.
6. An older project (made before this version) still shows black around a smaller clip.

## Cleaner background removal edges (AI-05, AI-06), 0.11.2-edges

Design: DECISIONS.md 2026-12-13 "Cleaner background removal edges". Local JVM (side settings file, no Android SDK here): `MatteRefinerTest` 8/8 and all `:core:model` tests. Android modules (`VideoMatte`, `VisionJobs`) build only on CI. CI run 49090675675 (commit eecf9fa, 0.11.2-edges): unit 942 tests, 938 passed, 0 failed, 4 skipped; emulator 76 tests, 74 passed, 0 failed, 2 skipped. Emulator video cut-out (30 frames, 360×448): 3.97 s, was 1.69 s before the refinement (cut-out job only).

Phone checks (GT 50 Pro), pending for the owner:
1. Run Remove background again on the same talking-head clip: the shirt edge should be smooth, with no blue patches by the hair or the hand.
2. Edges should not shimmer during playback, and a fast hand movement should not leave a trail.
3. Note how long the cut-out job takes compared with before (it does a little more work per frame); playback and export speed should be the same.
4. Remove background on a photo: same clean edge.

## Backlog item 2 (Alight Motion-style keyframes with easing curves)

Plan and design: DECISIONS.md 2026-12-13 "Backlog item 2 Part A".

- **Part A (KF-09 engine, KF-10 curve editor), 0.11.0-b2a.** `:core:model` and `:core:project` compile and all their tests pass locally (566, JVM, through a side settings file; no Android SDK here). Android modules build only on CI. CI run 49079855160 (commit c4fdf8e, 0.11.0-b2a): unit 923 tests, 919 passed, 0 failed, 4 skipped; emulator 75 tests, 73 passed, 0 failed, 2 skipped.
- **Part B (KF-11, per-property keyframes), 0.11.1-b2b.** `:core:model` and `:core:project` tests pass locally (579). CI run 49084997985 (commit 9d177f6, 0.11.1-b2b): unit 934 tests, 930 passed, 0 failed, 4 skipped; emulator 76 tests, 74 passed, 0 failed, 2 skipped; PR #36. Part A merged in PR #35.
- **Phone checks for Part B (owner, GT 50 Pro), pending:**
  6. Select a photo › Transform › Advanced › Position: tap the diamond at the right of the tabs, move the playhead 2 s and drag the photo: only position moves between the two keys.
  7. On the Rotate tab, tap its diamond at a third time and turn the photo at a fourth: rotation moves on its own beat; position keeps its own.
  8. Tap a diamond on the timeline that keys two properties: **All properties**, Position and Rotation appear; pick Rotation, tap Overshoot: only the turn overshoots. **Delete rotation key** leaves the position key.
  9. Open a project made before this version: everything moves as before.
- **Phone checks (owner, GT 50 Pro), pending:**
  1. Open a project saved by the previous version: every keyframed clip moves exactly as before.
  2. Keyframe a photo's position from left to centre, select the first diamond, tap **Overshoot**: in the preview it slides past the centre and settles back; export a 3 s clip and compare.
  3. **Custom curve**: drag the right point above the shaded square and the left one below it; the line under the title names the segment's length; playback stays smooth with 3 clips animating at once.
  4. A fade from 0% to 100% opacity with Overshoot never flashes brighter than the clip; a zoom from 1.0 to 0.1 with a curve pulled below the square never flips the picture.
  5. Split a clip in the middle of an overshoot: the motion across the cut looks the same as before the split.

## Stabilizer fix (VID-16, 0.10.2-stab)

The owner's phone test (2026-12-13, two screen recordings, Off and High) showed that with Stabilize › High the picture tilted and moved inside the preview, spilling past the clip's box, with black wedges at its edges. The cause was that the turn was applied to the clip's whole box on the canvas. Now the box stays exactly where it is and only the picture inside turns and shifts, always kept inside the picture (details in HANDOFF.md). `:core:model` tests pass locally; Android modules build only on CI. CI run 49074569968 (commit d4d4667, 0.10.2-stab): unit 909 tests, 905 passed, 0 failed, 4 skipped; emulator 74 tests, 72 passed, 0 failed, 2 skipped.

### Phone checks for the owner (GT 50 Pro, stabilizer fix)

1. The same shaky clip from the recording › Stabilize › High: while it plays, the picture's box keeps straight, unmoving edges; no black corners or wedges appear anywhere in it.
2. The same with Low and Medium; then Off returns the original.
3. Export the High version and play it: no black edges and no tilted borders in the file either.
4. A very shaky clip (camera swinging to another part of the room) stays steadier but may still drift: corrections larger than the margin are limited so that edges never show.

## Backlog item 1 (text animations, effects, transitions)

Plan: DECISIONS.md 2026-12-12 "Post-Milestone 9 backlog item 1 in two parts, version code 32".

- **Part A (TXT-13, 88 effect-heavy text animations), 0.10.0-b1a.** Builds: `:core:model` compiles and all its tests pass locally (JVM); the Android modules build only on CI (no Android SDK here). CI run 49040934330 (ccbc1cc): unit 906 tests, 902 passed, 0 failed, 4 skipped; emulator 71 tests, 69 passed, 0 failed, 2 skipped. Merged in PR #32.
- **Part B (FX-12: 11 effects; FX-13: 14 transitions), 0.10.1-b1b.** `:core:model` tests pass locally; shaders compile with glslangValidator. CI run 49055099569 (commit 0601f44, 0.10.1-b1b): unit 906 tests, 902 passed, 0 failed, 4 skipped; emulator (rerun) 73 tests, 71 passed, 0 failed, 2 skipped (first attempt: 1 unrelated proxy-frame failure, see HANDOFF.md). Next step: merge, then backlog item 2 in its own thread.
- **Phone checks (owner, GT 50 Pro), pending (Part A items 1 to 4, Part B items 5 and 6):**
  1. Text sheet › Animations: In, Out and Loop each end with the new presets (In from Glitch In, Out from Glitch Out, Loop from Glitch); every tile moves; search "glitch", "neon", "rainbow" finds them.
  2. Apply Glitch In, Pixel In, RGB In, Rainbow In, TV On to a title: preview plays smoothly (no stutter compared with Fade In), and the export looks the same as the preview.
  3. Loop › Rainbow, Wavy, Hologram, Neon on a white title with an outline: the outline stays dark while the letters change colour; nothing flashes harshly.
  4. Out › TV Off, Melt, Shatter Out, Sink: export a 5 s clip and compare with the preview.
  5. Effects: each group ends with the new effects (Basic: Duotone, Sketch, Emboss, Letterbox; Lens: Double Vision; Retro: Posterize, Halftone, Night Vision; Distort: Glass Tiles; Light: Thermal, Fog). Apply each to a video: preview stays smooth, and an export looks like the preview.
  6. Transitions: the 14 new ones in their tabs (Basic: Light Fade, Flash; Slide: Elastic Slide, Split, Squeeze; Wipe: Diamond, Barn Doors, Blinds, Checkerboard, Shutter; Camera: Pixelate, Ripple, Zoom Blur, Swirl). Play each at a cut and export one with three of them.

## Milestone 9 (release)

Plan: DECISIONS.md 2026-12-12 "Milestone 9 in two parts". SET-08 DROPPED by the owner (English only).

- **Part A (accessibility, UI-09), 0.9.0-m9a, PR #30.** `A11yAudit` at 100% and 200% font size on every screen. Push CI run 49026308852 (483ee95): unit 896 tests, 893 passed, 0 failed, 3 skipped. Emulator: see HANDOFF.md.
- **Part B (docs, licences, completion report: QA-06, QA-07, QA-08), 0.9.1-m9b.** README.md, docs/USER_GUIDE.md, BUILD.md, INSTALL.md; licence table, Settings › About › Open-source licences, CI licence check; docs/COMPLETION_REPORT.md with `FeatureReportTest`, `DocsLinksTest`. Local JVM: all `:core:model` tests pass, including the two new ones.
- **Exact next step:** CI green for Part B (push and emulator), PR, merge; then the Milestone 9 report and the post-Milestone 9 backlog (text animations, then the keyframe easing engine).

### Phone checks for the owner (GT 50 Pro, Milestone 9)

1. Phone Settings › Display › Font size at the largest, then open Projects, the editor, Settings, Effects Studio and AI Studio: no label is cut off mid-word, the Export button and the time (MM:SS / MM:SS) stay readable, the timeline's track names fit.
2. Turn on TalkBack and swipe through the editor's toolbar, a selected clip's tools and the Projects screen: every button says its name (the + button says "New project").
3. In the editor, tap the small buttons (main-track speaker, layer badges) with a thumb: each responds without hitting its neighbour.
4. Settings › About › **Open-source licences**: the list opens, each "Show licence text" shows the full text, and the six fonts are listed.
5. Back at normal font size, check the editor looks as before (no layout changes at 100%).

## Milestone 8 Part E (highlights, auto enhance; CI fully green)

AI-13, AI-14: TESTED (CI run 49010713669 (commit 69a9be5, 0.8.5-m8e): unit 876 tests, 873 passed, 0 failed, 3 skipped; emulator 70 tests, 68 passed, 0 failed, 2 skipped). AI-11, AI-15, AI-16, VID-17, EXP-15: BLOCKED (reasons in FEATURES.md; DECISIONS.md 2026-12-12 "Milestone 8 Part E").

- **Local JVM runs:** `HighlightsTest`, `HighlightEditsTest`, `AutoEnhanceTest`, and all `:core:model` and `:core:project` tests pass (592).
- **Exact next step:** PR, merge; then the Milestone 8 report and Milestone 9.

### Owner decisions needed (Milestone 8 blocked items)

1. Voice isolation (AI-11): approve a newer sherpa-onnx build or a custom binding with source separation, or leave it out.
2. Translation and script help (AI-15, AI-16): choose a language-model runtime (MediaPipe `tasks-genai`, experimental, or LiteRT-LM, a new runtime) and a model file, or leave them out.
3. Frame interpolation (VID-17): approve a flow model runtime, or leave it out.
4. MOV export (EXP-15): stays out unless the locked decision changes.

### Phone checks for the owner (GT 50 Pro, Part E)

1. Select a long video (a minute or more, with talking or action) › **Highlights**: progress shows, then Keep 15 s / 30 s (and 60 s on long clips) and Mark. **Keep 15 s**: the clip becomes about 15 s of its liveliest moments, sound in step; Undo restores it.
2. **Mark** instead: "Highlight" markers appear at the start of those moments.
3. Select a dark or yellowish video › **Auto enhance**: it gets brighter and more neutral; open **Adjust** to see the values; Undo removes them.
4. **Auto enhance** on a photo: same, on a well-lit photo it says nothing needed changing.
5. Time **Highlights** on a 4K clip and note whether the phone gets hot.

## Milestone 8 Part D (stabilize, track, smart reframe; merged in PR #28, CI fully green)

VID-16, VID-18: TESTED; AI-12: IMPLEMENTED (CI run 49001935333 (commit 33477a5, 0.8.4-m8d): unit 867 tests, 864 passed, 0 failed, 3 skipped; emulator 68 tests, 66 passed, 0 failed, 2 skipped), manifest schema 18. Design: DECISIONS.md 2026-12-12 "Milestone 8 Part D: stabilization and tracking without models".

- **Local JVM runs:** `MotionEstimatorTest`, `StabilizationTest`, `StabilizeEditsTest`, `PointTrackerTest`, `FollowEditsTest`, `ManifestV18Test`, and all `:core:model` and `:core:project` tests pass.
- **Not tested automatically:** Smart reframe's detector step (CI has detection models only for photos in `VisionJobsTest`; the subject path → keyframes step is covered by `FollowEditsTest`).
- **Exact next step:** done (PR #28 merged, merge 8cffd66).

### Phone checks for the owner (GT 50 Pro, Part D)

1. Film a few seconds walking with the phone held loosely. Select the clip › **Stabilize** › **Medium**: progress shows, then the clip plays visibly steadier and slightly zoomed in. Export it: the export is just as steady.
2. Try **Low** and **High** (no new measuring; instant), then **Off**: the original returns.
3. Stabilize a clip where a person walks across a still shot: the background should stay still (the person must not drag the picture).
4. Put a sticker or text over a video, centre it on something that moves (a face, a car), select it › **Track**: the sticker follows it; Undo removes all of it in one step.
5. **Track** on something that leaves the picture: the message says when it was lost and the sticker stops there.
6. With a face detection model imported, set the project to 9:16, select a 16:9 clip of a person › **Smart reframe**: the clip fills the frame and pans to keep the face in view.
7. Stabilize a 4K clip: note how long the measuring takes and whether preview playback stays smooth.

## Milestone 8 Part C (scenes, beats, line up, track groups; merged in PR #27, CI fully green)

VID-13, AUD-15, AUD-16, TL-07: TESTED (CI run 48993451592 (commit e8ab347, 0.8.3-m8c): unit 853 tests, 850 passed, 0 failed, 3 skipped; emulator 65 tests, 63 passed, 0 failed, 2 skipped), manifest schema 17. Design: DECISIONS.md 2026-12-12 "Milestone 8 Part C: sound and picture analysis without models", "Track groups (TL-07)".

- **Local JVM runs:** `OnsetEnvelopeTest`, `BeatTrackerTest`, `SoundAlignTest`, `SceneDetectorTest`, `SoundSyncEditsTest`, `SceneEditsTest`, `TrackGroupTest`, `ManifestV17Test`, and all `:core:model` and `:core:project` tests pass.
- **Exact next step:** done (PR #27 merged, merge f8d56d2).

### Phone checks for the owner (GT 50 Pro, Part C)

1. Select a video made of several shots › **Scenes**: progress shows, then "Split at N" and "Mark N". Split: the clip and its sound split exactly where the shots change; Undo puts it back.
2. **Scenes** on a single steady shot (camera moving): it says there are no scene changes.
3. Select a music clip › **Beats**: "Beat" markers land on the beat (play it and watch the playhead cross them).
4. Record the same moment with the camera and a separate recorder (or phone voice recorder), put both on the timeline, select both › **Line up**: the separate recording moves so the two sound in step (no echo when both play).
5. **Line up** on two unrelated clips: it says they don't match and nothing moves.
6. Track header menu › **Group with…** › another track: both headers show a coloured edge; Lock one, both lock; Mute one, both mute; **Leave Group 1** ends it.
7. On a 4K clip, time how long **Scenes** takes and whether the phone gets hot.

## Milestone 8 Part B2 (reverse, merged in PR #26, CI fully green)

CI run 48984937335 (commit ab5be72, 0.8.2-m8b2): unit 829 tests, 826 passed, 0 failed, 3 skipped; emulator 63 tests, 61 passed, 0 failed, 2 skipped; APK 0.8.2-m8b2 (versionCode 26) 54,805,434 bytes on `debug-latest`.

VID-15 reverse: TESTED (FEATURES.md), manifest schema 16. Design: DECISIONS.md 2026-12-12 "Reverse (VID-15) as a pre-rendered copy".

- **Local JVM runs:** `ReverseEditsTest` 4/4, `ManifestV16Test` 3/3, all `:core:model` and `:core:project` tests.
- **Emulator:** `ReverseVideoTest` 3/3 (frame order exact, sound reversed, silent video, Cancel). Two red runs on the way: a stalled decoder when the part reaches the file's end (fixed in ab5be72: the decoder is never flushed straight after start, and is restarted after end of stream).
- **Exact next step:** done (PR #26 merged, merge baae90d).

### Phone checks for the owner (GT 50 Pro, Part B2)

1. Select a video clip with sound › **Reverse**: progress shows over the preview with Cancel; then the clip plays backwards, its sound backwards too, and the reversed copy appears in the project's media.
2. Tap **Reverse** again: the clip plays forwards at once (no new render), same footage.
3. Reverse, Undo, Reverse: the second time reuses the copy (no render).
4. Start a Reverse on a long 4K clip and press Cancel: nothing changes and no partial file is left in the media.
5. Reverse a 4K 60 fps clip: note how long it takes and whether the phone gets hot; the copy plays smoothly in the preview.
6. Export a project with a reversed clip: it plays backwards in the export, sound in sync.
7. Reverse a ramped clip (Speed › Curve › Hero): the ramp is mirrored and plays backwards.
8. Try an HDR video: a message says it can't be reversed yet.

## Milestone 8 Part B1 (speed ramps, merged in PR #25, CI fully green)

CI run 48972317619 (commit c481d8b, 0.8.1-m8b): unit 822 tests, 819 passed, 0 failed, 3 skipped; emulator 60 tests, 58 passed, 0 failed, 2 skipped; APK 0.8.1-m8b (versionCode 25) 54,771,242 bytes on `debug-latest`. `RampRenderTest`: a Montage ramp showed the same frame as each source time rendered on its own, at all 10 sampled times, in preview and export.

VID-14 speed ramps: IMPLEMENTED (FEATURES.md), manifest schema 15. Design: DECISIONS.md 2026-12-12 "Speed ramps (VID-14)".

- **Local JVM runs:** `SpeedCurveTest` 7/7, `RampEditsTest` 7/7, `ManifestV15Test` 3/3, all `:core:model` and `:core:project` tests; the audio mix package compiled and tested on the JVM: `SpeedRampSoundTest` 4/4, `SpeedStageTest` 5/5.
- **Exact next step:** done (PR #25 merged, merge 29980cd).

### Phone checks for the owner (GT 50 Pro)

1. Select a video clip with sound › **Speed** › **Curve** › **Montage**: the clip gets a different length, plays fast, slows in the middle, then fast again; its sound follows in step (with Keep pitch on, the voice keeps its pitch).
2. With a ramp, move the playhead along the clip: the dot on the small graph follows the nearest point. Drag **Point speed** and release: the clip's length changes, the same footage still shows from start to end.
3. **Add point** at the playhead, then **Delete point**: each is one Undo step.
4. Split a ramped clip and trim its head: playback across the cut shows no jump.
5. Export a project with a ramped clip: the export plays the same as the preview, sound in sync.
6. Play a ramped 4K clip in the preview: playback stays smooth at the fast parts (report if it stutters).
7. **None** returns the clip to 1x showing the same footage.
8. Play a clip at 2x frame by frame (or a ramp's fast part): report if it ever seems to show the previous frame (the emulator showed this at some times, HANDOFF.md open problems).

## Milestone 8 Part A (masks and video background removal, CI fully green)

CI run 48961017560 (commit 2a53062, 0.8.0-m8a): unit 800 tests, 797 passed, 0 failed, 3 skipped; emulator 59 tests, 57 passed, 0 failed, 2 skipped; APK 0.8.0-m8a (versionCode 24) 54,740,686 bytes on `debug-latest`. `VisionJobsTest`: video cut-out of 360×448, 30 frames in 1.69 s, 55% kept, matte corners 0, centre 255.

VID-12 shape masks and AI-06 video background removal: IMPLEMENTED (FEATURES.md), manifest schema 14. Design: DECISIONS.md 2026-12-12 "Milestone 8 in parts", "Shape masks (VID-12)", "AI-06 as packed-alpha video, not a separate matte track".

- **Local JVM runs (no Android SDK here; JVM modules built through a side settings file):** all `:core:model` tests pass (including new `ClipMaskTest` 7/7, `PackedAlphaMathTest` 6/6, `CutoutEditsTest` 3/3) and all `:core:project` tests pass (including `ManifestV14Test` 3/3).
- **Exact next step:** merge PR #24, then Part B (VID-14 speed ramps, VID-15 reverse).

### Phone checks pending for the owner (GT 50 Pro, Milestone 8 Part A)

1. Select a video clip › **Mask** › **Circle**: only a soft-edged circle of the clip shows, the track below (or black) around it. Try **Size**, **Feather**, **Move X/Y**, **Rotate**, **Invert**, then **Rectangle** with **Round**, **Linear** and **Mirror**. Each change is one Undo step.
2. Move, zoom and turn the masked clip on the preview: the mask follows the clip.
3. Export a project with a masked overlay: the export looks like the preview.
4. Playback with two masked overlays stays smooth (no slower than without masks).
5. With `selfie_segmenter.tflite` imported: select a video clip of a person › **Remove background**: progress with Cancel; then the person over the track below. Note how long a 10 s 1080p clip takes and whether the phone gets warm.
6. Play and export the cut-out clip: the person's edges stay on the person while they move (no lag of the cut-out), the sound is the original's, and Undo brings the original picture back.
7. Cancel a video background removal halfway: nothing is added, no leftover file.
8. Try an HDR video (if the phone records HDR): it is refused with a reason.

## Milestone 7 Part C (MediaPipe picture tools, CI fully green)

CI run 48953787444 (commit 435fac7, 0.7.2-m7c): unit 780 tests, 777 passed, 0 failed, 3 skipped; emulator 56 tests, 54 passed, 0 failed, 2 skipped. On the emulator (`VisionJobsTest`): renamed files recognised by content; cut-out of portrait.jpg in 269 ms, 51% kept, corners alpha 0, centre 255; BlazeFace found the face (score 0.92); EfficientDet-Lite0 found the cats; the GPU was refused ("Failed to compile model") and the model stayed on the CPU with that reason.

AI-05 Remove background (photo clips), AI-07 face and object detection (AI Studio › Try on a photo), AI-09 CPU or GPU for picture models: IMPLEMENTED (FEATURES.md). AI-06 (video matte) moved to Milestone 8 (DECISIONS.md 2026-12-12). New module `:ai:vision` (MediaPipe Tasks vision 1.3.0). Local JVM: `VisionModelsTest` 2/2, `ModelDetectorTest` 9/9, `ModelImportTest` 8/8. Robolectric `AiStudioTest` and `EditorAiTest` passed in the same run.

### Phone checks pending for the owner (GT 50 Pro, Milestone 7 Part C)

1. On a computer, download from MediaPipe's model pages (ai.google.dev, "MediaPipe Solutions"): `selfie_segmenter.tflite` (Image segmentation), `blaze_face_short_range.tflite` (Face detection) and `efficientdet_lite0.tflite` (Object detection). Copy them to the phone, rename one if you like, and import each: they appear under Subject segmentation, Face detection and Object detection.
2. Each picture model's card: tap **GPU**. Either it says it now runs on the GPU (with the load time), or it stays on the CPU and says why. Note which, and the load times on CPU and GPU.
3. Face detection card › **Try on a photo**: boxes around the faces, with scores. Same with object detection on a photo of pets, cars or people.
4. Editor: select a photo clip of a person › **Remove background**: progress strip with Cancel, then the person without the background, with the track below (or the background colour) showing through. Undo brings the photo back. Export and check the cut-out looks the same as the preview.
5. Remove background on a photo with no person (a landscape) with the selfie model: it says no subject was found, and nothing changes.
6. Check the app still has no internet access: Android Settings › Apps › VEDIT Studio › permissions lists no network permission.

## Milestone 7 Part B (speech tools in the editor, CI fully green)

CI run 48918161270 (commit 724d9a6, 0.7.1-m7b): unit 777 tests, 774 passed, 0 failed, 3 skipped; emulator 55 tests, 53 passed, 0 failed, 2 skipped; APK 0.7.1-m7b (versionCode 22) on `debug-latest`. `SpeechJobsTest` on the emulator: speech 0.39–6.21 s, transcript in 1.16 s, cleaned copy the full 6.625 s.

AI-03 Auto captions, AI-04 Cut pauses, AI-08 Read aloud, AI-10 Reduce noise, all IMPLEMENTED (FEATURES.md). Schema 13 (`Clip.wordTimes`). Local JVM: all `:core:model` and `:core:project` tests pass (458), including `SpeechPartBTest` 4/4, `CaptionEditsTest` 3/3, `CleanedSoundEditsTest` 1/1, `SpeechAudioTest` 2/2, `ManifestV13Test`. Robolectric `EditorAiTest` (2) passed; Read aloud has no automated run with a real voice model.

### Phone checks pending for the owner (GT 50 Pro, Milestone 7 Part B)

1. Import `silero_vad.onnx` and a speech-to-text model (Whisper tiny.en or Moonshine). Select a video where someone talks: **Auto captions** and **Cut pauses** appear in its tools. Without the models they don't.
2. Auto captions: a strip with progress and Cancel over the preview; then a "Captions" subtitle track whose lines match the speech. Apply a word-by-word caption animation: the words light up with the voice. Export and check the captions look the same.
3. Cut pauses: the bar offers Over 0.4/0.7/1.0/2.0 s and Cut N (seconds); Cut removes them from picture and sound together; Undo brings them back in one step.
4. Import `gtcrn_simple.onnx`; **Reduce noise** on a noisy clip: a cleaned clip appears under it, the original is muted; play both.
5. Import a Piper (VITS) or Kokoro model; select a text clip › **Read aloud**: speech lands on an audio track at the text's start.
6. Cancel each tool halfway: nothing is added, and the editor keeps working.
7. Long clip (10 minutes) captions: note how long it takes and whether the phone gets warm.

## Milestone 7 Part A (AI engine and model manager, merged in PR #21, CI fully green)

CI run 48901517958 (workflow_dispatch, commit 981dd63): build job success, unit 762 tests, 759 passed, 0 failed, 3 skipped; manifest check OK (no INTERNET); APK 0.7.0-m7a (versionCode 21) 45,284,703 bytes on `debug-latest`; emulator 54 tests, 52 passed, 0 failed, 2 skipped (4K export, not supported by the emulator's encoder; and the existing skip). `AiEngineTest` 2/2 with real models.

AI-01, AI-02, UI-08, SET-07 IMPLEMENTED; AI-09 IN PROGRESS (CPU only for speech models, with the reason; GPU choice with Part C). User doc: docs/AI.md. Design: DECISIONS.md 2026-12-11 from "Milestone 7 in three parts".

- **Local JVM runs (no Android SDK here):** `ModelDetectorTest` 9/9, `ModelChecksTest` 6/6, `AiWireTest` 1/1, `ModelImportTest` 8/8. A real `sherpa-onnx-moonshine-tiny-en-int8.tar.bz2` (107 MB) imported by `ModelImport` in 10 s (5 files kept, 6 left out); `silero_vad.onnx` and `gtcrn_simple.onnx` recognised. `:ai:speech` compiled against the real sherpa-onnx 2.0.4 classes.
- **New tests pending CI:** `AiStudioTest` (Robolectric, 3); `AiEngineTest` (emulator, 2): Moonshine, Silero and GTCRN imported, loaded and run (transcribes "yellow lamps" from the model's own test recording; VAD finds speech after a second of silence; GTCRN returns the audio), and the engine process imports, refuses a duplicate, verifies, renames, refuses a fake model and removes through `AiClient`.

### Phone checks pending for the owner (GT 50 Pro, Milestone 7 Part A)

1. The bottom navigation shows **AI**; AI Studio says no models yet and lists what is supported.
2. Download on a computer and copy to the phone: `silero_vad.onnx` and `sherpa-onnx-whisper-tiny.en.tar.bz2` (or `sherpa-onnx-moonshine-tiny-en-int8.tar.bz2`) from github.com/k2-fsa/sherpa-onnx/releases (asr-models). Import each: a notification with progress and Cancel, then a card with its size, measured memory and "Loads in … s".
3. Cancel an import of the large archive halfway: nothing is kept, the free space shown is unchanged.
4. Import the same archive again: refused as already imported.
5. Check files, Rename, Remove on a model; Remove frees the space shown.
6. Settings › AI: threads and model size choices are there.
7. The editor and an open project keep working while an import runs.


## Milestone 6 Part B (export options, merged in PR #19, CI green)

EXP-08 (HEVC), EXP-10 (encoder limits shown before export), EXP-11 (history), EXP-12 (range: in to out, selected clips), EXP-13 (sound only: M4A, WAV), EXP-14 (queue), MED-16 (copy media into project), SET-06 codec default, AUD-14 (10-minute drift test), QA-02 (multi-track parity test). QA-03 and QA-05 are owner-run on the phone: procedure and template in docs/BENCHMARK.md. User doc: docs/EXPORT.md. Design: DECISIONS.md 2026-12-11 "HEVC bitrates", "Ranges, sound alone, queue and history", "Copy media into project".

- **Local JVM runs (no Android SDK here):** `ExportPartBTest` (unit) 6/6, `ExportHistoryTest` 3/3, `MediaCopiesTest` 3/3, all `:core:project` tests pass, all render/export plan tests pass; `:core:model` passes except the three doc-file tests (working-directory only; they pass on CI).
- **CI run 48885547256:** unit 735 tests, 732 passed, 3 skipped (includes `EditorExportPartBTest`); emulator 52 tests, 50 passed, 2 skipped. `ExportPartBTest`: range, M4A, WAV and the 10-minute drift test passed (picture and tone 1 µs apart after 10 minutes); HEVC skipped (emulator encoder stops at 512×512). `MultiTrackParityTest` 49.0–50.8 dB. `MediaLibraryTest` copy and cancelled copy passed.
- **Not covered by an automated test:** the export queue (EXP-14) end to end.

### Phone checks pending for the owner (GT 50 Pro, Part B)

1. Export sheet: Make (Video, Sound only M4A, Sound only WAV), Part (Whole, In to out, Selected clips), Codec (H.264, HEVC). The line under Estimated size names the encoder and its limits.
2. Export a 1080p clip as HEVC: the file is smaller than H.264 at the same quality and plays in the gallery.
3. Set in and out points, export In to out: only that part, picture and sound in sync. Select two clips, export Selected clips: their span.
4. Sound only M4A and WAV: files appear in Music/VEDIT Studio and play.
5. Start an export, then add a second one (Add to queue): it waits in "Waiting to export", starts by itself, Remove works. Screen off while both run.
6. Export history in the sheet: entries with size and time, a failed or cancelled one with its reason; Open, Share, Remove from list.
7. Project menu › Copy media into project: progress over the preview, then move or delete an original in the gallery and reopen the project: it still plays. Stop copying works.
8. Settings › Export defaults › Codec: HEVC preselects HEVC in the sheet.
9. QA-03 and QA-05 in docs/BENCHMARK.md: fill in the template.

## Milestone 6 Part A (preview performance, merged in PR #18, CI green)

PRV-07, PRV-08, PRV-10, SET-05, DEV-06, TL-26 and QA-04 are TESTED on CI run 48865365671: unit 720 tests, 717 passed, 3 skipped; emulator 44 tests, 43 passed, 1 skipped (`PerformanceRenderTest`: proxy vs original 31.0–32.6 dB, half-size compose 40.6–43.8 dB vs full, QA-04 trims identical). Design: DECISIONS.md 2026-12-11 from "Milestone 6 in two parts"; user doc: docs/PERFORMANCE.md.

- **Proxies (PRV-08):** made by `ProxyMaker` in `ProxyService` (mediaProcessing, Cancel, waits for exports, pauses when hot, free-space check), stored by `ProxyStore` in `no_backup/proxies`, used only by the preview (`RenderProject.proxies`), counted at their own size in the decode budget, so two 4K 60 fps clips in a transition should no longer need the "hold one side" workaround once both have proxies.
- **Adaptive resolution (PRV-07), status (PRV-10), settings (SET-05), heat (DEV-06):** see HANDOFF.md "Latest work".
- **Local JVM runs:** `ProxiesTest` 6/6, `ThermalPolicyTest` 3/3, `LargeTimelineTest` 1/1 (560 clips, edit p95 0.26 ms), `AdaptiveScaleTest` 6/6, `LargeTimelinePlanTest` 1/1 (p95 0.059 ms); all other `:core:model` and plan tests pass except the three doc-file tests, which need the repo root as working directory (they pass on CI).

### Phone checks pending for the owner (GT 50 Pro, Part A)

1. Settings › Preview: Preview resolution, Proxies, Proxy size, Delete proxy files and Hardware acceleration are there and change things.
2. A project with two 4K 60 fps videos and a transition: a notification "Making proxies for a smooth preview" appears, finishes, and the transition then plays smoothly with no "can't keep up" and no "Transition preview simplified" badge.
3. With Show preview speed on, the label shows fps, "from proxies" and, if any, dropped frames.
4. Proxies › Only when I ask, then project menu › Make proxies: the message and the notification; Cancel in the notification stops it.
5. Start an export while proxies are being made: the proxy waits and continues after the export; the export file uses the originals (full detail).
6. A long play or export on a warm phone: the heat badge, and the export notification saying it runs slower.
7. Hardware acceleration off: a 4K clip and a 1080p export are refused with a reason that names the setting; on again, all works.
8. A long project (hundreds of clips): scrolling, trimming and moving stay smooth.

## Part C (colour, complete, CI green)

COL-01..COL-08, PRV-09, VID-11 and colour keyframes (KF-05) are TESTED on `claude/project-thread-5fs6nx` (based on `main` 4588562, with `main` after PR #16 merged in). See docs/COLOR.md and the DECISIONS.md entries of 2026-12-11 from "Colour as effect clips".

- **Model:** `ColorDefs` (Adjust `color`, Chroma key `chroma_key`: effect clips with many settings, outside the effects library), `ColorGrade` (settings → working units, built-in filter added on top), `ColorMath` (CPU reference), `ToneCurve`, `CubeLut`, `ColorPresets` (14 looks), `ColorEdits` (open on a clip, LUT, filter, tab reset, before/after). Schema v12: `VideoEffect.lutId` (`Migrations.v11ToV12`, fixture `manifest-v11.json`).
- **Storage:** `LutStore` (`files/luts/<id>.cube`, `luts.json`), `EffectPreset.lutId`.
- **Engine:** `ColorGlsl` (grade and chroma shaders), `ColorRenderer` (curve texture, half-float 3D LUT textures, cached), dispatched from `EffectRenderer`; `ActiveEffect` carries the settings and LUT id; `RenderProject.lutDir`. `Compositor.kt` split into `Compositor.kt` (382 lines) and `CompositorChains.kt`.
- **Editor:** main toolbar Filters and Adjust; picture clip Filters, Adjust, Chroma key; colour clip tools; `ColorPanel` (Filters, Adjust, HSL, Curves, Wheels, LUT; hold to compare); LUT import through SAF.
- **Local results (JVM modules, this machine has no Android SDK):** `:core:model:test` and `:core:project:test` passed (all tests, including the new `ColorMathTest`, `ToneCurveTest`, `CubeLutTest`, `ColorDefsTest`, `ColorEditsTest`, `ManifestV12Test`, `LutStoreTest`); the colour shaders compile with glslangValidator 15.1.
- **CI:** run 48849308964 (commit 90d4704): unit 701 tests, 698 passed, 0 failed, 3 skipped; emulator 38 tests, 37 passed, 0 failed, 1 skipped (4K export). `ColorRenderTest`: GPU vs ColorMath worst 0.54/255 (full grade), each part alone ≤ 0.51/255; export parity YUV 44.42–44.60 dB. Fixed on the way: the HSL band lookup (a loop over a const array gave wrong hues on the emulator GPU; DECISIONS.md).
- **Not built:** a chroma key picker that samples the preview (swatches only).


## Part B (complete, merged in PR #15, VERIFIED by the owner 2026-12-11)

FX-08..FX-11 are TESTED on `claude/project-thread-8jefzm` (based on `main` 4338ad9). CI run 48799006558 (workflow_dispatch, a94646f): build job 645 unit tests, 643 passed, 0 failed, 2 skipped (almost certainly the glslang shader tests); manifest policy and APK gate passed; `debug-latest` holds 0.5.0-m5b, 28 521 249 bytes, SHA-256 99e5db13…. Emulator job (API 36): 34 tests, 33 passed, 0 failed, 1 skipped (the 4K export); both `TransitionsRenderTest` tests passed (dB figures not printed: the logcat filter lacked the tag, now added). Fixed on CI: a transition settings recompose bug and three test issues.

- **Model:** `Transition` on the track (schema v11, `Migrations.v10ToV11`), `TransitionRegistry` (16 transitions in Basic, Slide, Wipe, Camera), `Transitions` (placement centred on the cut, length kept, edge frame held when a clip has no spare footage), `TransitionEdits`, `TransitionAudio` (equal-power sound crossfade), `Transitions.prune` after every edit in `ProjectSession`.
- **Engine:** `TransitionGlsl` and `TransitionRenderer` inside `Compositor.renderFrame` (one path for preview, export and tiles); `FramePlanner` plans both clips during a transition; `MixEngine` and `AudioMixPlan` mix the crossfade.
- **Presets:** `FxPresetStore` (`fx-presets.json`, atomic write, damaged file kept as `.bad`); effect presets in the Effects panel (Mine) and Adjust (Save preset); transition presets in the Transitions panel.
- **Editor:** a clip touching the next clip gets a **Transition** tool; the panel replaces the timeline and toolbar (tabs, moving tiles, None, length, easing, settings, Crossfade sound, Apply to all cuts, Save preset, Play); the timeline shows a bow-tie mark on each cut with a transition.
- **Owner's phone check, 2026-12-11:** Part A and Part B checklists passed; 4K 60 fps export of real video 2160×3840 at about 65 Mbps. Found: shape transitions are invisible on a split of one continuous video (fix deferred), and preview shows "can't keep up" during a transition between 4K 60 fps clips. Both are listed in HANDOFF.md, Open problems.

## Part A (complete)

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

## Transition follow-ups (0.5.1-m5b, TESTED on CI run 48822184241)

Built at the owner's request after the phone check: transitions on split clips (each side plays its own frames at half speed), a preview that holds one side of a transition still when both clips can't be decoded (two 4K 60 fps videos), and a tappable button on each cut. See HANDOFF.md "Latest work", docs/TRANSITIONS.md and DECISIONS.md (2026-12-11). CI: unit 653 of 655 passed (2 skipped), emulator 33 of 34 passed (1 skipped, the 4K export). Not yet checked on the phone.

## Exact next step

0. Milestone 8 Part B2: green CI, PR, merge; then Parts C to E; see HANDOFF.md "Next steps".

1. Owner's phone checks still open: Milestone 6 Parts A and B (lists above), colour (Part C), the transition follow-ups, and QA-03/QA-05 (docs/BENCHMARK.md).
