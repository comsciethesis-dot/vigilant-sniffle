# FEATURES.md — VEDIT Studio

Every feature, its milestone (M), priority and status. Update statuses in the same commit as the code. Status definitions are in `CLAUDE.md`.

## Milestones

| M | Milestone | Done when |
|---|---|---|
| 1 | Foundation | Projects and media are created, imported, saved, backed up and recovered reliably; the APK builds in CI. |
| 2 | Core editor + render pipeline | Multi-track cutting with real preview, and a basic 1080p export from the same renderer. |
| 3 | Layers, text, keyframes | Overlays, transforms, text and subtitles, animated with keyframes; preview matches export. |
| 4 | Audio | Mixing, automation, processing and voiceover. |
| 5 | Effects, transitions, color | Shader effect framework, transitions, grading and LUTs; Effects Studio appears. |
| 6 | Export, proxies, performance | Full export options, queue, proxies, thermal and memory handling, benchmarks on the device. |
| 7 | Offline AI | Model manager, captions, silence detection, TTS, background removal, noise reduction; AI Studio appears. |
| 8 | Advanced | Masks, speed ramps, reverse, stabilization, tracking and other research-grade items. |
| 9 | Release | Full test pass, docs, licensing review, completion report. |

EXP-06, EXP-07, EXP-09 and SET-06 were pulled forward from Milestone 6 into Milestone 2 Part D with the owner's approval (2026-12-08).

Export arrives in M2, not after effects, so that every later visual feature is built into the one shared render path and checked in real exports as it lands.

## Priorities

- **MUST** — required for the milestone to count as done.
- **SHOULD** — do after the milestone's MUSTs are done and tested.
- **STRETCH** — research-grade. Attempt only once earlier milestones are solid. BLOCKED with a written reason is an acceptable outcome.

---

## 1. Infrastructure (INF)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| INF-01 | Multi-module Gradle project with version catalog | 1 | MUST | IMPLEMENTED | 9 modules; assembleDebug passed locally |
| INF-02 | Hilt, Room, DataStore, kotlinx.serialization wired up | 1 | MUST | IMPLEMENTED |  |
| INF-03 | Project-specific debug keystore used by all builds | 1 | MUST | IMPLEMENTED | Keeps updates installable without data loss. `keystore/vedit-debug.keystore`; APK signer SHA-256 C6:4D:5D:27…AD:7F checked with apksigner |
| INF-04 | GitHub Actions: build APK, unit tests, `debug-latest` pre-release with APK | 1 | MUST | IMPLEMENTED | `.github/workflows/android.yml`; CI build passed. Emulator job runs only by hand |
| INF-05 | Build check: no INTERNET permission in merged manifest | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). `verify<Variant>ManifestPolicy` + CI aapt2 check; ManifestPolicyTest 4/4; adding INTERNET made the build fail |
| INF-06 | `allowBackup=false` and data-extraction rules excluding cloud backup | 1 | MUST | TESTED | ManifestPolicyTest checks allowBackup and the rules |
| INF-07 | DEVELOPMENT_STATUS.md, DECISIONS.md, DEPENDENCIES.md created and maintained | 1 | MUST | IMPLEMENTED |  |
| INF-08 | Local log file and in-app log export (never uploaded) | 1 | SHOULD | IMPLEMENTED | Lets the owner send logs back. `files/logs/vedit.log`, rotates at 1 MB; Settings → Diagnostics |
| INF-09 | CI release gate: debug-latest gets only an APK that passes apksigner verify (project certificate), aapt2 dump badging, no `android:testOnly`, zip CRC check and `zipalign -c -P 16 4` | 3 | MUST | IMPLEMENTED | Added 2026-12-08 after the phone refused 0.3.0-m3b. `.github/scripts/check_apk.sh`; the published asset is read back and its SHA-256 compared. Locally: passes the m3b and fix1 APKs, fails a corrupted copy and a testOnly build |

## 2. App shell and UI (UI)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| UI-01 | Dark Material 3 theme, typography, consistent icon set | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Dark and true-black themes |
| UI-02 | Bottom navigation showing only working sections | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Projects, Settings in M1 |
| UI-03 | Shared components: progress, error, empty state, confirm dialog | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). `:core:ui` Components.kt |
| UI-04 | Portrait layouts for projects and settings | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist) |
| UI-05 | Portrait editor workspace (CapCut-style; owner decision 2026-12-07, was landscape) | 2 | MUST | TESTED | was VERIFIED 2026-12-08; the Part B2 change below awaits the owner's check on the phone. **Part B2:** toolbar icons sit on one level line, labels hang below (one or two lines, never ellipsized); buttons at least 48 dp. `ToolbarAlignmentTest` at 85%, 100% and 130% font size. Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. Part C (not yet on the phone): the More sheet is gone; the bottom toolbar is one horizontally scrollable row (about 5 buttons in view) whose group buttons (Add track, Aspect ratio, Playhead, Markers, In/Out, Edit options) open their level in place with a back arrow fixed at the left; clip and marker selections swap to their tools and back deselects; Export button in the top bar; preview about 50% of the screen height, divider kept, timeline always shows ≥3 tracks (24 dp ruler, 48 dp rows); the canvas re-fits and redraws on every size change (`CanvasPlacementTest`). `EditorLayoutTest` (4), `EditorScreenTest` (2), `EditorToolbarTest` (1) at 403×881 dp **M3 Part B (not yet on the phone):** toolbar labels 12 sp, 24 dp icons, 64 dp buttons (about six in view), wrapping to two centred lines, never ellipsized, at any font size; Text and Subtitles on the main level. `EditorTextTest.noToolbarLabelIsCutShortAtAnyLevel`, `EditorLargeFontTest` (130%). |
| UI-06 | Editor tab resumes the last project | 2 | SHOULD | TESTED | `EditorScreenTest.editorTabExplainsWhenThereIsNoProjectAndResumesTheLastOne`: resumes the project opened last, not the newest; with none, shows "No project to edit" and "Go to Projects". The bottom-bar tab in `:app` has no test |
| UI-07 | Effects Studio section | 5 | MUST | NOT STARTED | |
| UI-08 | AI Studio section | 7 | MUST | NOT STARTED | |
| UI-09 | Accessibility pass: content descriptions, touch targets, font scaling | 9 | MUST | NOT STARTED | |

## 3. Projects (PRJ)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| PRJ-01 | New project: name, aspect ratio, resolution, frame rate | 1 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Part C adds "Original" (the default for new projects and in Settings): the canvas takes the shape of the first video or photo added, rotation honoured; a ratio picked at creation wins. Aspect ratio tool (Original, 9:16, 16:9, 1:1, 4:5, 4:3, 21:9) keeps the resolution class and is undoable. `CanvasRulesTest`, `ProjectSessionEditTest.originalTakesTheFirstPictureAndTheAspectToolIsUndoable`, `EditorLayoutTest.aspectToolChangesTheCanvasAndIsUndoable`. Original needs the phone **Part D (2026-12-08):** New project is now CapCut-style: it opens the photo picker straight away; Cancel creates nothing; Add creates "Project yyyy-MM-dd HH.mm" with the picks in order on the main track and opens the editor. No setup dialog. Format from the first video (`AutoFormat`). The 2026-12-07 verification was of the old dialog, so the new flow needs the owner again. `NewProjectFlowTest` (3), `AutoFormatTest` (11), `ClipPlacementTest.sequence*` |
| PRJ-02 | Open project | 1 | MUST | IMPLEMENTED |  |
| PRJ-03 | Atomic save | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). crashMidWriteKeepsLastGoodVersion |
| PRJ-04 | Autosave: debounced, on interval, on `onStop` | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). SessionAndAutosaveTest |
| PRJ-05 | Rename project | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). createRenameDuplicateDeleteSurviveProcessDeath Part D adds renaming by tapping the name in the editor top bar (`ProjectSession.rename`); that part is untested and needs the owner on the phone |
| PRJ-06 | Duplicate project | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). createRenameDuplicateDeleteSurviveProcessDeath |
| PRJ-07 | Delete project (media untouched) | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). deleteNeverTouchesMediaFiles |
| PRJ-08 | Recent projects | 1 | MUST | TESTED | ProjectIndexingTest.sortsAndRecents |
| PRJ-09 | Project search and sort | 1 | MUST | IMPLEMENTED | Sort is unit-tested; search is not |
| PRJ-10 | Project thumbnails | 1 | MUST | TESTED | Media of the earliest video or photo clip on the timeline, else the first imported item, else a neutral tile. The choice of item is unit-tested (ProjectIndexingTest); the image itself comes from MED-05 |
| PRJ-11 | Project settings screen | 1 | MUST | IMPLEMENTED | Workspace tab; resolution, aspect ratio, frame rate |
| PRJ-12 | Manifest v1 with `schemaVersion`, migration framework | 1 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3d (Part D checklist), owner test, 2026-12-09. v7 projects open; v8 (M4 Part A) awaits the owner's check. Manifest v7 (M3 Part D: `animation` on clips and tracks): `Migrations.v6ToV7` with fixture `manifest-v6.json` (written by the v6 code), `ManifestV7Test` (4): unknown preset ids open as None with a log entry; refuses input that already has v7 fields. v6 (M3 Part C: `Clip.keyframes`, `ClipVisual.scaleX/scaleY`): `Migrations.v5ToV6` with fixture `manifest-v5.json` (written by the v5 code), `ManifestV6Test` (3); refuses input that already has v6 fields. v5 (Part B2) via `v4ToV5` and `ManifestV5Test`. v1 has no timeline; `ManifestCodecTest` |
| PRJ-13 | Migration v1 → v2 adding the timeline | 2 | MUST | VERIFIED | Owner: passed on the GT 50 Pro, Part A build 0.2.0-m2a, 2026-12-07. v1 fixture written by the M1 codec migrates to v2 with an empty timeline and identical settings; newer formats refused (TimelineManifestTest, ManifestCodecTest) |
| PRJ-14 | Rolling backups and restore | 1 | MUST | TESTED | BackupManagerTest. Also covers "project history" |
| PRJ-15 | Crash recovery after unclean shutdown | 1 | MUST | TESTED | SessionAndAutosaveTest (markers, newest valid save) |
| PRJ-16 | `.vedit` export and import | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Manifest + thumbnails, no media. VeditArchiveTest.exportDeleteImportReproducesManifestExactly |
| PRJ-17 | Rebuild Room index from manifests | 1 | SHOULD | IMPLEMENTED | Rebuilt from the manifests at every launch |
| PRJ-18 | Project folders | 1 | SHOULD | IMPLEMENTED |  |
| PRJ-19 | Mirror backups to a user-chosen folder | 1 | SHOULD | IMPLEMENTED | Survives uninstall. One .vedit per project in a SAF folder |
| PRJ-20 | Project templates | 3 | SHOULD | NOT STARTED | |
| PRJ-21 | Tapping a `.vedit` file in a file manager offers VEDIT Studio and opens the import flow | 2 | SHOULD | IMPLEMENTED | VIEW intent filter (content URIs; octet-stream, zip, x-vedit types); the Projects screen asks before importing and refuses files not named `.vedit`. No automated test |

## 4. Media library (MED)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| MED-01 | Import video, image, audio via SAF with persistable permissions | 1 | MUST | IMPLEMENTED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist) **Part D (2026-12-08, owner-approved):** videos and photos come through the system photo picker (in pick order, persistable, links survive renames); audio through SAF opening in the Audio section. Needs the owner on the phone |
| MED-02 | Formats: MP4, MOV, JPG/JPEG, PNG, WebP, WAV, MP3, AAC, FLAC | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Subject to device decoders. Instrumented MediaProberTest (mp4H264, mp3, wav, jpegAndPng) written, not yet run |
| MED-03 | Metadata: container, codecs, duration, resolution, fps, rotation, bitrate, audio format, size, HDR flag | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Instrumented MediaProberTest written, not yet run |
| MED-04 | Unsupported files reported with the specific reason | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Sniffer unit-tested; prober reasons only in instrumented tests, not yet run |
| MED-05 | Thumbnails with disk cache | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Instrumented thumbnailsForVideoAndImages written, not yet run |
| MED-06 | Media grid with sort, filter by type, search | 1 | MUST | TESTED | MediaQueryTest |
| MED-07 | Single-file preview (ExoPlayer for video/audio, image viewer) | 1 | MUST | IMPLEMENTED | ExoPlayer for video/audio; ImageDecoder for images |
| MED-08 | Fingerprinting and duplicate detection | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). FingerprinterTest (unit). Instrumented duplicate tests written, not yet run |
| MED-09 | Missing-media detection on project open | 1 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Instrumented MediaLibraryTest written, not yet run Part D: offline files show "This file was renamed, moved or deleted. Tap to relink." (raw errors go to the log only), "Offline: name" on the timeline, a relink card over the preview, and a re-check when the editor returns to the foreground. `EditorPartDTest.anOfflineFileShowsAFriendlyMessageAndRelinksNeverARawError` **M3 Part B (not yet on the phone):** the offline notice is a compact banner at the top of the preview with a Relink button; the rest of the preview stays touchable. `EditorTextTest.relinkBannerSitsAtTheTop…`. |
| MED-10 | Relink with fingerprint check | 1 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Mismatch warning with override. Instrumented MediaLibraryTest written, not yet run. Relink to a file of another length (2026-12-07): clips are clamped to the new length as one undoable edit and the owner is told which changed (`RelinkEditsTest`, `RelinkMessagesTest`); relinking to a different media type is refused Part D: the same flow (`RelinkFlow`) is opened from the editor's offline card; videos and photos are re-picked in the photo picker |
| MED-11 | Remove from project (file untouched) | 1 | MUST | IMPLEMENTED |  |
| MED-12 | Favorites | 1 | SHOULD | IMPLEMENTED | Favorites filter unit-tested in MediaQueryTest |
| MED-13 | Media bins (folders) | 1 | SHOULD | IMPLEMENTED |  |
| MED-14 | MKV and WebM where the device can decode them | 1 | SHOULD | IMPLEMENTED | Accepted when MediaCodecList has a decoder; ContainerSnifferTest.matroska |
| MED-15 | Audio waveforms with cache | 2 | MUST | VERIFIED | Owner: passed on the GT 50 Pro, Part A build 0.2.0-m2a, 2026-12-07. Streaming decode (MediaExtractor + MediaCodec), disk cache keyed by fingerprint, drawn on audio clips. Peak maths and cache format unit-tested (`WaveformTest`) |
| MED-16 | Optional "copy media into project" mode | 6 | SHOULD | NOT STARTED | |

## 5. Device and system (DEV)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| DEV-01 | Device capabilities screen: physical RAM, SoC, GPU renderer, codecs and limits, thermal, storage | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Real API values only. Instrumented deviceCapabilitiesComeFromRealApis written, not yet run |
| DEV-02 | Export capabilities report as a text file | 1 | MUST | VERIFIED | Owner: passed on the GT 50 Pro in airplane mode, 2026-12-07 (M1 checklist). Saved as a .txt file through the system picker |
| DEV-03 | Low-storage warnings before export and proxy jobs | 2 | MUST | IMPLEMENTED | Export refuses to start unless free space ≥ 2 × estimate × 1.1 + 256 MB (temp file plus the copy, DECISIONS.md), with the numbers in the message. `ExportPlannerTest.lowStorageIsRefusedWithTheNumbers`. Proxy jobs come in Milestone 6 |
| DEV-04 | Runtime codec checks before decode and export | 2 | MUST | IMPLEMENTED | Decode: `PlaybackSupport.check` (Part B). Export: the H.264 encoder is chosen from `MediaCodecList` for the project size and rate, hardware first, software only if it reports support; otherwise the sheet shows each encoder and its limit (`EncoderChoiceTest`). The phone's own list needs the device |
| DEV-05 | Memory-pressure handling and cache eviction | 2 | MUST | IMPLEMENTED | Editor stop → playback stops, decoders, GL context and AudioTrack released; `onTrimMemory` (UI hidden, running low/critical) drops decoders and photo textures; photo textures LRU-capped at 96 MB. Needs the phone to confirm |
| DEV-06 | Thermal monitoring, throttling and warnings | 6 | MUST | NOT STARTED | |

## 6. Timeline (TL)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| TL-01 | Timeline model and rational frame/time math | 2 | MUST | TESTED | `FrameMathTest` (frame ↔ time round trip at 5 rates over 10 h), `FrameRateTest`; timeline invariants checked after every edit (`TimelineValidator`) |
| TL-02 | Multiple video, image and audio tracks | 2 | MUST | TESTED | `ClipPlacementTest` (video, image and audio placement across tracks); the UI tests use video, photo and audio tracks |
| TL-03 | Add, delete, rename, reorder tracks | 2 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b2, 2026-12-08 (text sheet: Fonts grid with categories, Styles sub-tabs with glow, background box, case and emoji; track reordering with layer numbers). **Part B2:** dragging a track header (long press) moves it among the layers or among the audio tracks in one undo step (`TrackEdits.moveTo`, `LayerEditsTest.draggingAHeader…`, `EditorLayerGestureTest.draggingATrackHeader…`). `TrackEditsTest`; `EditorToolbarTest` adds, renames, moves and deletes a track from the header menu |
| TL-04 | Lock, hide, mute tracks | 2 | MUST | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. `TrackEditsTest`, `DeleteTest` (locked tracks refuse with the reason); `EditorScreenTest` shows the lock message; `EditorToolbarTest` hides and mutes. Mute becomes audible with playback in Part B |
| TL-05 | Solo audio track | 4 | MUST | IMPLEMENTED | **M4 Part A.** Solo / Stop solo in an audio track's menu, "S" on its icon; when any track is soloed only soloed tracks are heard, mute always wins (`AudioMixPlan`, shared by preview and export). Main-track speaker button (Mute clip audio) mutes every video's sound on the main track. Tests: `ClipSoundTest` (solo and mute, main speaker), `AudioEditsTest`, `EditorAudioTest` (solo, main speaker), emulator `AudioMixExportTest` |
| TL-06 | Collapse tracks | 3 | SHOULD | NOT STARTED | |
| TL-07 | Group tracks | 8 | SHOULD | NOT STARTED | |
| TL-08 | Add clips from the media library | 2 | MUST | TESTED | `ClipPlacementTest`; `EditorToolbarTest` adds a video with its linked sound at the playhead from the media panel Part D: Add media opens the photo picker and places the picks in order at the playhead as one edit (`ClipPlacement.addSequence`) |
| TL-09 | Move clips within and between tracks | 2 | MUST | TESTED | `MoveTest`, `DragEditsTest`; `EditorScreenTest` drags a selected clip and its sound follows Long-press drag-and-drop (M3 Part C): the clip lifts and follows the finger; rows slide apart to open a gap (drop = new layer there), a row with space takes the clip, the main track is magnetic (no overlaps, no holes), linked sound follows, dropping back cancels, one undo step; ticks on every change of drop place; auto-scroll near the edges. `DropEditsTest` (core, passed locally), `DropPlannerTest`, `EditorDragDropTest`; all passed in CI run 48109521917. |
| TL-10 | Split | 2 | MUST | TESTED | `SplitTest`; `EditorScreenTest` splits from the toolbar, then Undo and Redo |
| TL-11 | Trim head and tail | 2 | MUST | TESTED | `TrimEditsTest`, `DragEditsTest`; `EditorScreenTest` trims by dragging the tail handle |
| TL-12 | Delete and ripple delete | 2 | MUST | TESTED | `DeleteTest`, `RippleLinkTest`; `EditorToolbarTest` uses Ripple delete and Delete |
| TL-13 | Duplicate, copy, paste | 2 | MUST | TESTED | `ClipPlacementTest`; `EditorToolbarTest` uses Duplicate (then Undo), Copy and Paste |
| TL-14 | Replace clip | 3 | SHOULD | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Clip tools › Replace opens the photo picker; keeps place, length, speed and look; refuses a file too short for the clip. `OverlayReplaceVisualTest` |
| TL-15 | Group and ungroup clips | 3 | SHOULD | NOT STARTED | |
| TL-16 | Multi-clip selection | 2 | MUST | TESTED | `EditorScreenTest`: a tap selects a clip with its linked sound; a long-press adds another clip. M3 Part C: the long-press now lifts the clip for drag-and-drop; released without moving it still adds the clip to the selection or removes it (`EditorScreenTest` long-press unchanged). |
| TL-17 | Horizontal scroll and pinch zoom | 2 | MUST | TESTED | `TimelineGeometryTest`; `EditorScreenTest` pinch zoom; `EditorToolbarTest` drag-scroll with fling |
| TL-18 | Playhead scrubbing and frame stepping | 2 | MUST | TESTED | Playhead fixed at centre. `EditorScreenTest`: a ruler tap lands on a frame, and the preview shows the real decoder result. `EditorToolbarTest`: scrolling settles on a frame; ±1 frame steps exactly one. Part C: the playhead stops at the end of the last clip, and the time reads MM:SS / MM:SS (hours only past an hour, frames only while stepping or zoomed in): `TimeFormatTest` (5), `DragEditsTest.draggingPastTheEndExtendsTheTimeline` |
| TL-19 | Snapping to clips, playhead and markers; magnetic toggle | 2 | MUST | TESTED | `SnappingTest`, `DragEditsTest`; `EditorToolbarTest` drops a clip next to a marker and it snaps onto it |
| TL-20 | Ripple editing mode | 2 | SHOULD | TESTED | `TrimEditsTest`, `RippleLinkTest`; `EditorToolbarTest` ripple-trims a photo and the later clip and its linked sound move |
| TL-21 | Markers | 2 | SHOULD | TESTED | `MarkerEditsTest`; `EditorToolbarTest` adds, names, selects and deletes markers |
| TL-22 | In and out points | 2 | SHOULD | TESTED | `MarkerEditsTest`; `EditorToolbarTest` uses Set in, Set out and Clear in/out |
| TL-23 | Undo and redo | 2 | MUST | TESTED | `UndoHistoryTest` (500 random edits × 3 seeds undo and redo exactly); `EditorScreenTest` uses the Undo and Redo buttons |
| TL-24 | Thumbnail strips on video clips (cached) | 2 | MUST | VERIFIED | Owner: passed on the GT 50 Pro, Part A build 0.2.0-m2a, 2026-12-07. Sync-frame strips via MediaMetadataRetriever, disk cache, drawn on video clips. Tile layout and cache format unit-tested (`FilmstripLayoutTest`) |
| TL-25 | Linked audio/video clips (move and trim together, unlink) | 2 | MUST | VERIFIED | Owner: passed on the GT 50 Pro, Part A build 0.2.0-m2a, 2026-12-07. "Track synchronization". `MoveTest`, `TrimEditsTest`, `RippleLinkTest`; the 1500 random edits check that linked clips always move together; both UI tests |
| TL-26 | 500-clip project stays responsive | 6 | MUST | NOT STARTED | Measured test |

## 7. Preview (PRV)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| PRV-01 | Decode → GL compositor → SurfaceView preview | 2 | MUST | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. `:engine:render`: MediaExtractor/MediaCodec → SurfaceTexture → GL ES 3 `Compositor.renderFrame(timeline, timeUs, target, scale)` → SurfaceView. Fit/centre, rotation, track order, hidden tracks, opaque-cover skipping: `PlacementTest` (4), `FramePlanTest` (8), `TexCoordsTest` (2). HDR tone-mapped in the shader (DECISIONS.md). The GL path itself runs only on a device |
| PRV-02 | Play and pause with audio as master clock | 2 | MUST | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. AudioTrack position is the master clock, system clock when nothing is audible. `PlaybackClockTest` (5): 10 simulated minutes at 24/30/60 fps never more than 1 frame off. Real A/V sync needs the phone |
| PRV-03 | Frame-accurate seeking and stepping | 2 | MUST | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. Paused: every playhead change (scrub, ruler tap, frame step, edit jump) draws the composited frame at that frame's start; decoder seeks to the previous sync frame and decodes forward to the exact frame. Needs the phone |
| PRV-04 | Loop playback and preview playback speed | 2 | SHOULD | IN PROGRESS | Loop playback built (Edit options › Loop playback). Playback speed not built in Part C: export took the session; it stays a SHOULD for later (DECISIONS.md 2026-12-07) |
| PRV-05 | Full-screen preview | 2 | SHOULD | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. Full screen: preview only, rotation allowed (full user sensor), system bars hidden, Back or the exit button returns to portrait. Layout checked in `EditorLayoutTest.previewIsFullWidthAndTheLargestElement`; rotation needs the phone |
| PRV-06 | Safe-area and aspect-ratio guides | 3 | SHOULD | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Edit options › Safe area: action-safe 93%, title-safe 90% and a centre cross over the canvas. No automated test |
| PRV-07 | Adaptive preview resolution | 6 | MUST | NOT STARTED | |
| PRV-08 | Proxy generation and proxy preview | 6 | MUST | NOT STARTED | For 4K sources |
| PRV-09 | Before/after comparison | 5 | SHOULD | NOT STARTED | |
| PRV-10 | Rendering status (preview scale, dropped frames) | 6 | SHOULD | NOT STARTED | |

## 8. Video and compositing (VID)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| VID-01 | Image clips with adjustable duration | 2 | MUST | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. `TrimEditsTest`; `EditorToolbarTest` sets a photo's duration in the dialog |
| VID-02 | Position, scale, rotation | 3 | MUST | TESTED | **M3 Part C2:** Transform is a sub-toolbar: **Rotate** (+90° per tap, unbounded), **Mirror** (left-right flip, again flips back), **Advanced** (panel in place of the toolbar: Position X/Y, Zoom and Rotate tick rulers with live preview, haptic ticks, tap the value to type, Reset per tab, ✓ and back close keeping changes). Unbounded rotation with the angle shown on the preview while twisting; snapping to the nearest multiple of 90 within 3°. Scale X/Y moved to the new **Stretch** tool. `EditorTransformTest` (4), `KeyframeInputsTest`, `RotationTextTest` (3). Passed in CI run 48155557774 (commit d3589d1): 440 unit tests, 0 failed. Emulator `KeyframeParityTest.spinningMirroredOverlayExportsWhatRenderFrameDraws` passed in the same run: export vs renderFrame PSNR 35.77 dB (frame 10, 144°), 44.28 (frame 25, 360°), 36.30 (frame 33, 475.2°, between keyframes past 360), 42.04 (frame 50, 720°); frames 10 and 33 differ (13.99 dB), so it really spins. Before: was VERIFIED 2026-12-08 (0.3.0-m3a); the Part B2 change below awaits the owner's check on the phone. **Part B2:** with a visual clip selected, a pinch or twist anywhere on the preview pivots around the fingers' midpoint and a one-finger drag anywhere moves it; a tap without movement selects the clip under it or deselects on empty canvas; one undo step per gesture. `EditorLayerGestureTest` (pinch, twist and drag away from a small text clip; tap). Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. On-preview drag, pinch and two-finger rotate with snapping guides and haptics, one undo step per gesture; Transform level with X/Y/Scale/Rotate fields, Rotate 90°, Reset. `VisualGeometryTest`, `EditorVisualTest`; emulator `LookParityTest.transformedOverlayExportsWhatThePreviewDraws` passed (CI run 48028668887: overlay at 50% scale, 25° rotation, crop and 60% opacity, export vs preview PSNR ≥ 30 dB at 3 times) **M3 Part B (not yet on the phone):** tap the preview to select the topmost clip (empty canvas deselects); pinch and twist pivot about the fingers. `PreviewHitAndPivotTest`, `EditorTextTest.tapSelectsTheTopmostClip…`. |
| VID-03 | Crop | 3 | MUST | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Crop level: handles on the preview (uncropped picture shown while cropping), Free, 9:16, 16:9, 1:1, 4:5, Reset. `CropDragTest`, `VisualGeometryTest`; emulator `LookParityTest.transformedOverlayExportsWhatThePreviewDraws` passed (CI run 48028668887: overlay at 50% scale, 25° rotation, crop and 60% opacity, export vs preview PSNR ≥ 30 dB at 3 times) |
| VID-04 | Flip horizontal and vertical | 3 | MUST | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Flip level. `VisualGeometryTest`, `EditorVisualTest`. Flip is not in the emulator parity test |
| VID-05 | Opacity | 3 | MUST | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Opacity level: slider, live while dragging, one undo step on release; emulator `LookParityTest.transformedOverlayExportsWhatThePreviewDraws` passed (CI run 48028668887: overlay at 50% scale, 25° rotation, crop and 60% opacity, export vs preview PSNR ≥ 30 dB at 3 times) |
| VID-06 | Resize: fit, fill, background color or blur | 3 | MUST | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Canvas level: Fit/Fill; background None, Blur (1/8-size, 3× 9-tap Gaussian) or one of 8 colours. Fit/fill maths in `VisualGeometryTest` (16:9, 9:16, 1:1). The colour and blur backgrounds have no automated render test, so this stays IMPLEMENTED |
| VID-07 | Multiple overlay layers, picture-in-picture | 3 | MUST | TESTED | was VERIFIED 2026-12-08 (0.3.0-m3a); the Part B2 change below awaits the owner's check on the phone. **Part B2, layer order:** a Layer sub-level for video, photo and text clips (Bring forward, Send backward, Bring to front, Send to back): to the visual track above or below, a new track when needed, never overlapping, one undo step. Pictures and text stack by track order across all visual tracks (`DrawOrder`, shared by preview and export). Track headers show the layer number (1 = front) and reorder by long-press drag. `LayerEditsTest` (8), `DrawOrderTest` (2), `EditorLayerGestureTest.layerMoves…`, `draggingATrackHeader…`. Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Main level › Overlay: photo picker, placed at the playhead on the nearest free track above the main one, 50% scale, centred. `OverlayReplaceVisualTest`; emulator `LookParityTest.transformedOverlayExportsWhatThePreviewDraws` passed (CI run 48028668887: overlay at 50% scale, 25° rotation, crop and 60% opacity, export vs preview PSNR ≥ 30 dB at 3 times) |
| VID-08 | Blend modes | 3 | SHOULD | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Blend level: Normal, Multiply, Screen, Overlay, Lighten, Darken (W3C formulas, offscreen canvas). CPU reference in `BlendAndAutoCropTest`; emulator `LookParityTest.blendShadersMatchTheCpuReference` passed (CI run 48028668887: 6 modes × 3 colour pairs × opacity 100% and 50%, within ±3 of 255) |
| VID-09 | Constant speed change, with keep-pitch option | 3 | MUST | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Speed level: 0.25x–4x in 0.05 steps, Keep pitch on by default (WSOLA), off = varispeed. Clip length changes, linked audio follows, later clips on those tracks ripple. `SpeedFreezeTest`, `SpeedStageTest` |
| VID-10 | Freeze frame | 3 | MUST | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Clip tools › Freeze: splits at the playhead and inserts a 3 s still of that frame. `SpeedFreezeTest`, `EditorVisualTest` |
| VID-11 | Chroma key / green screen | 5 | SHOULD | NOT STARTED | |
| VID-12 | Shape masks with feathering | 8 | SHOULD | NOT STARTED | |
| VID-13 | Scene detection (split suggestions) | 8 | SHOULD | NOT STARTED | |
| VID-14 | Speed ramping (keyframed speed) | 8 | STRETCH | NOT STARTED | |
| VID-15 | Reverse playback | 8 | STRETCH | NOT STARTED | Needs pre-rendering |
| VID-16 | Stabilization | 8 | STRETCH | NOT STARTED | |
| VID-17 | Optical-flow frame interpolation | 8 | STRETCH | NOT STARTED | |
| VID-18 | Motion and object tracking (attach overlay to tracked point) | 8 | STRETCH | NOT STARTED | |
| VID-19 | Auto-crop black bars (sample frames, find uniform dark borders, set the crop) | 3 | SHOULD | VERIFIED | Owner: Part A checklist passed on the GT 50 Pro with 0.3.0-m3a, 2026-12-08. Added 2026-12-08 at the owner's request. Crop level › Auto-crop: 7 frames, one undo step. Detection tested on generated frames (`BlendAndAutoCropTest`); frame sampling on the device is not tested |

## 9. Keyframes (KF)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| KF-01 | Keyframe engine: linear, ease in, ease out, ease in-out | 3 | MUST | VERIFIED | Owner: keyframes for scale and position verified on the GT 50 Pro with 0.3.0-m3c (owner test, 2026-12-09). **M3 Part C2:** rotation interpolates its raw, unbounded values (0 → 1080 is three turns; no shorter-way rule); `KeyframeInterpolationTest.rotationFrom0To1080SpinsThreeTimes` (540 at the midpoint), `RotationKeyframeTest`. `Keyframes.valuesAt` in `:core:model` (exact at keyframes, held before the first and after the last, easing of the earlier keyframe, rotation the shorter way). `KeyframeInterpolationTest` (6) ran and passed locally |
| KF-02 | Custom Bézier curves | 3 | SHOULD | TESTED | `BezierCurve` (CSS cubic-bezier; control points kept in 0..1, so no overshoot; progress by bisection). `KeyframeInterpolationTest.bezierCurvesStayInRange…` ran and passed locally. Split cuts a curve by de Casteljau subdivision so the motion stays continuous (`KeyframeEditsTest`). Edited in the curve editor (KF-07). |
| KF-03 | Animate position, scale X/Y, rotation, opacity, crop | 3 | MUST | TESTED | **M3 Part C2 (rotation fix):** rotation is unbounded and every input writes the keyframe within half a frame of the playhead (cause of the owner's lost rotation: a stopped fling left the playhead between frames; DECISIONS.md). `RotationKeyframeTest` (5), table-driven `KeyframeInputsTest` (25 rows: 8 properties × 6 inputs). Passed in CI run 48155557774 (commit d3589d1): 440 unit tests, 0 failed. Emulator `KeyframeParityTest.spinningMirroredOverlayExportsWhatRenderFrameDraws` passed in the same run: export vs renderFrame PSNR 35.77 dB (frame 10, 144°), 44.28 (frame 25, 360°), 36.30 (frame 33, 475.2°, between keyframes past 360), 42.04 (frame 50, 720°); frames 10 and 33 differ (13.99 dB), so it really spins. Before: Schema v6: `Clip.keyframes` (offsets from the clip start, on the frame grid), `ClipVisual.scaleX/scaleY`; evaluated by `Clip.visualAt` inside `FramePlanner`/`TextPlanner`, so in `Compositor.renderFrame` for preview and export. `KeyframeEditsTest` (9, passed locally): survives move, trim, split with a boundary keyframe, speed change, undo/redo; auto-keyframing. Emulator parity. `KeyframeParityTest` (emulator, run 48112306664): export vs renderFrame PSNR 37.74, 39.95, 38.21, 37.37, 36.80 dB at frames 15, 30 (keyframe), 35, 40 (keyframe), 50 |
| KF-04 | Animate volume | 4 | MUST | IMPLEMENTED | **M4 Part A.** The diamond keys volume while the Volume panel is open; volume interpolates in dB with the keyframe's easing (−60 dB floor, exact silence at 0%); ruler, typed value and Reset write into the keyframe at the playhead; thin volume line over the waveform. Tests: `AudioGainTest`, `AudioEditsTest`, `ClipSoundTest`, `EditorAudioTest`, emulator `AudioMixExportTest` |
| KF-05 | Animate blur, color and effect parameters | 5 | MUST | NOT STARTED | |
| KF-06 | Keyframe UI: add, delete, move, markers on clips | 3 | MUST | TESTED | **M3 Part C2:** the diamond is filled whenever the playhead is within half a frame of a keyframe, first and last frames included (`KeyframeEdits.keyframeNear`); changes go into that keyframe, a new one goes on the nearest frame; the timeline fling always settles the playhead on a frame. `RotationKeyframeTest.theDiamondIsFilled…`, `EditorTransformTest` (diamond stays usable with Advanced open). Passed in CI run 48155557774 (commit d3589d1): 440 unit tests, 0 failed. Before: Control-row diamond (adds at the playhead, filled on a keyframe and removes it), auto-keyframing of gestures, sliders and fields once a clip has keyframes, diamonds drawn on the timeline clips; on a selected clip, a tap on a diamond jumps the playhead there and opens the keyframe tools (easing, curve, delete, copy, paste), a drag moves it along the clip, snapping to frames, one undo step. Tests written: `EditorKeyframeTest` (Robolectric), `DropPlannerTest.keyframeDiamonds…` — passed in CI run 48109521917 |
| KF-07 | Curve editor | 3 | SHOULD | TESTED | "Custom curve" on a selected keyframe replaces the toolbar with the curve editor: the timing curve with two draggable control points (kept in the square), preset chips, ✓ to close; a drag is one undo step. `EditorKeyframeTest.theCurveEditor…` . — passed in CI run 48109521917 |
| KF-08 | Copy and paste keyframes | 3 | SHOULD | TESTED | "Copy keyframes" on an animated clip, "Paste keyframes" on another (same offsets from its start; replaces its animation; keyframes past its end are kept, as after a trim). `EditorKeyframeTest` . — passed in CI run 48109521917 |

## 10. Text and subtitles (TXT)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| TXT-01 | Add, edit, delete text clips on text tracks | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: **Text** on the main toolbar adds "Text" at the playhead, 3 s, centred, on a Text track above the video, selected, with the text field and keyboard open; **Edit text**; delete, split, duplicate, copy, trim and move as any clip. Model: `TextEdits.addText/setText` (`TextEditsTest`). UI: `EditorTextTest.textButtonAddsCentredTextOnATextTrackAndOpensTheTextField`. Drawn in `Compositor.renderFrame` (`TextPlanner`, `TextPlanTest`). Needs the phone |
| TXT-02 | Built-in fonts plus TTF/OTF import | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b2, 2026-12-08 (text sheet: Fonts grid with categories, Styles sub-tabs with glow, background box, case and emoji; track reordering with layer numbers). **Part B2:** Fonts tab: search, chips All/Imported/Sans/Serif/Handwriting/Display, 3-column grid with Import font first, each name drawn in its font (Space Mono is under All only). `EditorTextSheetTest.fontsTabHasAGridWithImportFirstChipsAndSearch`, `EditorTextTest.anImportedFontIs…`. Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: six bundled OFL fonts (Lato, Anton, Bebas Neue, Abril Fatface, Pacifico, Space Mono; DEPENDENCIES.md). **Font › Import font** (SAF): TTF/OTF checked and copied atomically into app storage, recorded in the manifest (`fonts`). Missing font: reported, never substituted. `TextLayoutTest.everyBundledFontLoads…`, `importCopiesAValidFont…`, `EditorTextTest.anImportedFontIsCopiedRecordedInTheProjectAndUsed`. Needs the phone |
| TXT-03 | Size, weight, color, alignment, letter and line spacing | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b2, 2026-12-08 (text sheet: Fonts grid with categories, Styles sub-tabs with glow, background box, case and emoji; track reordering with layer numbers). **Part B2:** editing text opens a CapCut-style sheet under the preview (field with full-screen button and check mark; handle: just the field, half, nearly full; tabs Fonts, Styles, Presets). Styles › Text: palette that wraps plus a custom HSV colour, size, text opacity; Spacing: letter and line spacing, alignment L/C/R; Bold italic: B, I, U; Case: as typed, UPPER, lower, Title (applied before layout, locale-free). `EditorTextSheetTest` (6), `TextLayoutTest.caseIsAppliedBeforeLayoutAndIsDeterministic`, `LayerEditsTest.caseIsLocaleFreeAndKeepsEmoji`. Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: **Style › Colour, Size, Bold, Italic**; **Alignment**: left/centre/right, letter and line spacing (sliders shown live, one undo step). Layout in reference units, so line breaks match at every size (DECISIONS.md). `TextLayoutTest` (7), `EditorTextTest.theTextPanelAndItsSubLevelsOpenWithBackArrows`. Needs the phone |
| TXT-04 | Outline, shadow, background box | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b2, 2026-12-08 (text sheet: Fonts grid with categories, Styles sub-tabs with glow, background box, case and emoji; track reordering with layer numbers). **Part B2:** Styles › Stroke (colour, width), Glow (on/off, colour, intensity, size; a blurred copy drawn by the shared renderer, so preview and export match), Background (on/off, colour, opacity, corner radius, padding), Shadow (on/off, colour, opacity, blur, distance, angle). Manifest v5. `EditorTextSheetTest.everyStylesSubTabShowsItsControlsAndChangesTheClip`, `TextLayoutTest.glowWidensTheBoxByItsBlurAndIsDeterministic`, `underlineKeeps…`; emulator `TextParityTest.glowUnderlineCaseAndTextUnderAnOverlayExportWhatRenderFrameDraws` passed (CI run 48082926328: PSNR 46.05 dB at 3 times; text on top vs under the overlay 20.01 dB apart). Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: **Style › Stroke** (width, colour), **Shadow** (on/off, blur, colour), **Box** (on/off, colour, opacity, corner radius). Same drawing for preview and export. `EditorTextTest.theTextPanel…`, `TextLayoutTest.styleChanges…`. Needs the phone |
| TXT-05 | Text transform and opacity via keyframes | 3 | MUST | TESTED | **M3 Part C2:** text gets the same Transform sub-toolbar, Advanced panel, Mirror and Stretch. Text clips animate like pictures (position, scale, scale X/Y, rotation, opacity, crop) through the same keyframes and `TextPlanner` → `renderFrame`. `KeyframeParityTest` animates a text clip (opacity 0 → 100%, growing, moving, turning). `KeyframeParityTest` (emulator, run 48112306664): export vs renderFrame PSNR 37.74, 39.95, 38.21, 37.37, 36.80 dB at frames 15, 30 (keyframe), 35, 40 (keyframe), 50 |
| TXT-06 | Text style presets | 3 | SHOULD | TESTED | was VERIFIED 2026-12-08 (0.3.0-m3b-fix1); the Part B2 change below awaits the owner's check on the phone. **Part B2:** Presets tab: a 3-column grid, each look drawn by the real renderer; 12 built-ins (Glow, Title, Link, Pill added; Neon uses glow); "Save current style" keeps the owner's looks in app storage (`text-presets.json`, atomic write) for every project, each with a delete button. Quick "Aa" chips (None plus presets) at the top of Styles. `EditorTextSheetTest.presetsTabAppliesBuiltInsAndSavesAndDeletesTheOwnersStyles`. Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: **Presets** row (8 looks; size and alignment kept). `TextPresets`, `EditorTextTest.theTextPanel…` (Headline). Needs the phone |
| TXT-07 | Text animations, basic set: 148 presets (65 In, 43 Out, 30 Loop, 10 Captions), Animations tab | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3d (Part D checklist), owner test, 2026-12-09. **M3 Part D** (moved from Milestone 5 SHOULD and widened by the owner, 2026-12-08). Text sheet tab **Animations** next to Styles (and **Animation** / **Track animation** on the toolbar): search across all tabs, bookmarks (app settings), In / Out / Loop / Captions, 4 moving GPU tiles per row with None first, white outline on the chosen one, tap applies and plays once; duration bar (teal In, red Out, value while dragging), Loop speed 0.5–2×, highlight colour for Highlight Box, Simple Karaoke, Word Highlight. Model: `TextAnimation` (schema v7), presets in `text.anim`, `TextAnimator`, `EstimatedWordTiming`, `TextAnimEdits`. Drawn piece by piece in `Compositor.renderFrame` (`AnimatedTextDrawer`, `EffectProgram`). Descriptions: docs/TEXT_ANIMATIONS.md. Tests: `TextAnimPresetsTest` (8), `WordTimingTest` (3), `TextAnimEditsTest` (6), `TextAnimationsDocTest`, `ManifestV7Test` (4), `TextPiecesLayoutTest` (4), `EditorAnimationsTest` (6); emulator `TextAnimationParityTest` (3). CI run 48187190979 (commit 4fb9d91): unit tests 471/471 passed; emulator 27/27 passed, 12 families export vs renderFrame PSNR 38.30–45.33 dB at 3 times each, all 148 presets draw and differ from the still text (21.29–31.98 dB). |
| TXT-08 | Subtitle tracks with per-cue timing | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: Subtitles track type; cues with their own text and timing (**Timing**: start/end seconds or to the playhead; trim/move on the timeline); overlaps refused. `TextEditsTest`, `EditorTextTest.srtImportReportsLineNumbersAndExportsTheTrackBack`. Needs the phone |
| TXT-09 | Track-wide subtitle styling | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: one style per subtitle track (**Track style**, Font, Alignment, **Position** height), default boxed white Lato. `TextEdits.setTrackStyle/setSubtitleY`, `TextPlanTest`. Needs the phone |
| TXT-10 | SRT import and export | 3 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: **Subtitles › Import SRT** (SAF; UTF-8 with or without BOM, CRLF or LF, multi-line; any malformed entry: nothing imported, problems listed with line numbers) and **Export SRT** (CreateDocument, UTF-8, CRLF). `SrtTest` (7), `EditorTextTest.srtImport…`. Needs the phone |
| TXT-11 | Multiple subtitle tracks | 3 | SHOULD | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: several subtitle tracks; overlapping SRT cues go onto extra tracks ("name (2)"), never dropped or retimed. `TextEditsTest`, `EditorTextTest.srtImport…` |
| TXT-12 | Test: text in preview matches text in export | 3 | MUST | VERIFIED | **Part B2:** the export crash on the emulator was the test helper `DecodedSound` putting a null frame rate into a MediaFormat (JNI abort in `MediaCodec.native_configure`); fixed in the test, the exporter was not at fault. Emulator run 48082926328 (commit 25a60ba): no crash; `ExporterTest`, `LookParityTest` and `TextParityTest` passed (text PSNR 40.70–40.75 dB, glow/underline/case 46.05 dB, export PSNR 45.03–47.06 dB, durations video 5,000,000 µs = audio 5,000,000 µs, tone onset 499,999 µs for 500,000). Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Part B: text is laid out once (reference units) and rasterised at the shown scale inside `Compositor.renderFrame`, so preview and export share it. `TextParityTest` (emulator): styled, rotated, 50% text + a subtitle cue, export vs renderFrame PSNR ≥ 30 dB at 3 times, and colour emoji. Not run yet: the emulator run 48050889439 crashed in an earlier export test (DEVELOPMENT_STATUS.md) |
| TXT-13 | Text animations, effect-heavy set (88 presets, M3 Part E) | 3 | MUST | NOT STARTED | **Postponed by the owner until after Milestone 4 (2026-12-09).** Owner, 2026-12-08: the second set of text animations, after Part D. Builds on the Part D engine (per-piece effects, `Transform3D`, `EffectProgram`). |

Auto captions are AI-03; text-to-speech is AI-08.

## 11. Audio (AUD)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| AUD-01 | Audio engine: decode, resample to 48 kHz float, mix | 2 | MUST | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. `:engine:audio`: MediaCodec decode → float PCM → linear resample to 48 kHz stereo → mix of unmuted audio tracks (incl. linked video sound) → float AudioTrack. `AudioMixTest` (7): which clips are heard, sample-exact offsets, muted tracks, PCM conversion, resampling. Decoding runs only on a device |
| AUD-02 | Audio clip editing via timeline operations | 2 | MUST | VERIFIED | Owner: Part B checklist passed on the GT 50 Pro, 2026-12-08. Audio clips use the same timeline edits as video (move, trim, split, delete, link): core:model edit tests, `EditorScreenTest`/`EditorToolbarTest` (linked sound moved, trimmed, rippled). `AudioMixTest` checks the mix follows the edited clips (start, source offset, mute) |
| AUD-03 | Clip volume, fade in, fade out | 4 | MUST | IMPLEMENTED | **M4 Part A.** Volume panel 0–1000% (ruler, typed value, Reset, ✓), 0% = digital silence, hard clip above full scale; Fade panel (Fade in / Fade out in seconds, each ≤ half the clip, p² curve); waveform height follows volume, fades drawn as corner ramps; split and trim keep fades. Tests: `AudioGainTest`, `ClipSoundTest`, `AudioEditsTest`, `EditorAudioTest`, emulator `AudioMixExportTest` |
| AUD-04 | Volume automation | 4 | MUST | IMPLEMENTED | Uses KF-04 (see there). Mixed per sample in the shared mixer, gain computed every 64 samples and interpolated |
| AUD-05 | Extract audio from a video clip | 4 | MUST | IMPLEMENTED | **M4 Part A.** Clip tools › Extract audio: a frame-aligned audio clip directly below, the video's own sound set to 0%. Audio › Extract: photo picker (videos), only the sound at the playhead. Tests: `AudioEditsTest`, `EditorAudioTest`, emulator `AudioMixExportTest` |
| AUD-06 | Mono and stereo handling, channel mapping | 4 | MUST | IMPLEMENTED | **M4 Part A.** Everything to 48 kHz stereo float with a windowed-sinc resampler (preview and export); mono to both ears; 3–8 channels by ITU-R BS.775 / ATSC A/52 downmix; per-clip Channels: Stereo, Mono mix, Left only, Right only. Tests: `AudioMixTest`, `SincResamplerTest`, `ClipSoundTest`, `AudioGainTest` |
| AUD-07 | Voiceover recording: preview, trim, insert at playhead | 4 | MUST | IMPLEMENTED | **M4 Part A.** Audio › Record: big round button, microphone permission with reason / refusal with Open settings, starts at the playhead, video plays muted (Hear video toggle), live clip and waveform, input delay compensated with AudioRecord timestamps, foreground service type microphone, WAV in `projects/<id>/recordings/` and in `.vedit` files, kept on interruption, crash leftovers repaired, Re-record, all undoable. Needs RECORD_AUDIO. Tests: `VoiceoverRecorderTest` (fake mic, 47 ms delay), `RecordingEditsTest`, `RecordingsArchiveTest`, `EditorRecordTest` |
| AUD-08 | Equalizer | 4 | SHOULD | NOT STARTED | |
| AUD-09 | Compressor and limiter | 4 | SHOULD | NOT STARTED | |
| AUD-10 | Loudness normalization | 4 | SHOULD | NOT STARTED | |
| AUD-11 | Ducking under a voice track | 4 | SHOULD | NOT STARTED | |
| AUD-12 | Reverb and echo | 4 | SHOULD | NOT STARTED | |
| AUD-13 | Pitch shift | 4 | SHOULD | NOT STARTED | |
| AUD-14 | Test: A/V drift ≤ 1 frame after a 10-minute export | 6 | MUST | NOT STARTED | |
| AUD-15 | Beat detection to markers | 8 | SHOULD | NOT STARTED | |
| AUD-16 | Align two recordings by waveform | 8 | STRETCH | NOT STARTED | |

Noise reduction and voice isolation are AI-10 and AI-11.

## 12. Effects and transitions (FX)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| FX-01 | Effect framework: shader effects with typed, keyframable parameters | 5 | MUST | NOT STARTED | Inside the shared render path |
| FX-02 | Adjustment tracks | 5 | MUST | NOT STARTED | |
| FX-03 | Searchable effects library (Effects Studio) | 5 | MUST | NOT STARTED | |
| FX-04 | Gaussian blur, sharpen, vignette, grain/noise | 5 | MUST | NOT STARTED | Also used by color grading |
| FX-05 | Glow, chromatic aberration / RGB split, pixelation, distortion | 5 | SHOULD | NOT STARTED | |
| FX-06 | Glitch, VHS, film scratches, light leaks, lens flare, shake | 5 | SHOULD | NOT STARTED | |
| FX-07 | Directional motion blur | 5 | SHOULD | NOT STARTED | |
| FX-08 | Transition framework: overlap, duration, easing | 5 | MUST | NOT STARTED | |
| FX-09 | Fade, dissolve, crossfade (with audio crossfade), dip to black | 5 | MUST | NOT STARTED | |
| FX-10 | Slide, wipe, zoom, spin, blur, glitch, whip pan | 5 | SHOULD | NOT STARTED | |
| FX-11 | Save and load effect and transition presets | 5 | SHOULD | NOT STARTED | Covers "custom transitions" |

## 13. Color (COL)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| COL-01 | Exposure, brightness, contrast, saturation, temperature, tint | 5 | MUST | NOT STARTED | |
| COL-02 | Highlights, shadows, whites, blacks | 5 | MUST | NOT STARTED | |
| COL-03 | HSL by hue range | 5 | SHOULD | NOT STARTED | |
| COL-04 | RGB curves | 5 | SHOULD | NOT STARTED | |
| COL-05 | Color wheels (lift, gamma, gain) | 5 | SHOULD | NOT STARTED | |
| COL-06 | `.cube` LUT import with intensity | 5 | MUST | NOT STARTED | |
| COL-07 | Color presets | 5 | SHOULD | NOT STARTED | |
| COL-08 | Test: color in preview matches export | 5 | MUST | NOT STARTED | |

Vignette, sharpen and grain are FX-04; before/after is PRV-09.

## 14. Export (EXP)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| EXP-01 | Basic export: whole timeline, 1080p30, H.264 + AAC, MP4, via shared compositor | 2 | MUST | VERIFIED | Owner: verified on the GT 50 Pro with 0.3.0-m3b-fix1, 2026-12-08 (text, fonts incl. an imported TTF, emoji, SRT import/edit/export, tap to select; export with text and subtitles sharp and matching the preview, sound in sync at start and end, 14 s exported in 8 s). Owner: Part C checklist passed on the GT 50 Pro, 2026-12-08 (a 9:16 Original project exported as MP4 to a chosen folder plays in the gallery). `:engine:export`: each frame drawn by the preview's own `Compositor.renderFrame` into the H.264 encoder's input surface (EGL), PTS `FrameMath.timeOf(n)` (constant frame rate), project size and rate; sound from the shared `TimelineMixer` through a windowed-sinc resampler into AAC-LC 48 kHz stereo 192 kbps; MediaMuxer MP4. Bitrate table in DECISIONS.md. HDR tone-mapped as in the preview. Any clip that can't be drawn or heard fails the export with its reason. Unit: `ExportPlannerTest` (6), `EncoderChoiceTest` (3), `SincResamplerTest` (4). Device: `ExporterTest` written; on the CI emulator its video decoder (c2.goldfish.h264.decoder) returns no frames even in the preview path, so the export checks could not complete there (DEVELOPMENT_STATUS.md). Needs the phone **M3 Part B (not yet on the phone):** AAC priming dropped and padding trimmed so sound starts at 0 and both tracks end together (DECISIONS.md). `AacTimingTest` (4), `ExporterTest.soundStartsAtTimeZeroAndEndsWithTheVideo` (emulator): on CI run 48050889439 the test process **crashed** in this test, cause not yet known (DEVELOPMENT_STATUS.md). |
| EXP-02 | Foreground service with progress and cancel; partial files deleted | 2 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). `ExportService`: foreground service of type mediaProcessing with a partial wake lock (keeps going with the screen off), notification with progress, time left and Cancel; also handles Android's mediaProcessing time limit. Cancel or failure deletes the temp file and the destination document (`ExporterTest.cancelDeletesThePartialFile`). Pauses while the phone is SEVERE or hotter, resumes at MODERATE (`ThermalGate`) |
| EXP-03 | Write to temp file, then copy to the chosen destination | 2 | MUST | VERIFIED | Owner: Part C checklist passed on the GT 50 Pro, 2026-12-08 (a 9:16 Original project exported as MP4 to a chosen folder plays in the gallery). Written to app storage (no-backup files), then copied to the destination with truncate + sync, then the temp file is deleted (`ExporterTest.copyToTheDestinationDeletesTheTempFile` passed on the emulator, run 47914015338) |
| EXP-04 | Custom filename and destination | 2 | MUST | TESTED | was VERIFIED 2026-12-08; the Part B2 change below awaits the owner's check on the phone. **Part B2:** the default name appends the date only when the project name has none (auto-named projects no longer get it twice). `ExportFileNameTest` (3). Owner: Part C checklist passed on the GT 50 Pro, 2026-12-08 (a 9:16 Original project exported as MP4 to a chosen folder plays in the gallery). Export sheet: destination and file name through the system Create document picker; default name "<project> yyyy-MM-dd HH.mm.mp4". When done: "Saved to …" with Open and Share. A picked but unused destination is deleted again Part D: editable file name (default project name plus date) and the gallery as default destination (MediaStore `Movies/VEDIT Studio`), with Change through SAF. Gallery saving needs the owner on the phone |
| EXP-05 | Failed export leaves the project untouched and reports why | 2 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). The export works on a frozen copy of the timeline and never writes the project. The sheet lists every reason before starting (empty timeline, missing or undecodable media, no usable encoder, low storage); failures during the export show the reason. `ExporterTest.failureLeavesNoFileAndTheManifestByteIdentical` |
| EXP-06 | 480p, 720p, 1080p, 1440p; 4K where the encoder supports it | 2 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). Part D (2026-12-08): 720p, 1080p, 2K (1440p) and 4K (2160p) at the project's shape; the project's own class keeps its exact size. Options the encoder can't make are disabled with the reason. 480p is not offered (the owner's Part D list starts at 720p). "Won't add detail" note above the largest clip. `ExportOptionsTest`, `EditorPartDTest` |
| EXP-07 | 24, 25, 30, 50, 60 fps (plus 23.976 and 29.97) | 2 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). Part D (2026-12-08): 24, 25, 30, 50, 60, plus the project's own rate (for example 23.976 or 29.97) when it is not in the list. Other rates show the nearest project frame (exact rationals, `FrameMath.nearestFrameTo`, `FrameRateConversion`). `ExportOptionsTest`, `FrameMathTest.nearestFrameAtAnotherRateIsExact`. Smoothness on the phone needs the owner |
| EXP-08 | HEVC where supported | 6 | MUST | NOT STARTED | |
| EXP-09 | Bitrate control, quality presets, size estimate | 2 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). Part D (2026-12-08): quality Auto (default), Smaller, Standard, High. Auto matches the highest source video bitrate, scaled and clamped; tables and formula in DECISIONS.md. Live size estimate. `ExportOptionsTest` (Auto on the TikTok clip within 5%, estimates per quality) |
| EXP-10 | Report hardware limits before export starts | 6 | MUST | NOT STARTED | |
| EXP-11 | Export history | 6 | MUST | NOT STARTED | |
| EXP-12 | Export a range or individual clips | 6 | SHOULD | NOT STARTED | |
| EXP-13 | Audio-only export (M4A, WAV) | 6 | SHOULD | NOT STARTED | |
| EXP-14 | Export queue | 6 | SHOULD | NOT STARTED | |
| EXP-15 | MOV container | 8 | STRETCH | NOT STARTED | MediaMuxer can't write MOV; needs a custom muxer |

## 15. Offline AI (AI)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| AI-01 | Model manager: import from file, checksum, size, requirements, remove, storage use | 7 | MUST | NOT STARTED | No downloads |
| AI-02 | One large model at a time; progress, cancel, errors | 7 | MUST | NOT STARTED | |
| AI-03 | Speech-to-text captions onto a subtitle track (word timestamps where the model provides them) | 7 | MUST | NOT STARTED | sherpa-onnx |
| AI-04 | Voice activity and silence detection with cut suggestions | 7 | MUST | NOT STARTED | sherpa-onnx |
| AI-05 | Background removal for images | 7 | MUST | NOT STARTED | MediaPipe |
| AI-06 | Subject segmentation for video (pre-rendered matte) | 7 | SHOULD | NOT STARTED | |
| AI-07 | Face and object detection | 7 | SHOULD | NOT STARTED | MediaPipe |
| AI-08 | Offline text-to-speech into an audio clip | 7 | MUST | NOT STARTED | sherpa-onnx |
| AI-09 | CPU or accelerator choice with compatibility check | 7 | SHOULD | NOT STARTED | |
| AI-10 | Noise reduction / speech enhancement | 7 | SHOULD | NOT STARTED | Pick model, log in DECISIONS.md |
| AI-11 | Voice isolation from music | 8 | STRETCH | NOT STARTED | |
| AI-12 | Smart reframe to another aspect ratio | 8 | STRETCH | NOT STARTED | |
| AI-13 | Highlight detection and automatic clip selection | 8 | STRETCH | NOT STARTED | |
| AI-14 | Image and video enhancement | 8 | STRETCH | NOT STARTED | |
| AI-15 | Subtitle translation with a local model | 8 | STRETCH | NOT STARTED | |
| AI-16 | Script assistance with a local language model | 8 | STRETCH | NOT STARTED | |

## 16. Settings (SET)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| SET-01 | Default aspect ratio, resolution, frame rate | 1 | MUST | IMPLEMENTED | Part D: only the default aspect ratio remains (Original by default); resolution and frame rate now come from the first video (`AutoFormat`) |
| SET-02 | Autosave interval and backup count | 1 | MUST | IMPLEMENTED |  |
| SET-03 | Storage usage; clear cache and temp files | 1 | MUST | IMPLEMENTED |  |
| SET-04 | Theme: dark or true black | 1 | SHOULD | IMPLEMENTED |  |
| SET-05 | Preview resolution, proxy quality, hardware acceleration | 6 | MUST | NOT STARTED | |
| SET-06 | Export defaults: resolution, fps, bitrate, codec, folder | 2 | MUST | VERIFIED | Owner: Part C and Part D checklists passed on the GT 50 Pro with 0.2.0-m2d, 2026-12-08 (including divider resize, cancel, long export with the screen off, HDR export). Part D (2026-12-08): Settings › Export defaults: resolution (Same as project or a class), frame rate (Same as project or 24–60), quality (Auto) and save location (Gallery or Choose each time). Codec stays H.264 in v1; bitrate is set by quality |
| SET-07 | AI defaults: model, accelerator, quality | 7 | MUST | NOT STARTED | |
| SET-08 | Language | 9 | SHOULD | NOT STARTED | |

## 17. Testing and release (QA)

| ID | Feature | M | Priority | Status | Notes |
|---|---|---|---|---|---|
| QA-01 | Owner runs each milestone's phone checklist in airplane mode | every | MUST | NOT STARTED | Owner-run |
| QA-02 | Preview/export parity test across a multi-track project (frame comparison at sample times) | 6 | MUST | NOT STARTED | |
| QA-03 | Large-file test: 10-minute 4K source | 6 | MUST | NOT STARTED | |
| QA-04 | Low-memory test via simulated trim-memory events | 6 | MUST | NOT STARTED | |
| QA-05 | Benchmark on the GT 50 Pro with a report template | 6 | MUST | NOT STARTED | Owner-run |
| QA-06 | Build, install and user documentation | 9 | MUST | NOT STARTED | |
| QA-07 | Licensing review of DEPENDENCIES.md | 9 | MUST | NOT STARTED | |
| QA-08 | Feature completion report | 9 | MUST | NOT STARTED | |
