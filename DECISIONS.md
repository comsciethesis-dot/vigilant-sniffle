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

### 2026-12-07 — Edits return a result, not a bare timeline
The locked rule says every edit is a pure function `Timeline → Timeline`. Each edit in `:core:model` is still pure and never changes its input, but it returns `EditResult`: either `Applied(timeline, selection?)` or `Rejected(reason)`. Refusals such as a locked track, an overlap or a clip shorter than one frame need a reason the owner can read, and an exception or an unchanged timeline would hide it. The suggested selection lets paste and duplicate select what they created. This refines the locked rule rather than changing it.

### 2026-12-07 — What goes on which track
Video tracks hold video and image clips; audio tracks hold audio clips. A video with sound becomes two linked clips: the picture on a video track and the sound on an audio track (TL-25). Video tracks always sit above audio tracks. New video tracks go on top and new audio tracks at the bottom. New clips go on the lowest video track with room, or the highest audio track with room, or a new track if none has room.

### 2026-12-07 — Rounding to frames
Every clip edge is on a frame boundary of the project rate, computed by `FrameMath` with integer maths. A clip made from a source gets the whole frames that fit inside the source (rounded down), so it never reads past the end of its file. Positions given by a touch or a time round to the nearest frame. When the project frame rate changes, edges move to the nearest new frame. A clip that would then read past its source is shortened by the remainder of one frame. The change is refused if any clip would become shorter than one frame.

### 2026-12-07 — Overlaps are refused, not overwritten
Part A has no overwrite or insert edits. A move onto an occupied spot is refused with the track's name, and the timeline doesn't change. Outside ripple mode, a trim stops at the neighbouring clip. Paste and duplicate use the original track if it has room, then another track of the same kind, then a new track.

### 2026-12-07 — Ripple scope and linked clips
Ripple delete and ripple trim move the later clips on the tracks that lost or trimmed a clip. Other tracks don't move, so a music bed stays where it is. Any clip linked to a moving clip moves by the same frames, even on a track the edit didn't touch, so a video's picture and sound never drift apart. If that would make clips overlap, start a clip before 0 or move a clip on a locked track, the edit is refused with the reason. A ripple trim of linked clips that share one track is refused too. The first version moved only the edited tracks, which let linked sound fall out of sync. The 500-random-edit test now checks that linked clips always move together, and it caught that bug.

### 2026-12-07 — Undo history
Undo is a bounded stack of whole-timeline snapshots, 200 by default (locked decision), held in memory for the open project. It is not saved in the manifest, so closing the project or the app starts a fresh history. A frame-rate change clears the history, because older snapshots are on the old rate's frame grid.

### 2026-12-07 — Media in use can't be removed
Removing a media item that clips on the timeline use is refused, and the message says how many clips use it. Delete those clips first. This keeps the manifest free of clips that point at nothing.

### 2026-12-07 — The editor owns the open project
The editor screen's view model opens the project and closes it (after a final save) when the owner leaves the editor. The project workspace (media, settings, backups) is opened from the editor and shares that session; it no longer closes it. The Editor tab resumes the project opened most recently (by `lastOpenedAtMs`). If there is none, it says so and offers "Go to Projects".

### 2026-12-07 — Landscape editor without recreating the activity
The editor screen sets the activity to sensor landscape and hides the system bars, and restores portrait when it leaves. The activity declares `configChanges` for orientation and screen size, so rotating doesn't recreate it and nothing in progress (gestures, dialogs, imports) is lost. It is `singleTask`, so opening a `.vedit` file from a file manager goes to the running app (`onNewIntent`) instead of starting a second copy.

### 2026-12-07 — Thumbnail strips and waveforms are a rebuildable cache
Waveforms (100 peaks per second, 8-bit) and thumbnail strips (at most 100 tiles at 1 s or longer intervals, 64 px high, one JPEG sprite) are stored in the app's cache folder, keyed by the media fingerprint. Projects that use the same file share them, and Android may delete them at any time; they are then regenerated. Both are made by streaming the file (MediaExtractor + MediaCodec for audio, MediaMetadataRetriever sync frames for video), never by loading it whole. Files are written atomically, and a damaged cache file is deleted and rebuilt. Strips in memory are capped at the smaller of 96 MB and a quarter of the app's heap limit. They are dropped on `TRIM_MEMORY_BACKGROUND` and reloaded from disk when shown again.

### 2026-12-07 — Fixed centre playhead
The playhead stays at the centre of the timeline, and dragging scrolls the timeline under it. That is how scrubbing works: when scrolling stops, the playhead settles on the start of a frame. Tapping the ruler jumps there. Zoom runs from 0.02 dp per second up to 80 dp per frame.

### 2026-12-07 — Part A preview is a still frame from MediaMetadataRetriever
Part A has no playback, and the compositor (`:engine:render`) is Part B. The preview shows the real frame under the playhead 120 ms after scrubbing stops: `MediaMetadataRetriever` with `OPTION_CLOSEST` for video, and `ImageDecoder` for photos. It shows the topmost visible clip only; no compositing. It may differ by one source frame from the compositor's frame choice in Part B. Part B replaces it with `Compositor.renderFrame`. HDR sources are shown untone-mapped, with a note saying so. A file that can't be decoded shows the decoder's reason.

### 2026-12-07 — Editor UI tests on Robolectric
This container has no KVM, and the CI emulator job only runs by hand, so the editor's screen tests run on the JVM with Robolectric 4.18.1 and native graphics. They run in `testDebugUnitTest` on every push. They use the real view model, project session, Room index (in memory) and files, and send real taps, drags, long-presses and pinches. Robolectric's native graphics threads abort the process if `java.nio` buffer classes aren't loaded yet, so the tests load them first. Their screenshots are saved to `feature/editor/build/outputs/editor-ui/`. They aren't a substitute for the owner's check on the phone, because Robolectric renders the UI but doesn't decode media.

### 2026-12-07 — Opening `.vedit` files from a file manager (PRJ-21)
Android has no MIME type for `.vedit`, so file managers send it as `application/octet-stream`, `application/zip` or `application/x-vedit`. The intent filter accepts those types for `content://` URIs. The Projects screen then refuses any file whose name doesn't end in `.vedit`, and asks before importing one that does.

### 2026-12-07 — Version code 2
The Milestone 2 Part A build is `versionCode 2`, `versionName 0.2.0-m2a`. It installs over Milestone 1 with the same signing key, and the M1 projects are migrated to manifest v2 when opened.

### 2026-12-07 — Portrait editor (owner decision; replaces the landscape editor)
The owner asked for a CapCut-style portrait editor: the video big and clear, and few buttons. The editor is now locked to portrait: a slim top bar, the preview (full width, at least 35% of the screen by default, with a draggable divider to the timeline), a control row (play/pause, time, undo, redo, full screen), the timeline with its fixed centre playhead, and a bottom toolbar that changes with the selection and shows at most 6 actions. Everything else is in More. The permanent media panel and the labelled button grid are gone; Add media opens a full-screen grid. Only the full-screen preview may rotate. CLAUDE.md's UI section and UI-05 were changed to match. This supersedes "Landscape editor without recreating the activity"; the activity still handles rotation itself (`configChanges`), so the full-screen rotation recreates nothing.

### 2026-12-07 — Relinking to a file of another length
After a relink, clips made from the item must still lie inside the new file. A clip that would read past the new end is shortened to the whole frames that fit; a clip that starts past the new end is removed (with its linked partner when that comes from the same file). Locked tracks are changed too, because the file itself changed. The change is one undoable timeline edit, and the owner is told which clips changed. Undo restores the old clip lengths; the playback engine then shows the last frame and silence for any part past the file's end. Relinking to a different kind of file (for example a photo for a missing video) is now refused, because clips are typed by their media.

### 2026-12-07 — Playback engine modules: `:engine:render` and `:engine:audio`
Part B adds `:engine:render` (frame planning, the GL ES 3 compositor, MediaCodec decoding into SurfaceTextures, photo textures, codec checks) and `:engine:audio` (clock, mix plan, PCM conversion and resampling, clip readers, the AudioTrack player). The rules about what is visible or audible at a moment are pure Kotlin (`FramePlanner`, `AudioMixPlan`, `Fit`, `TexCoords`, the clocks) and are unit-tested on the JVM. `Compositor.renderFrame(timeline, timeUs, target, scale)` is the only function that draws timeline frames; the preview calls it on its own render thread, and Part C's export will call it unchanged with the encoder's input surface as the target. No third-party library was added.

### 2026-12-07 — HDR to SDR tone mapping in the shader
10-bit HLG and PQ sources are tone-mapped in the compositor's fragment shader, the same for preview and export. Where the GPU has `GL_EXT_YUV_target`, the shader reads the decoder's raw Y'CbCr (BT.2020, limited or full range, as the format says) and converts it itself; otherwise it takes the driver's RGB as the HDR signal. Steps: (1) PQ: the SMPTE ST 2084 EOTF to absolute nits; HLG: the BT.2100 inverse OETF, then the HLG OOTF for a 1000-nit display (system gamma 1.2 on BT.2020 luminance). (2) The BT.2390 EETF, a Hermite knee in the PQ domain, maps a 1000-nit source peak to 203 nits (BT.2408 reference white for SDR). It is applied per channel. (3) BT.2020 to BT.709 primaries with a 3×3 matrix, clipping out-of-gamut colours. (4) Normalise 203 nits to 1.0 and apply the BT.709 OETF. Static metadata (MaxCLL, mastering peak) is not read in v1, so every source is assumed to peak at 1000 nits. The preview shows "HDR shown as SDR" while it tone-maps. Whether the result looks right on the owner's phone is checklist item 10.

### 2026-12-07 — Decode budget and dropping frames
The preview's decode budget is measured at runtime (DEV-04, "detect, don't assume"). It is the largest standard performance point (720p30 up to 2160p240) that the device's hardware H.264 or HEVC decoders report covering, in pixels per second, with at most 4 open decoders (fewer if a decoder reports fewer instances). If nothing is reported, the fallback is 1080p60 with 2 decoders. A frame keeps the top layers that fit in the decoder count. When the visible layers need more pixels per second than the budget, or more than 15% of the frames requested in the last second weren't drawn in time, the preview shows "Preview can't keep up". Frame requests are coalesced: the newest time always wins, so a slow frame drops the ones behind it instead of building a queue. The picture never freezes the audio, and nothing waits on the UI thread. Layers fully hidden by an opaque full-canvas layer above them are not decoded at all.

### 2026-12-07 — Master clock
While playing, the AudioTrack's reported playback position (`getTimestamp`) is the master clock. Between reports it is extrapolated by at most 100 ms, never runs backwards, and ignores reports of 0 frames played (start-up). Each display refresh (Choreographer) shows the frame that contains the clock's time. With nothing audible on the timeline (no audio clips, all muted, or every audible source unusable), or if the sound output fails to open, the clock is the monotonic system clock from the moment play was pressed. `PlaybackClockTest` simulates 10 minutes at 24, 30 and 60 fps, with 50 ms output latency, an 80 ppm clock drift and jittered reports, and checks that the chosen frame is never more than one frame from the correct one.

### 2026-12-07 — Resampling for preview
Sources that aren't 48 kHz are resampled to 48 kHz with linear interpolation, per channel. Mono is copied to both channels; more than 2 channels are folded down, with the centre at −3 dB. Linear interpolation is enough for preview monitoring but adds some high-frequency roll-off and aliasing. Part C (export) should use a better resampler (windowed sinc) or confirm by listening that linear is acceptable; that decision is open.

### 2026-12-07 — Playback speed deferred; loop only
PRV-04 is a SHOULD. Looping (back to the in point, or the start, at the out point or the end) is built. Playback speed is not: with a speed change, the AudioTrack's reported frame position no longer maps 1:1 to timeline time, and that mapping can't be verified without the phone. It stays NOT STARTED rather than being shipped untested.

### 2026-12-07 — Version code 3
The Milestone 2 Part B build is `versionCode 3`, `versionName 0.2.0-m2b`. It installs over 0.2.0-m2a with the same signing key. The manifest schema is unchanged (v2).

### 2026-12-08 — "Original" aspect ratio is the default (owner request)
New projects and the Settings default are "Original": the canvas takes the displayed shape of the first video or photo added (rotation honoured, so a portrait phone video gives 9:16), at the resolution class chosen (for example 1080). The shape is snapped to a preset ratio within 1%, otherwise reduced exactly. A ratio picked at project creation wins. Once the canvas has a shape, later media doesn't change it. Stored as `originalAspect` in the project settings, with no schema change (the field has a default).

### 2026-12-08 — Aspect ratio tool and undo of settings
The Aspect ratio tool (Original, 9:16, 16:9, 1:1, 4:5, 4:3, 21:9) keeps the short side of the resolution (1080 stays 1080, so 21:9 at 1080 is 2520×1080). Clips stay fitted and centred, because placement is computed from the canvas at draw time. Undo/redo now snapshots the timeline and the project settings together (`UndoHistory<ProjectState>`), so a canvas change undoes like an edit. A frame-rate change still conforms the timeline and starts the history over.

### 2026-12-08 — Bottom toolbar without pop-up sheets (owner request)
The More sheet is removed. The bottom toolbar is one horizontally scrollable row of 72 dp buttons (about five in view on the GT 50 Pro). Group buttons open their level in the same bar, with a back arrow fixed at the left that returns one level. Selecting a clip or marker swaps the bar to its tools, and that back arrow deselects and returns to the main level. Snapping, Ripple mode and Loop playback are switches under Edit options. Every action that was in More is at most two taps from the main level (`EditorLayoutTest`). Media picking and export still use full-screen sheets.

### 2026-12-08 — Preview size and the resize fix
The preview starts at 50% of the editor's height (it was 52% of the space between the bars). The divider moves it between 120 dp and the height that still leaves the timeline a 24 dp ruler and three 48 dp rows. The SurfaceView now always fills the preview area. The canvas is drawn into a viewport fitted and centred with integer maths (`CanvasPlacement`, tested at many sizes), using the buffer size EGL reports. On every size change the current frame is redrawn at once, even while paused, and again 48 ms later, because the window buffer can follow the new size a frame late.

### 2026-12-08 — Timeline end and time display
The playhead can't move past the end of the last clip (`PlayheadLimit.clamp`); at the end the last frame stays on screen. Empty space is still drawn after the end, and dragging a clip past it extends the timeline. The time reads MM:SS / MM:SS, with H:MM:SS when the timeline is an hour or longer. "+FFf" frames are shown only while stepping frame by frame or when zoomed in to at least 12 dp per frame.

### 2026-12-08 — Export bitrates (until Milestone 6 presets)
H.264, by the pixel count of the frame (portrait uses the same row): up to 720p 8 Mbps (12 Mbps above 30 fps); up to 1080p 16 (24); up to 1440p 24 (36); up to 2160p 45 (68); larger frames scale the 2160p figure by pixel count. AAC-LC 48 kHz stereo at 192 kbps. Keyframe every second; the encoder's default rate-control mode. Estimate = (video + audio bitrate) × duration.

### 2026-12-08 — Free space needed to export
The export is written to app storage and then copied to the destination, and both are usually on the same phone storage. So it starts only if free space ≥ 2 × estimate × 1.1 + 256 MB. The 10% covers bitrate overshoot and the MP4 index, and 256 MB is left free for the system. Otherwise the sheet shows the numbers and refuses.

### 2026-12-08 — Encoder choice and no silent fallback
The H.264 encoder is chosen at run time from `MediaCodecList`: the first hardware encoder whose capabilities support the project's size and frame rate, else a software encoder that does, else the export is refused with each encoder's limit. The size and rate are never lowered silently. On the GT 50 Pro the software encoder stops at 1808 px, so 1080p and above need the MediaTek hardware encoder. The encoder is tagged BT.709, limited range, SDR.

### 2026-12-08 — Windowed-sinc resampler for export
Export resamples non-48 kHz sources with our own Kaiser-windowed sinc: 32 zero crossings, β = 9, cutoff 0.94 × the lower Nyquist frequency, and a table of 512 steps per zero crossing with linear interpolation between them. `SincResamplerTest` measures a 44.1 kHz 1 kHz tone at over 80 dB SNR, a 30 kHz tone in a 96 kHz source attenuated by more than 60 dB, and timing exact to the sample. The preview keeps the linear resampler, which is cheaper. No library was added. Samples are converted to 16-bit for the AAC encoder with triangular dither.

### 2026-12-08 — Export runs on a frozen copy and never skips a clip
Starting an export freezes the timeline, settings, media and codec results into an `ExportJob`. Later edits don't change a running export, and the export never writes the project. If any visible clip can't be drawn (missing file, decoder failure, more overlapping videos than the measured decoder budget), or any audible clip can't be decoded, the export stops with that reason rather than leaving the clip out. The compositor now reports layers dropped for the decoder budget as problems; the preview shows them too.

### 2026-12-08 — Thermal pause during export
While PowerManager reports SEVERE or hotter, the export pauses between frames. It resumes once the status is MODERATE or cooler, so it doesn't toggle at the boundary. The sheet and notification say it is paused for heat. Slowing down at MODERATE is not done in v1.

### 2026-12-08 — Version code 4
The Milestone 2 Part C build is `versionCode 4`, `versionName 0.2.0-m2c`, with the same signing key. The manifest schema is unchanged (v2); `originalAspect` defaults to false for existing projects.

### 2026-12-08 — Photo picker for videos and photos (owner approval; changes a locked decision)
The owner approved a change to the Media decision. Videos and photos are now imported through Android's system photo picker (`PickMultipleVisualMedia` with `EXTRA_PICK_IMAGES_IN_ORDER`). It needs no permission, and its ID-based links survive renames and moves inside the gallery. Audio and other files still use the Storage Access Framework, opened in the Audio section (`EXTRA_INITIAL_URI` = the media documents provider's audio root). Persistable read grants are taken either way. No broad storage permission was added. CLAUDE.md was updated.

### 2026-12-08 — EXP-06, EXP-07, EXP-09 and SET-06 pulled into Milestone 2 (owner request)
Export resolution, frame rate, quality and the Settings export defaults moved from Milestone 6 to Milestone 2 Part D. Text overlays, effects and the other Milestone 6 export items stay where they were.

### 2026-12-08 — New project without a setup screen (CapCut-style)
New project opens the photo picker straight away; Cancel creates nothing. Add creates "Project yyyy-MM-dd HH.mm", imports the picks, and places them on the main video track in the order the picker returned them, as one edit (`ClipPlacement.addSequence`). Video sound stays linked, and the editor opens. If none of the picks can be used, the project is deleted again and the reasons are shown. Picks that fail while others work are listed when the editor opens. The aspect stays Original. `AutoFormat` takes the resolution class from the first video's short side (snapped to the nearest of 720/1080/1440/2160; ties go larger) and the frame rate from its reported rate (nearest of 23.976/24/25/29.97/30/50/59.94/60). With only photos, or no reported rate, it uses 1080p and 30 fps. The format is set before the first edit, so it is not an undo step. The Settings options for the new-project resolution and frame rate are removed; the default aspect stays. Existing projects are unchanged, and the manifest schema is unchanged (v2), so no migration.

### 2026-12-08 — Export options and quality tables
Resolution is 720p, 1080p, 2K (1440p) or 4K (2160p) as the short side at the project's shape; the project's own class keeps its exact size. Each option is checked against the encoder's runtime capabilities, and one no encoder can make is disabled with the reason. The note "Your clips are Np; exporting larger won't add detail." appears when the class is above the largest visual clip's short side. Frame rate offers 24/25/30/50/60 plus the project's own rate when it isn't one of those. When it differs from the project's, each output frame shows the nearest project frame, computed with exact rationals (`FrameMath.nearestFrameTo`, ties go to the earlier frame). The quality tables are in kbps by short side, ≤30 fps / >30 fps. Smaller: 720 4000/6000, 1080 8000/12000, 1440 12000/18000, 2160 22000/34000. Standard (the Part C table): 8000/12000, 16000/24000, 24000/36000, 45000/68000. High: 12000/18000, 24000/36000, 36000/54000, 68000/100000. A frame that is not 16:9 is scaled by its pixel count against short × short·16/9. Auto takes the highest source video bitrate on the timeline: the container bitrate, or size × 8 ÷ duration, minus an assumed 128 kbps for sound (never below half). It scales that by (output pixels ÷ source pixels)^0.75 × (output fps ÷ source fps)^0.5. It clamps between max(300 kbps, 0.01 bits per pixel per frame) and the High table. With no video clips, Auto uses Standard and says so. The sheet shows which source Auto matched and the live size estimate.

### 2026-12-08 — Saving to the gallery
By default the export is saved to the gallery through MediaStore, under `Movies/VEDIT Studio`. It is inserted with IS_PENDING, copied, synced, then published, and the entry is deleted again on failure or cancel. No storage permission is needed (scoped storage, API 29+). "Change" picks a document with SAF as in Part C. The Settings default can be "Choose each time". The default file name is the project name plus "yyyy-MM-dd HH.mm", and it can be edited.

### 2026-12-08 — Offline files
A file that can't be opened (renamed, moved, deleted or access lost) is reported to the owner with one sentence: "This file was renamed, moved or deleted. Tap to relink." The system's exception text goes only to the log. The timeline labels the clip "Offline: name". The preview shows a card for the offline file under the playhead (or the first one on the timeline) that opens the existing relink flow with its fingerprint check (`RelinkFlow`, shared with Project › Media). Readability is checked again each time the editor returns to the foreground.

### 2026-12-08 — Version code 5
The Milestone 2 Part D build is `versionCode 5`, `versionName 0.2.0-m2d`, with the same signing key. The manifest schema is unchanged (v2).

### 2026-12-08 — Manifest schema v3: clip look and speed
Each clip gains `speedPercent` (25–400, 100 for photos and freeze frames), `keepPitch` (default true), `frozen` and `visual`. `visual` holds x and y as the centre offset in canvas fractions, scale, rotation (clockwise degrees), flipH, flipV, crop (fractions of the upright picture), opacity, fit (FIT/FILL), background (NONE/COLOR/BLUR), backgroundColor (ARGB) and blend. Migration `v2ToV3` writes the defaults explicitly into every clip and refuses a v2 file that already has `visual`. Fixture test: `ManifestV3Test` with `fixtures/manifest-v2.json`. Projects saved by 0.3.0 can't be opened by 0.2.x, which refuses newer schemas with a message.

### 2026-12-08 — Speed: timeline length, sync and ripple
A speed change scales the clip's timeline length: new frames = round(old frames × old % ÷ new %), limited by the source that's left. Source time at timeline offset d is `sourceIn + floor(d × % ÷ 100)`, so video and linked sound use the same mapping and stay in sync; linked clips get the same speed. Later clips on the changed tracks ripple by the length difference, so nothing overlaps and nothing is left behind (`SpeedEdits.setSpeed`).

### 2026-12-08 — Keep pitch: WSOLA time-stretch
With Keep pitch on, the sound is time-stretched by WSOLA (waveform-similarity overlap-add) on the 48 kHz stereo mix input: Hann window of 1920 samples (40 ms), synthesis hop 960, a ±480-sample search for the best cross-correlation with the natural continuation. Pitch is unchanged; length follows the clip. With Keep pitch off, the sound is resampled by linear interpolation (varispeed), so pitch follows speed like tape. The same `SpeedStage` serves preview and export. No library: none in the dependencies offers this offline under a compatible licence and size. `SpeedStageTest` checks lengths at 0.25x–4x and that a 440 Hz tone keeps its frequency.

### 2026-12-08 — Freeze frame
Freeze splits the video clip at the playhead and inserts a 3-second "frozen" video clip that shows source time `clip.sourceTimeAt(playhead)` for its whole length. Later clips on that track and on linked tracks ripple by 3 s. The still is a normal clip: it can be trimmed, moved, deleted and given a look; it has no speed and no sound.

### 2026-12-08 — Compositing: offscreen canvas and blend modes
`Compositor.renderFrame` now draws all layers into an offscreen RGBA8 canvas at the target's size, then blits it to the target. Normal blending uses fixed-function GL with premultiplied alpha. Multiply, Screen, Overlay, Lighten and Darken use the W3C separable formulas in the fragment shader. The canvas is copied to a second buffer before the layer is drawn and read as the backdrop with `texelFetch`. Opacity mixes the blended result with the backdrop. `BlendMath` is the CPU reference, and an instrumented test compares the two.

### 2026-12-08 — Canvas background: colour or blur
Background is per clip and fills the whole canvas under that clip only. Colour: a clear to the chosen colour. Blur: the clip's own picture, filled to the canvas, drawn at 1/8 size, then 3 iterations of a 9-tap separable Gaussian, then stretched over the canvas with linear filtering. Same code for preview and export.

### 2026-12-08 — Overlay placement
Overlay puts each picked video or photo at the playhead on the nearest video track above the main track that is free for the clip's length and unlocked, otherwise on a new track at the top. If there is no video track, an empty main track is made first. Scale 50%, centred, the overlay selected. Several picks go one after another. Overlay sound is a linked clip on an audio track like any video's.

### 2026-12-08 — Emulator decoding prefers software
On an emulator (detected from Build.HARDWARE, PRODUCT and FINGERPRINT: goldfish, ranchu, sdk_gphone, emulator, generic), the video decoder is the first software-only one for the type, for example `c2.android.avc.decoder`. The host-backed goldfish decoder gave no frames to a SurfaceTexture under swiftshader. Real devices keep the platform's first choice (hardware). `EmulatorCheckTest`.

### 2026-12-08 — Auto-crop thresholds
Auto-crop samples 7 frames spread over the clip's source range (MediaMetadataRetriever, 360 px wide; photos once), converts them to BT.709 luma, and scans in from each edge. A row or column is a bar if, on every frame, its mean luma is ≤ 24 and at most 2% of its pixels are above 40. Bars thinner than 1% of the side are ignored. An all-dark frame gives no crop. The result is one undoable crop edit.

### 2026-12-08 — Gestures and snapping on the preview
The selected clip's box is drawn with the same `LayerGeometry` the compositor uses. A gesture accumulates the raw transform and snaps a copy: the centre or bounding edges to the canvas edges and centre lines within 8 dp, rotation to multiples of 90° within 4°. A light vibration (TextHandleMove) fires when a snap first catches. The look is shown live through a preview-only override and recorded as one undo step when the last finger lifts. While the Crop level is open, the preview shows the whole picture with the crop frame on it.

### 2026-12-08 — Version code 6
The Milestone 3 Part A build is `versionCode 6`, `versionName 0.3.0-m3a`, with the same signing key. Manifest schema v3 (migration from v2 above).

### 2026-12-08 — AAC priming and padding in export
MediaMuxer can't write an MP4 edit list, so the encoder's priming made the sound start late and run about 64 ms long. The export now measures the AAC encoder + platform decoder delay once per process (a short silent-then-tone probe through the same encoder settings) and drops the whole access units that hold only priming (the delay rounded to the nearest 1024 samples, so the remaining offset is under 10.7 ms, well inside one frame). Kept units are timestamped from their count (k × 1024 / 48 kHz), units that start after the timeline's last sample are dropped as padding, and each track's end is set with a zero-size end-of-stream sample at the exact end time. Negative timestamps were not used: MediaMuxer's handling of them could not be checked from here. `AacTimingTest`, `ExporterTest.soundStartsAtTimeZeroAndEndsWithTheVideo`.

### 2026-12-08 — Text tracks and subtitle tracks
Two new track kinds: Text (free text clips, each with its own style and the same look as pictures: position, scale, rotation, opacity, blend) and Subtitles (timed cues sharing one track-wide style and a track-wide height). Both are always above every video track (`TimelineValidator` checks it), so text is drawn after all pictures, bottom to top. New text tracks and subtitle tracks go to the top. Crop, flip, canvas, speed and replace don't apply to text and aren't offered. Keyframes for text (TXT-05's animation part) are Part C.

### 2026-12-08 — Text layout in reference units
Text is laid out once, independent of output size, on a reference canvas whose short side is 1080 px: font size in those pixels, lines wrapped at 90% of the canvas width. The same layout is then scaled to the canvas, so line breaks and proportions are identical in the preview, in a 720p export and in a 4K export. Bitmaps are drawn at the scale the text is shown at (preview size, or export size, times the clip's zoom), rounded up to the next quarter power of two so a pinch doesn't redraw every frame, capped at 4096 px. Draw order: box, shadow, outline, fill. Layouts are cached by text, style and wrap width; textures by that and the raster scale.

### 2026-12-08 — Overlapping SRT cues
A subtitle track holds non-overlapping cues. Overlapping cues in an SRT file are not retimed or dropped: each goes onto the first of the imported tracks ("name", "name (2)", …) where it fits. An SRT with any malformed entry is not imported at all; every problem is listed with its line number. SRT is read as strict UTF-8 (with or without BOM, CRLF or LF) and written as UTF-8 with CRLF.

### 2026-12-08 — Fonts
Six OFL fonts are bundled (DEPENDENCIES.md). Imported TTF/OTF files are checked (file signature, and Android must be able to load them), copied atomically into `files/fonts/<id>.<ext>` with the id `u-` + the first 16 hex digits of the file's SHA-256, and recorded in the project's manifest (`fonts`, schema v4). A text whose font can't be loaded is never drawn in another font: the preview reports it and the export refuses with the reason. Synthetic bold is used when a font has no bold face; italic is a slant.

### 2026-12-08 — Manifest schema v4
v4 adds clip `text` and `textStyle`, track `textStyle` and `subtitleY`, and the project's `fonts` list. Migration `v3ToV4` fills the defaults; fixture `manifest-v3.json` and `ManifestV4Test`.

### 2026-12-08 — Preview taps and two-finger pivot
A tap on the preview selects the topmost visible clip under the finger (text above pictures, upper tracks above lower), using the same geometry the compositor draws; the selected clip keeps a 24 dp margin so it's easy to grab. A tap on empty canvas deselects. Pinch and twist now turn and scale the clip about the fingers' midpoint instead of the clip's centre, so the part under the fingers stays there.

### 2026-12-08 — Toolbar labels
Owner request: labels 12 sp with 24 dp icons; buttons 64 dp wide (about six in view on the GT 50 Pro), wider only when a label couldn't otherwise fit on two lines without breaking a word. Labels wrap to a second centred line and are never ellipsized. The bar's height follows the phone's font size (each line converted on its own, because Android 14+ scales large fonts non-linearly). Checked at 100% and 130% font size.

### 2026-12-08 — Relink banner
The offline-file notice is a compact banner at the top of the preview with a Relink button; only the button takes touches, so the rest of the preview stays usable.

### 2026-12-08 — Version code 7
The Milestone 3 Part B build is `versionCode 7`, `versionName 0.3.0-m3b`, with the same signing key. Manifest schema v4.

### 2026-12-08 — Dex stored compressed; APK release gate (0.3.0-m3b-fix1)
The GT 50 Pro refused 0.3.0-m3b (81.36 MB) with "package appears to be invalid", while 0.3.0-m3a (79.94 MB, same key) had installed. Locally rebuilt m3a and m3b APKs pass apksigner (v2, same certificate), aapt2 and `zipalign -c -P 16 4`; their manifests differ only in the version; the only content added is 14 font and licence files in `assets/fonts`; the published m3b file is byte-identical to a local build. No defect was found, so the cause is **not confirmed**. Most of the size is unshrunk dex (79 MB, 42 MB of it the Material icons library) stored uncompressed. With the owner's choice, dex is now stored compressed (`packaging.dex.useLegacyPackaging = true`): the APK is about 28 MB, with no code change. Native libraries stay uncompressed and 16 KB aligned. CI now refuses to publish an APK that fails the gate (INF-09). R8 shrinking of the debug build was not chosen, because reflection-only classes could be removed without any test here noticing.

### 2026-12-08 — Version code 8
`versionCode 8`, `versionName 0.3.0-m3b-fix1`, same signing key and schema v4. Code is unchanged from 0.3.0-m3b.

### 2026-12-08 — Layer order follows the track order across all visual tracks (M3 Part B2)
Owner request: text can go under an overlay. Video, text and subtitle tracks now form one stack, top track in front; the old rule "text tracks above video tracks" is gone, and the only ordering rule left is that no visual track sits below an audio track. The compositor merges pictures and text by track index (`DrawOrder`, shared by preview and export); text under a picture that hides everything below is not drawn, like pictures. A Layer move (Bring forward, Send backward, Bring to front, Send to back) takes a clip onto the adjacent track if it is the same kind, unlocked and free for the clip's length; otherwise the clip's track moves (if the clip is alone on it) or a new track of the clip's kind is inserted beyond the one passed. Clips never overlap and a move is one undo step. Subtitle cues keep their track (their track moves by its header). Headers show the layer number (1 = front) and reorder by long-press drag (`TrackEdits.moveTo`, one undo step).

### 2026-12-08 — Manifest schema v5: shadow as distance and angle
v5 adds text opacity, underline, case, shadow opacity and angle, box padding, and glow (on, colour, intensity, size). The v4 shadow offset was the same distance right and down; v5 stores a distance along an angle, so `v4ToV5` multiplies the offset by √2 and sets the angle to 45°, which draws the same shadow. v4 drew the shadow colour's own alpha, so migrated styles get shadow opacity 1.0 (new styles default to a black shadow at 70%). Box padding 0.3 was v4's fixed value. The shadow is now drawn as a translated, blurred copy of the letters (`BlurMaskFilter`) instead of `setShadowLayer`, so its opacity applies separately; glow is a blurred, widened copy under the letters. Fixture `manifest-v4.json` (written by the m3b code) and `ManifestV5Test`.

### 2026-12-08 — Text editing in a sheet, not the toolbar (M3 Part B2)
Owner request (CapCut-style). Editing text opens a sheet under the preview in place of the timeline and toolbar: the field with a full-screen button and a check mark, a drag handle with three resting heights (just the field; half the editor, the default; everything but the top bar and 120 dp of preview), and the tabs Fonts, Styles and Presets. The preview takes the space above, so the whole canvas and the text stay in view. Typing is shown live and recorded as one undo step by the check mark, Back, or leaving the sheet; blank text is not applied. Sliders preview live and record one step on release. The old Font, Style (Colour, Size, Stroke, Shadow, Box), Alignment and Presets toolbar levels are removed. This is an exception to "no pop-up sheets for tool actions" that the owner asked for; it is part of the screen, not a modal.

### 2026-12-08 — Saved text styles
"Save current style" stores the look (the whole `TextStyle`) in app storage as `text-presets.json`, outside every project, so the owner's styles are offered in all projects; written atomically (temp file, sync, rename). The store reads leniently (unknown fields ignored, missing ones default), unlike manifests, because a saved style is a convenience, not project data; an unreadable file is renamed `.bad` rather than overwritten. Saved styles are named "My style N" and can be deleted from their tile.

### 2026-12-08 — Gestures anywhere on the preview
With one visual clip selected (and visible at the playhead), a drag, pinch or twist anywhere on the preview transforms that clip, pivoting around the fingers' midpoint; a tap that doesn't pass the touch slop selects the clip under it or deselects on empty canvas. Without a movable selection, a drag starting on a clip selects and moves that clip as before. One undo step per gesture.

### 2026-12-08 — Export file name date
The default export name is the project name, plus " yyyy-MM-dd HH.mm" only when the name has no date in it (yyyy-mm-dd, yyyy.mm.dd, yyyy_mm_dd, d-m-yyyy, d/m/yyyy or yyyymmdd, years 19xx/20xx), so auto-named projects ("Project 2026-12-08 21.29") don't get the date twice.

### 2026-12-08 — Version code 9
`versionCode 9`, `versionName 0.3.0-m3b2`, same signing key. Manifest schema v5 (migration from v4 above).

### 2026-12-08 — Keyframe model (M3 Part C)
Keyframes are stored per clip as offsets from the clip's start, always on the project's frame grid (`timeOf(nearestFrame(start + offset)) − start`), each holding the full set of animatable values (position, scale, scale X/Y, rotation, opacity, crop). A segment takes the easing of the keyframe it leaves. Presets are the CSS cubic-bezier curves (ease in 0.42,0,1,1; ease out 0,0,0.58,1; ease in-out 0.42,0,0.58,1); a custom curve keeps its control points inside 0..1, so values never overshoot. Rotation interpolates the shorter way round. Before the first and after the last keyframe the values hold. Scale X and Y are a stretch on top of the uniform scale (schema v6, both default 1.0).

### 2026-12-08 — Keyframes under edits
Moving a clip keeps its keyframes (offsets are relative). A trim keeps keyframes outside the visible range, so un-trimming brings the motion back. A split gives each part the keyframes in its range plus a boundary keyframe at the cut with the exact value there; the crossing segment's curve is cut by de Casteljau subdivision so the motion is continuous across the cut. A speed change scales offsets (rounded to the frame grid). A freeze frame takes the look at that moment and no keyframes. Values are exact on keyframes; between keyframes, after a move at NTSC rates (30000/1001), a frame's time from the clip's start can differ by 1 µs, so values can differ by less than 1e-4 (tested to that tolerance).

### 2026-12-08 — Auto-keyframing
Once a clip has keyframes, any change to an animatable value (preview gesture, slider, number field, rotate 90°, reset, crop) creates or updates the keyframe at the playhead. Changes to values that aren't animated (blend, speed, text) never add one. With the playhead outside an animated clip, a change to its look is refused with a message instead of silently changing every keyframe.

### 2026-12-08 — Timeline diamonds and drag-and-drop gestures
Diamonds are drawn on every animated clip; they are touchable only on a selected clip and only in the lower half of its row (14 dp either side), so the trim handles stay reachable in the upper half. A long-press on a clip now lifts it for drag-and-drop; released without moving, it still adds the clip to the selection or removes it (TL-16 kept). Drop rules: the top and bottom quarter of a row are the gaps above and below it (a new track there; picture tracks have no gap below the main track); the middle of the main track is a magnetic insert (the main track is then laid end to end from its first clip, no overlaps, no holes); any other row takes the clip as a free move with snapping. A clip alone on its track takes the track along instead of leaving an empty one. A drop that leaves the timeline unchanged is a cancel and adds no undo step. Linked sound moves by the same time and stays on its track. Auto-scroll starts only after the finger has been out of an edge zone, so lifting a clip near an edge doesn't scroll by itself.

### 2026-12-08 — Text sheet entry
The text clip's separate Font button is removed (owner request). Style opens the text sheet on the tab used last (kept in the editor's view state for the session).

### 2026-12-08 — Version code 10
`versionCode 10`, `versionName 0.3.0-m3c`, same signing key. Manifest schema v6 (keyframes, scale X/Y; migration from v5 with fixture).

### 2026-12-08 — Unbounded rotation (M3 Part C2)
Owner request, CapCut-style: `ClipVisual.rotation` and keyframe rotations are stored in degrees without wrapping (450 is a turn and 90°; -720 two turns back). `clamped()` no longer folds rotation into (-180, 180]; it only replaces a non-finite value with 0 and keeps values within ±3,600,000° so typed nonsense can't reach the manifest. Interpolation moves the raw values, so 0 → 1080 spins three times; the old "shorter way round" rule is gone. Rotate adds 90 (four taps from 0 give 360). Gesture snapping catches the multiple of 90 nearest the current angle within 3°. No schema change and no migration: values saved before keep exactly what they hold. Consequence: an animation saved with 0.3.0-m3c between keyframes on either side of ±180° (for example 170° and -170°) now turns the long way (340°) instead of 20°, because the stored values say so; such projects are at most a day old.

### 2026-12-08 — Cause of the lost rotation, and the half-frame rule (M3 Part C2)
A touch on the timeline stops a fling by cancelling its coroutine, which skipped the `settle()` that puts the playhead on a frame start. The playhead could then rest a few milliseconds before a keyframe: the diamond (checking the frame under the playhead) showed empty, and a twist or Rotate added a new keyframe on the previous frame, while the look at the playhead was interpolated almost entirely from the old keyframe, so the angle seemed to snap back to 0, the Rotate field read 0.0, and playback showed the turn for one frame only. Fixes: the fling settles in a `finally`, and every edit, the diamond and the editor's displayed values use the keyframe within half a frame of the playhead (`KeyframeEdits.keyframeNear`, `lookAt`); a new keyframe goes on the nearest frame (`offsetNear`), so it is always within half a frame of the playhead.

### 2026-12-08 — Transform sub-toolbar and Advanced panel (M3 Part C2)
Owner's CapCut screenshots: Transform is Rotate, Mirror and Advanced. Advanced opens in place of the bottom toolbar (like the curve editor), not as a sheet, so the timeline and the control row with the keyframe diamond stay visible. Rulers: Position ±200% of the canvas (the clip's limit), 8 dp per 1%; Zoom 5–2000%, 6 dp per 1%; Rotate unbounded, 5 dp per degree with large ticks every 15°. Values move in tenths. Y counts upwards on the ruler, as on CapCut, while the manifest's y grows downwards. Mirror is the existing horizontal flip (not animated). The Scale X/Y fields moved to a new **Stretch** clip tool; flip vertical stays under Flip.

### 2026-12-08 — Version code 11
0.3.0-m3c2, same key.

### 2026-12-08 — Text animations: model and schema v7 (M3 Part D)
Text animations (TXT-07) are stored as `TextAnimation` (In, Out, Loop and Captions preset ids, In and Out lengths, loop speed, highlight colour) on a text clip, or on a subtitle track for all its cues. Manifest schema v7 adds `animation` to every clip and track; `Migrations.v6ToV7` sets it to null (fixture `manifest-v6.json`, written by the v6 code). An unknown preset id in a manifest becomes None with a log entry (`TextAnimation.sanitized`), so a project from a later version opens without guessing. Presets are pure functions in `:core:model` (`text.anim`); the compositor, the export and the panel's tiles all evaluate them through `TextAnimator`. Durations default to 0.5 s, are at least 0.1 s, and are scaled down together when In plus Out would be longer than the text.

### 2026-12-08 — How text animations combine
One of each of In, Out, Loop and Captions can be on at once. Each preset works on a unit (whole text, line, word or letter); the text is cut at the finest unit any active preset needs, on grapheme clusters (ICU), so emoji and combining marks stay whole. Movements compose finest first (letter, word, line, whole), each about its own box; within a unit Captions, then In, Loop, Out. Opacity and brightness multiply; the largest blur wins; masks (wipes) intersect; the strongest glow or shadow copy wins; the highlight colour and box come only from Captions. So where two fight, both apply: an In fading a letter in and an Out fading it out multiply, and a Loop's movement rides on top of an In's. Animations are drawn on top of the keyframed look and never write into keyframes. Split keeps In on the first part and Out on the second (Loop and Captions on both); duplicate copies everything.

### 2026-12-08 — Animated text drawing and the background box
Animated text is drawn inside `Compositor.renderFrame` (preview and export) piece by piece: each piece's outline, shadow and glow go in a "back" atlas and its letters in a "front" atlas, cut from the real layout (other characters hidden with a span, so positions, shaping and kerning are exactly the plain text's). All backs are drawn before all fronts, so a letter's shadow never covers its neighbour; Donut, which sorts letters by depth, draws each letter whole, back to front. The pieces are drawn into a canvas-sized layer first, then composited with the clip's opacity and blend mode, as the plain text is. A moment that looks exactly like the plain text (In finished, no Loop) uses the plain path. In letter, word and line animations the background box is not split: it is drawn once behind the whole text, fades in over the In and out over the Out, and follows only whole-text movement. The per-piece shader (`EffectProgram`: 4×4 placement with perspective, blur, soft masks, blinds, brightness, recolour) and `Transform3D` are shared building blocks for Part E and Milestone 5.

### 2026-12-08 — Interpreted presets, seeds, flash limit, caption timing
Preset names come from the owner's list; their motion is our own design, documented one line each in docs/TEXT_ANIMATIONS.md and tested to differ from every other preset in its tab (a motion signature of corners, visibility, blur, brightness and copies over time). Random-looking presets use the clip id's hash as a fixed seed, so a clip looks the same in every preview and export. Flash, Blink and Strobe are capped at 3 flashes per second in real time at any loop speed (photosensitivity guidance). Captions estimate each word's time from its share of the letters through a `WordTimingSource`, so Milestone 7's speech recognition can supply measured timings later. The tiles show "ABC123", and "ABC 123" for word and caption presets, which need two words to show anything.

### 2026-12-08 — Animation tiles and bookmarks
The panel's tiles are drawn by the same GPU drawer as the preview, on their own GL context and thread, at 180×120 px, about 15 frames a second, cached (least recently used beyond 48 MB) and asked for only while a tile is on screen. If the GPU can't draw a tile it shows plain "ABC123" and logs why. Bookmarks are app settings (DataStore), shared by every project, never in a project file. Tapping a tile plays the part of the text where that animation shows, once, then returns the playhead.

### 2026-12-08 — Version code 12
0.3.0-m3d, same key. Manifest schema v7.

### 2026-12-09 — One shared mixer for preview and export (owner, M4 Part A)
Clip sound is mixed by one function for preview (AudioTrack) and export (AAC encoder): `TimelineMixer`, which runs every audible clip through `ClipSound` (channel mode, then gain from volume, volume keyframes and fades via `Clip.gainAt`) and sums them. Which tracks and clips are heard is decided once by `AudioMixPlan`. Preview and export both convert sources to 48 kHz stereo float with the same windowed-sinc resampler (`SincResampler`); on the development machine six 44.1 kHz streams resampled 5 s of sound in 1.34 s, so it is cheap enough for preview. The gain is computed at the exact timeline time every 64 samples (1.3 ms) and interpolated in between. Above 100% the sum is clipped hard to ±1 (no wraparound); Part B's limiter will replace that.

### 2026-12-09 — Fade curve and volume keyframes in decibels
Fades use gain = p² (p = fraction of the fade done; a fade out uses the fraction still to come): it starts at true silence with no step, and since loudness grows roughly with amplitude^0.6, a square rise sounds close to even; the midpoint is −12.04 dB. Each fade is at most half the clip; split keeps the fade in on the left part and the fade out on the right; a trim keeps the stored fade and the heard fade is capped at half the clip, so lengthening the clip again restores it. Volume keyframes interpolate in decibels with the keyframe's easing. Since 0% is −∞ dB, values below −60 dB count as −60 dB while interpolating, and a straight correction of at most 0.1% brings a 0% end exactly to silence, so a ramp to 0% is continuous and silent at the keyframe. When a clip has volume keyframes, every volume input (ruler, typed value, Reset) writes into the keyframe at the playhead, adding one if needed, as for the visual properties.

### 2026-12-09 — Channels and downmix
Every source becomes 48 kHz stereo float. Mono goes to both sides at full level. 3 to 8 channels use the ITU-R BS.775 / ATSC A/52 downmix in Android's channel order: front left and right as they are, centre and surrounds at −3 dB (0.7071) to their side(s), back centre at 0.5, LFE left out, no normalisation (the clipper catches the rare over). Per-clip Channels: Stereo (default), Mono mix ((L+R)/2 to both), Left only and Right only (that side copied to both).

### 2026-12-09 — Mute, solo and the main track's sound
When any audio track is soloed, only soloed tracks are heard; a muted track is never heard, soloed or not. A video's sound is its linked audio clip; muting the main (bottom) video track with the speaker at its start, or "Mute clip audio" in its menu, mutes the sound of every clip on it (`Track.muted` on the video track), like CapCut. Solo is offered on audio tracks only.

### 2026-12-09 — Extract audio
On a video clip, Extract audio copies its sound to a new audio clip at the same frames on the top audio track if it is free there (otherwise on a new audio track at the top of the audio tracks), keeping the sound's volume, fades, keyframes and channels. It is a separate clip, not linked to the video. The video's own sound is set to 0% (its volume keyframes removed), so the owner can bring it back from Volume. Audio > Extract picks a video with the system photo picker and adds only its sound at the playhead. Nothing new is written to disk: the extracted clip reads the same video file.

### 2026-12-09 — Voiceover recording (AUD-07)
The microphone is read with AudioRecord (48 kHz mono 16-bit), in a foreground service of type `microphone` with a Stop button in its notification. Takes are written as WAV, lossless and cheap to write live, to `projects/<id>/recordings/`; the header is updated and the file synced about once a second, so a crash loses at most a second, and leftover files are repaired and added to the media library the next time the project opens. If storage fills, the microphone is taken by another app or silenced, recording stops and everything recorded so far is kept, with a message. Input delay: the first AudioRecord timestamp (`TIMEBASE_MONOTONIC`) gives the time the first sample was captured; the playback clock maps that time to a timeline position, and the clip is placed so the first sample sits there, cut to whole frames. Without timestamps the take is placed at the playhead where recording started, uncompensated, and that is logged. The video plays muted while recording, with a Hear video switch for earphones.

### 2026-12-09 — Recordings are part of .vedit files (owner, M4 Part A)
The locked rule says a `.vedit` file holds the manifest and thumbnails, never media. The owner's Part A brief asks that recordings be part of .vedit backups, so recordings made by the app (and only those; imported media stays out) are stored inside the project folder and written into `.vedit` files under `recordings/`. On import, open and duplicate their links are rewritten to the new project folder. Owner request, 2026-12-09.

### 2026-12-09 — Version code 13
0.4.0-m4a, same key. Manifest schema v8 (`Migrations.v7ToV8`, fixture): old projects open with 100% volume, no fades, no solo and Stereo.

### 2026-12-09 — CI memory limits and watchdog
The CI runner has 7.9 GB. With the M4 Part A tests the Gradle daemon, a Kotlin daemon at the Gradle heap size and the Robolectric editor tests together ran it out of memory, and GitHub then kills the runner without a log. The Kotlin daemon is capped at 2 GB (`kotlin.daemon.jvmargs`), CI builds with `--max-workers=2`, and the editor tests start a fresh JVM every 4 classes (Robolectric's native graphics memory builds up). The unit-test step runs a watchdog: below 1.5 GB free it prints the largest processes and the test JVMs' main threads; below 500 MB (or 3 GB of disk) it stops the largest test JVM, never Gradle or Kotlin; after 30 minutes it dumps every JVM and stops the build, so a hang names its test instead of timing out silently. The editor tests log each test's start.

### 2026-12-09 — One effect chain per clip, its order, and the master stage (M4 Part B)
Every clip's effects run inside the shared mixer (`MixEngine`, used by preview and export), in this order: Channels → Pitch → Equalizer → Even out → Voice effect (tone: filters, drive, ring, tremolo, vibrato, noise) → Volume, fades and keyframes → Voice effect (its echo and reverb) → Echo → Reverb. Volume comes before the echo and reverb, not last, so a fade out at the end of a clip leaves its tail ringing as a real room would instead of cutting it. After all clips: ducking (AUD-11), the master gain (export Loudness), then the master limiter (AUD-09): always on, ceiling −1 dBFS, 5 ms look-ahead (240 frames, sliding minimum smoothed by a moving average, 80 ms release). It replaces Part A's clean clipping. The mixer renders 240 frames ahead so the delay of the look-ahead keeps the sound in sync. No new library: every effect is our own code. The reverb follows the published layout of Jezar's Freeverb (public domain: 8 combs and 4 allpasses per channel, delays scaled to 48 kHz).

### 2026-12-09 — Effect parameters
Equalizer: low shelf 180 Hz, peak 1 kHz (Q 0.7), high shelf 3.5 kHz, each −12…+12 dB (RBJ biquads); +6 dB Bass gives +5.9 dB at 60 Hz. Presets (Bass/Middle/Treble): Flat 0/0/0, Bass boost +6/0/0, Clear voice −4/+3/+2, Podcast −2/+2/+3, Treble boost 0/0/+6 (`EqPreset`). Even out: RMS compressor, 20 ms detection, ratio 1 + 4 × amount above −45 dBFS with a 6 dB knee, make-up gain that keeps −18 dBFS RMS where it was, so two passages G dB apart come out G / (1 + 4a) dB apart (24 dB → 8 dB at 50%, 4.8 dB at 100%). Echo: delay 50–1000 ms, feedback and wet from Amount, a darker repeat each time. Reverb: Room, Hall, Church set feedback, damping and pre-delay; Amount is the wet level. Tails ring out for up to 6 s after a clip ends (to −60 dB), in preview and export alike.

### 2026-12-09 — Pitch shift without changing speed
Pitch (−12…+12 semitones) uses two crossfaded read heads in a 64 ms window (the "rotating tape head" method), whose positions depend only on the frame number within the clip. Speed's keep-pitch time-stretch (WSOLA) was not reused: where it splices depends on everything since it started, so playback started in the middle of a clip would not match the export there. The shifter reads 32 ms ahead so the shifted sound stays in sync with the picture. Measured: +12 turns 440 Hz into 877.5 Hz (−0.3%), length unchanged.

### 2026-12-09 — Seeking with effects: pre-roll
Effects with memory (filters, compressor, echo, reverb, ducking) would sound different if playback started cold in the middle of a clip. When playback starts anywhere but right after the last block, the mixer restarts and runs the program from 0.5 s earlier (2 s when any clip ducks, to settle the ducking envelope), and each clip's chain starts as far before the start as its memory needs (filters 0.1 s, plus 2 s with Even out, 64 ms with Pitch, and the length of its echo or reverb tail). The voice-effect oscillators and noise are functions of the frame number within the clip. Test: playback started at three points matches the export there with the difference 51–146 dB below the signal.

### 2026-12-09 — Ducking
A clip with Ducking on (new voiceover takes; everything else starts off) lowers every other sound while its own level, after its volume, is above −45 dBFS (mean square over 15 ms), held 600 ms so the music doesn't pump between words; it comes back in pauses longer than about a second (hold plus release). The envelope moves in dB: 40 ms down, 200 ms up. The deepest active ducking clip sets the amount (−3…−24 dB, default −12). A muted or un-soloed ducking clip isn't heard and ducks nothing; ducking clips are never ducked themselves.

### 2026-12-09 — Loudness: Normalize and export Loudness
Loudness is measured with ITU-R BS.1770-4 (K-weighting, 400 ms blocks, −70 LUFS absolute and −10 LU relative gates). Normalize measures the selected clip alone (its track unmuted, solo ignored, its effects on) and multiplies its volume and volume keyframes to reach −14 LUFS, capped at 1000%, as one undoable volume change. Export Loudness (Off, Social media −14 LUFS, Broadcast −23 LUFS) measures the whole mix first (shown as "Measuring loudness…"), then applies one gain (at most ±30 dB) and the limiter. The measured value is kept in the manifest (`master.measuredLufs`), so the preview plays with the same gain afterwards; until the first export with Loudness on, the preview plays without it. After later edits the preview uses the last measurement until the next export measures again.

### 2026-12-09 — Voice effect recipes
Each of the 12 presets is a recipe of our own of pitch, filters, drive, ring modulation, tremolo, vibrato, noise, echo and reverb (`VoicePresets` in `VoiceTone.kt`); Strength (0–100%) blends it in and scales its pitch and space. Chipmunk +8 semitones and brighter; Deep Voice −5 and warmer; Monster −10 with drive, a 35 Hz ring and a small room; Robot a 90 Hz ring and a 9 ms metallic echo; Telephone 400 Hz–3 kHz with drive; Megaphone 600 Hz–2.6 kHz, hard drive and a slap; Old Radio band-limited with hiss and slow flutter; Underwater 550 Hz low pass, vibrato and a small room; Echo 280 ms repeats; Small Room, Hall, Cave reverbs (Cave with an echo). Test: every preset differs from the dry sound and from every other by at least 9 dB of spectral difference (threshold 3 dB).

### 2026-12-09 — Manifest schema v9
Clips gain `effects` (equalizer, pitch, reverb, echo, Even out, ducking, voice preset and strength) and the project gains `master` (export loudness and its last measurement). `Migrations.v8ToV9` adds neither, so old projects open with no effects and Loudness Off. The one change to their sound is the master limiter: a mix that stays below −1 dBFS passes through unchanged; louder peaks, which Part A clipped at 0 dBFS, are now brought smoothly under −1 dBFS.

### 2026-12-09 — Typing dialogs: the description sits above the field (cause of the Part A memory runaway)
Every tap-to-type dialog uses `TextInputDialog`. It used to put its description ("Percent, 0 to 1000", "Degrees, any number (720 is two turns)" and so on) in the outlined field's floating label. Material's outlined field measures that label and stores its size in state to cut the outline around it; when the label is too long for one line, the stored size never settles, so the field measured itself again on every frame for as long as the dialog was open. A CI diagnostic showed it directly: the dialog's window laid out every 15 ms with nothing changing, each pass writing the label size again (`CommonDecorationBox` → `OutlinedTextFieldMeasurePolicy`). Under Robolectric every window layout allocates a new native surface, which is the memory that ran away. Shortening the Volume label in Part A made that one label fit, which is why it only seemed to help; Transform › Advanced's longer descriptions could still trigger it. The description is now plain text above the field (wrapping freely, also the field's content description), and the field has no floating label. `TypingDialogsTest` opens each typing dialog repeatedly and fails if its window lays out more than 8 times in a second. On a phone the same loop would have kept the screen re-measuring while a dialog was open.

### 2026-12-09 — Version code 14
0.4.0-m4b, same key. Manifest schema v9.

### 2026-12-09 — Video effect framework (M5 Part A, FX-01)
Effects are split in two halves that meet in `Compositor.renderFrame`. `:core:model` holds the registry (`EffectRegistry`: 52 `EffectDef`s with typed settings — number, angle, colour, choice, point — and a pure `drive` that turns the settings at a moment, the clip's seed and the timeline time into up to 16 shader numbers, a noise step and the brightness change used by the flash limit). `:engine:render` holds the GLSL (`EffectPasses`: one or more full-frame passes per effect, keyed by the effect id, written once over a shared header `EffectGlsl` with sampling, hashing, colour and blur helpers) and `EffectRenderer`, which runs the passes ping-pong through buffers from a reused `FramebufferPool`, then draws particles (`ParticleDrawer`, from the pure `Particles.fill`). Keeping the maths pure in the model makes the flash limit, determinism and keyframes unit-testable on the JVM. Part D's `EffectProgram` is a per-quad program for text pieces and did not fit full-frame multi-pass work, so it stays with text; the new full-frame passes, the separable 25-tap blur and `LayerProgram`/`RenderTexture`/`CanvasBuffers` are the shared blocks transitions (Part B) and TXT-13 will build on.

### 2026-12-09 — Apply to and revealing layers
All layers below: the canvas is composited up to the Effects track's position, the effect changes it in place (ping-pong canvas buffers), then the layers above are drawn. Main track only and One layer: that clip is drawn alone into a pool buffer with neutral opacity and blend, its effects run there in track order, then it is composited with its own opacity and blend. Several effect clips at one time stack in track order, lowest track first. Effects that move the picture (Motion, Distort) would otherwise leave the edges black: on the whole canvas the picture is mirrored at its edges; on a single layer the edges become transparent, and the layers under a moved layer are drawn even when that layer would normally hide them (`revealing` in `FramePlanner` and `DrawOrder`).

### 2026-12-09 — Effect memory budget
The framebuffer pool may hold at most 1/16 of physical RAM (`ActivityManager.MemoryInfo.totalMem`, never extended RAM), clamped to 192–768 MB, and no buffer larger than `GL_MAX_TEXTURE_SIZE`/`GL_MAX_RENDERBUFFER_SIZE`. Buffers are reused between passes and frames; one beyond the budget is refused with a readable message, which the preview shows and the export reports as its failure, never a crash or a silent skip. On a 12 GB phone that is 768 MB, enough for about 23 4K buffers; a 4K frame with three stacked effects needs a handful.

### 2026-12-09 — Effect tiles and the sample scene
Effect tiles use the text animation tile renderer (`AnimTilePreviews`: one GL thread, LRU cache, tiles drawn only while on screen) with `EffectTileScene`, a built-in scene drawn by a shader (sky gradient, sun, hills, coloured shapes and a soft figure, all moving), so no image file is shipped. Editor tiles are 180×120 and Studio tiles 360×240, 2.4 s loops at 15 fps, drawn by the same `EffectRenderer` as the preview and export.

### 2026-12-09 — Manifest schema v10
Clips gain `videoEffect` (effect id, values, Apply to target and layer, seed, time offset, disabled) and tracks can be of kind `EFFECT`. `Migrations.v9ToV10` adds nothing, so old projects open unchanged. An effect id this version doesn't know loads as a disabled clip that keeps its id and values and draws nothing, with a log entry. Split gives the right part a time offset so random and moving effects carry on instead of restarting; Replace keeps the settings both effects share (same id and kind).

### 2026-12-09 — Effects Studio hand-over and Try on my video
"Add to project" puts the effect id in `EffectRequests` (memory only) and opens the editor without a project id, which resumes the last opened project; the editor takes the request and adds the effect at the playhead. The editor's view model is destroyed when the owner leaves the editor, so it notes its playhead in `EffectRequests` when it closes and a freshly opened editor goes back there first. "Try on my video" probes the picked file, builds an in-memory timeline (the file and one effect clip over it, on a 720p canvas of its shape) and draws it with the editor's `PreviewRenderer`; nothing is imported and no persistable permission is taken. It shows only the picture.

### 2026-12-09 — Preview speed
Settings › Show preview speed shows the frames drawn in the last second of playback (from the preview's keep-up meter) as a Compose label over the preview, read twice a second. Being outside the GL picture, it can never reach an export.

### 2026-12-09 — Version code 15
0.5.0-m5a, same key. Manifest schema v10.

### 2026-12-11 — Effect export parity is measured in YUV 4:2:0
CI run 48355782765 failed `EffectsRenderTest` on RGB Split: 27.25 dB RGB PSNR between the export and `renderFrame`, every effect before it at 37–43 dB. RGB Split puts red and blue fringes one pixel wide on the test frame's fine lines, and an H.264 export stores colour at half size (4:2:0), so that detail is lost in every export, whatever the renderer does. Reproduced off-device with the same test frame at 720p through libx264 at 8 Mb/s: plain frame 38.1 dB RGB, RGB Split 30.9 dB RGB (30.9 dB from the 4:2:0 round trip alone, no encoder), but 46.4 and 45.3 dB in YUV 4:2:0. The parity check now uses `ParityHarness.psnrYuv420` (BT.709 luma full size, Cb and Cr averaged over 2×2, both pictures, threshold still 30 dB) and logs RGB PSNR beside it. It still catches a real mismatch: in the same simulation a split 1 px off scores 34.3 dB, 3 px off 27.9 dB, no effect 24.5 dB. The other parity tests (keyframes, text) keep RGB PSNR.

### 2026-12-11 — Transitions keep the timeline's length (owner decision)
Asked in the project thread, the owner chose "Keep length, hold frames if needed" over CapCut's overlap (2026-12-11). A transition is centred on the cut between two touching clips of a video track; no clip moves, so every other track stays in sync and removing a transition gives back exactly the cut. For its length both clips show: the outgoing clip runs past its end and the incoming one starts before its start, using footage past their edges in the source file. Where a file has none, that clip's edge frame holds for its half (photos and freeze frames never need to); the Transitions panel names the clip and the time, so the substitution is never silent. A transition is 0.1–5 s and uses at most half of each clip, so the transitions at a clip's two ends never overlap.

### 2026-12-11 — Transitions are stored on the track by clip ids, and pruned on every edit
`Track.transitions` (schema v11) holds each transition with the ids of its two clips. Every edit goes through `ProjectSession.edit`, which runs `Transitions.prune`: a transition whose clips no longer touch (split, moved, trimmed apart, deleted, moved to another track) is dropped, and one longer than its clips now allow is shortened. Storing ids on the track instead of a field on the clip means a split's copy can never carry a transition to the wrong cut. A transition kind this version doesn't know stays in the file and is drawn as a plain cut.

### 2026-12-11 — How transitions are drawn
Inside `Compositor.renderFrame`: both clips are planned as layers of their track (outgoing first, marked with a `TransitionSide`), each drawn alone with its own look into a transparent buffer from the effect pool, mixed by one shader (`TransitionGlsl`, a branch per kind) at the eased progress, changed by the track's own effects (Main track only, One layer), and composited normally. Blend modes of the two clips are not used while the transition plays. A track in a transition never hides the layers below it, since a fade or a slide can show them. Every random pattern (Dissolve, Glitch) depends only on the clip ids and the progress, and Dissolve's specks are 1/360 of the canvas height at any size, so preview and export match. Without the memory for the three buffers the cut is drawn plainly and the reason is reported.

### 2026-12-11 — Sound crossfade
With Crossfade sound on, the sound linked to the outgoing clip (its audio clip that ends at the cut) runs on past the cut and the incoming clip's linked sound starts before it, each only as far as its file has sound, with equal-power curves (cos and sin) that reach silence exactly at each sound's edge, so nothing clicks and the loudness stays even where both have sound. It is applied in the one mixer, on a copy of the timeline the mixer plays (`TransitionAudio`; the curve is a runtime-only `Clip.crossfade`, never saved), so preview and export sound the same. The transition's crossfade replaces the clip's own fade at that edge.

### 2026-12-11 — Effect and transition presets
Saved in app storage as `fx-presets.json` (outside every project, offered in all of them), written atomically like the text presets; a damaged file is set aside as `.bad`. An effect preset keeps the effect id and its settings at the playhead (no keyframes); a transition preset keeps kind, length, easing, settings and sound choice, without its clips. Names are "<effect or transition name> N". Using an effect preset is one edit (`PresetEdits.applyEffect`), as a tile tap plus Adjust would be. "Custom transitions" (FX-11's note) are these saved transitions: their own length, easing and settings, not a transition editor.

### 2026-12-11 — Version code 16
0.5.0-m5b, same key. Manifest schema v11.

**2026-12-11 — Split-clip transitions deferred (owner); superseded the same day, see below.** With the keep-length design, a transition on a cut inside one continuous video shows the same frame on both sides, so Crossfade, Dissolve, Wipe, Clock Wipe, Circle, Slide and Push can't be seen there (found on the phone with 0.5.0-m5b). The proposed fix (each side uses its own frames on such a cut, length kept) was offered; the owner chose to deal with more important work first. Recorded as a known limit on FX-09 and FX-10; not to be built without asking.

### 2026-12-11 — Split clips: each side plays its own frames at half speed
The owner asked for transitions to show on a split. On a cut inside one continuous piece of footage (same media, both moving at the same speed, the second starting within 1 ms of where the first's source ends), each side maps the transition span onto its own half: the outgoing clip plays from the span's start to its last frame, the incoming one from its first frame, both at half speed. This keeps the timeline length (the locked keep-length decision), has no jump at either end, and keeps the two pictures half the length apart. The shared mixer leaves the sound alone there (crossfading identical, correlated sound would rise by up to 3 dB). Other cuts are unchanged.

### 2026-12-11 — Preview holds one side of a heavy transition
Two 4K 60 fps decodes exceed the GT 50 Pro's measured budget (one 3840×2160@60 point across its decoders). During preview playback only, when a frame with a transition is over budget, one side holds a still: before the cut the incoming clip's first frame, from the cut the outgoing clip's last frame, so a single decoder advances and none seeks; the incoming decoder is opened on that frame. A badge says the preview is simplified; paused frames and exports draw both sides in full. Proxies (PRV-08, Milestone 6) remain the general answer.

### 2026-12-11 — Version code 17
0.5.1-m5b, same key. No schema change.

### 2026-12-11 — Colour as effect clips
Adjust (the grade) and Chroma key are effect clips on Effects tracks (`ColorDefs`), not a new per-clip property. They reuse what Part A built and the owner checked: Apply to (All layers below / Main track only / One layer), keyframes of every setting (KF-05), split carrying settings on, presets, undo, and the one draw path in `Compositor.renderFrame`. CapCut has both an adjustment layer and per-clip Adjust; here the toolbar's Filters and Adjust add the adjustment layer, and a clip's Filters, Adjust and Chroma key add a colour clip spanning that clip on its layer only, reopening it rather than adding a second one. The trade-off, as with a clip's Effects button in Part A: moving the clip later does not move its colour clip. Colour tools are not in the effects library (52 effects stay 52) and have their own shaders (`ColorRenderer`).

### 2026-12-11 — Grade order and the CPU reference
The grade runs on unpremultiplied, gamma-encoded BT.709 colour in this fixed order: exposure and white balance in linear light (sRGB curve), brightness (a power curve that keeps black and white), contrast around middle grey, highlights and shadows (luma masks), whites and blacks (levels), saturation (around BT.709 luma), HSL by hue range (eight bands, each hue shared linearly by its two neighbours; lightness scaled by saturation so greys never change), lift/gamma/gain wheels, curves, LUT. `ColorMath` in `:core:model` is the reference; the GLSL follows it line by line and skips the same steps when their settings are at rest, so a clip at rest draws its input unchanged. `ColorRenderTest` compares GPU and CPU on 24 patches (within 4/255).

### 2026-12-11 — Curves with five points
Each curve has five points: the two ends move up and down, the three middle points move freely between their neighbours. Every point is a number setting, so curves are keyframed like any setting. The curve through them is monotone cubic (Fritsch–Carlson), so it never overshoots. A curve editor with any number of points would need a list in the manifest that keyframes can't blend; five points cover the usual S-curves, fades and channel tints.

### 2026-12-11 — LUT library
An imported `.cube` file is read once through the Storage Access Framework (no permission kept, the original never changed), fully checked (`CubeLut.parse`: 3D only, sizes 2–65, every value present and finite, domain respected) and copied atomically into `files/luts/<id>.cube`, id = the first 16 hex digits of its SHA-256, so importing the same file twice gives one entry. Clips refer to the LUT by id (`VideoEffect.lutId`, schema v12). LUTs are kept outside projects and `.vedit` archives (archives hold the manifest and thumbnails only, CLAUDE.md); a missing LUT is reported on the frame with the reason, never skipped silently, and the export refuses such a frame like any other drawing problem. On the GPU a LUT is a half-float RGBA 3D texture (alpha unused), sampled trilinearly with half-texel scaling; four channels are what GPUs store anyway. (RGB16F was used first; it was suspected in a CI failure but the cause turned out to be the HSL shader, see below, so RGBA is a precaution, not a proven fix. The LUT alone matches ColorMath within 0.50/255, run 48840133397.)

### 2026-12-11 — Built-in filters
Filters are looks made from the grade's own settings (no bundled files), stored by their place in `ColorPresets.BUILT_IN` (append only). A filter is added on top of the clip's sliders, scaled by its strength, then kept in range, so the sliders still work under a filter and the strength can be keyframed. Saved looks ("Mine") use the FX-11 preset file with the LUT id added (`EffectPreset.lutId`, lenient JSON, so older files load).

### 2026-12-11 — Before/after is preview only
Holding the compare button sets a flag that makes the preview draw the timeline without its Adjust clips (`ColorEdits.withoutGrading` in `PlaybackInputs.render`). The export reads the manifest's timeline directly, so it can't be affected. Chroma keys and effects stay in the before view.

### 2026-12-11 — Chroma key without a picker from the preview
The key colour is chosen from swatches (pure, studio green and blue first, then the effect colours). CapCut's picker that samples the preview needs a read-back of the decoded frame under the finger; it is not built in Part C (see FEATURES.md VID-11 notes).

### 2026-12-11 — Version code 18
0.5.2-m5c, same key. Manifest schema v12. Part C was started as 0.5.0-m5c (code 17); the transition follow-ups took 0.5.1-m5b with code 17 on `main` first, so Part C moved up to keep both numbers rising.

### 2026-12-11 — HSL bands without a loop over a constant array
The first grade shader picked each pixel's two hue bands with a loop over a `const float[9]` array of band centres. On the CI emulator's GPU every colour with an HSL setting came out with its hue turned by tens to over a hundred degrees, while ColorMath was right (run 48840133397: LUT alone within 0.50/255, the grade without LUT up to 229/255 off; only hues sitting on band centres matched). The shader now chooses the band with a fixed if-chain and reads the setting arrays with constant indices only. Driver-safe GLSL for colour maths: no dynamic indexing into constant arrays.

### 2026-12-11 — Milestone 6 in two parts
Milestone 6 is built as Part A (preview performance: proxies PRV-08, adaptive resolution PRV-07, rendering status PRV-10, heat DEV-06, low-memory test QA-04, 500-clip test TL-26, preview settings SET-05) and Part B (export: HEVC, hardware limits, history, range and audio-only export, queue, copy-into-project, A/V drift, multi-track parity, large-file test, benchmark). Each part is its own PR, merged on fully green CI under the owner's standing authorization of 2026-12-12. Part A first, because the owner's 4K 60 fps transitions showed "Preview can't keep up".

### 2026-12-11 — Proxies keep every frame and its timestamp
A proxy (PRV-08) is the original's video only, decoded frame by frame, drawn smaller with the preview's own video programs and encoded as H.264 with the same presentation times and the same coded orientation, a sync frame every 0.5 s. So the preview maps clip time and rotation exactly as for the original (it keeps using the original's metadata), seeks fast, and never needs a second time model. HDR originals are tone-mapped into an SDR proxy by the same shader the preview uses, so the preview looks the same; the "HDR shown as SDR" badge still shows. Sound always comes from the original. Export never reads proxies: `RenderProject.proxies` is only set by the editor's preview.

### 2026-12-11 — Where proxies live and when they are made
Proxies live in `no_backup/proxies`, named from the media fingerprint and the proxy size, so one file serves every project that uses the same video and a relinked file with other contents never uses a stale proxy. They are written as `.part` and renamed when complete. Automatic mode makes one for each video on the timeline that is larger than the proxy size and takes more than a quarter of the decoders' measured budget (so four such videos, or a transition between two, play together); it waits for the measured budget, never the fallback guess. "Only when I ask" uses Project menu › Make proxies; "Off" never makes or uses them. They are made one at a time in a mediaProcessing foreground service with Cancel, wait while an export runs, pause when the phone is hot, refuse to start without free space (DEV-03), and a proxy that fails to decode is skipped and the original decoded instead (logged; the original is the truth, so this is not a substitution of results).

### 2026-12-11 — Adaptive preview resolution changes the canvas, not the frame
PRV-07 composes the preview's canvas at 100/75/50/35% of the preview area's size and stretches it onto the screen (linear filter). Auto lowers one step per second only while playback drops frames and composing (not waiting for decoders) takes more than 60% of a frame; it climbs back after 4 s without drops; paused frames are always full size. Decoding-bound playback is helped by proxies, not by a smaller canvas. Export never sets the scale.

### 2026-12-11 — Heat levels
DEV-06 maps PowerManager's status and 10-second headroom forecast to Normal, Warm (MODERATE or forecast ≥ 0.95), Hot (SEVERE) and Critical (CRITICAL and above). Warm caps the preview at 75% during playback and makes export and proxy jobs rest 25% of each frame's working time; Hot caps the preview at 50%, and export and proxy jobs pause until MODERATE (the existing gate); Critical also stops playback. The owner sees a badge on the preview and a message when the level changes; the export sheet and notification say when an export runs slower.

### 2026-12-11 — Pure performance rules in :core:model
`Proxies`, `ProxyQuality`, `ProxyMode`, `PreviewResolution`, `Heat`, `ThermalPolicy` and `CodecPreference` are pure Kotlin in `:core:model` (packages `proxy`, `perf`), because Settings (`:core:data`), the engines and the app all need them and only `:core:model` is shared by all. They hold no Android code.

### 2026-12-11 — Hardware acceleration switch
SET-05's "Hardware acceleration" (on by default) is read by every video decoder and encoder choice through `CodecPreference`. Off uses software codecs only; when none supports a file or an export size, the reason names the setting. It is never quietly handed to hardware.

### 2026-12-11 — Version code 19
0.6.0-m6a, same key.

### 2026-12-11 — HEVC bitrates (EXP-08)
HEVC exports use 0.6 of every H.264 bitrate (the quality tables and Auto), the usual rule of thumb that HEVC needs 50–60% of H.264's bitrate for the same picture; 0.6 is the cautious end. Auto first converts HEVC, VP9 or AV1 sources to their H.264 equivalent (÷ 0.6), so an HEVC source exported as HEVC keeps about its own bitrate. HEVC is offered only where `MediaCodecList` reports an encoder for the size and rate; otherwise the chip is disabled with the encoder's reason.

### 2026-12-11 — Ranges, sound alone, queue and history (EXP-11..EXP-14)
A range export (in to out, or the span of the selected clips) shifts the whole export: output frame 0 shows the range's first timeline frame and the mixer starts at that sample, so picture and sound stay on the same clock as a whole-timeline export. Sound-only exports use the same mixer, effects and loudness pass; M4A is MediaMuxer with only an AAC track, WAV is the recorder's `WavWriter` (16-bit, the AAC path's one-LSB triangular dither). Queued exports run one after another in the one export service, so the screen-off behaviour and the cancel rules are unchanged. The history is a small JSON file (`export-history.json`, 100 entries, atomic write), not Room: it is a log of files outside the project, and losing it loses nothing of a project.

### 2026-12-11 — Copy media into project (MED-16)
Copies go to `projects/<id>/media/`, are named by media id, and replace the item's URI only after a synced, size-checked rename, so a crash leaves either the original link or a complete copy. The manifest schema is unchanged: a copy is recognised by its `file://…/projects/<id>/media/` URI. Duplicates copy the folder; `.vedit` files still never carry media (CLAUDE.md). Copying runs in the editor with progress and Stop rather than in a foreground service: it reads local files at storage speed, and a stopped copy only leaves files uncopied. If long copies prove a problem on the phone, it moves into a service.

### 2026-12-11 — Version code 20
0.6.1-m6b, same key.

### 2026-12-11 — Milestone 7 in three parts
Part A (0.7.0-m7a): the AI engine, model manager, AI Studio and AI settings (AI-01, AI-02, AI-09 for speech, UI-08, SET-07). Part B: speech tools in the editor (AI-03 captions, AI-04 silence, AI-08 text to speech, AI-10 noise reduction). Part C: picture tools on MediaPipe (AI-05, AI-06, AI-07, AI-09 GPU). Each part is its own PR, merged on fully green CI.

### 2026-12-11 — AI engine process
Every model is loaded and run in a separate process (`:ai`, `AiService`, a mediaProcessing foreground service), never in the editor's. sherpa-onnx ends its process (`_Exit`) on some model mismatches (635 call sites in 2.0.4), and a large model can run a process out of memory; in the editor's process either would lose unsaved edits. The app talks to it over a Messenger with JSON jobs (`AiJob`, `AiEvent`); if the engine's process dies, every open job fails with that reason, and the first load of a model leaves a "didn't finish" note in its manifest, replaced once the load succeeds. Only the engine writes the models folder; `VeditApplication` does nothing but logging in that process. Native libraries are stored compressed in the APK, like the dex files, and the APK carries arm64-v8a only (the phone's ABI).

### 2026-12-11 — sherpa-onnx 2.0.4 from its GitHub release
sherpa-onnx publishes its Android library only as a release file, so `settings.gradle.kts` maps the group `com.k2fsa.sherpa.onnx` (and only it) to an Ivy layout over its GitHub releases, and `:ai:speech` checks the AAR's SHA-256 before every build. Version 2.0.4 no longer reads espeak-ng data (its configs mark `dataDir` as ignored), so that folder is left out of imports.

### 2026-12-11 — How models are recognised and stored
An import is unpacked into `files/models/.staging-<id>` with each file hashed on the way; `ModelDetector` decides the task and family from file names and the archive's name (sherpa-onnx archives are named after the model), and keeps only the files the family needs (test recordings, notes and the other precision are dropped). The kept files move into `.incoming-<id>` with `model.json`, which is renamed into place in one step; failures and Cancel delete everything. Every import is then test-loaded; a model that won't load is not kept. A model's checksum is SHA-256 over its files' hashes; RAM is estimated as 1.5× the weight files plus 32 MB until the first load measures the process's growth (PSS). A model counts as large from 48 MB; one large and one small model may be loaded together. A load is refused when the model needs more than half the physical RAM or would leave less than 512 MB free. Streaming (live) recognizers are refused: captions need offline models.

### 2026-12-11 — Speech models run on the CPU
sherpa-onnx's NNAPI and XNNPACK providers fall back to the CPU without telling the caller, so offering them would be a silent substitution. Speech models run on the CPU with 2, 4 or 6 threads (Settings › AI, default 4). MediaPipe's GPU delegate fails loudly, so AI-09's accelerator choice comes with the picture models in Part C.

### 2026-12-11 — Version code 21
0.7.0-m7a, same key.

### 2026-12-12 — Milestone 7 Part B: how the speech tools work

The editor's speech tools run as jobs in the AI engine's process, like imports. Sound is decoded by the mixer's own reader (48 kHz stereo float) and brought to 16 kHz mono with a 64-tap windowed-sinc low-pass before every third sample is kept (`SpeechAudio`); the models never see a whole file at once. Auto captions need a voice activity model as well as a speech-to-text model: the VAD splits long recordings into stretches of at most 20 s, which every offline recogniser handles, and gives the caption lines their pauses; without one the tool says so instead of guessing. Word times from the recogniser are stored on the caption clip (`Clip.wordTimes`, schema 13, migration v12→v13 adds null) and used by the existing word-timed caption animations through `MeasuredWordTiming`, which falls back to the letter-share estimate when the words were edited; splitting, retiming or head-trimming a caption drops its word times. Noise reduction writes a new WAV and mutes the original clip rather than replacing its media, so a video's linked sound keeps pointing at the video and the owner can bring the original back. Long recordings are cleaned in 10 s pieces with a 0.25 s cross-faded overlap, so piece borders don't click. Read aloud uses speaker 0 of the model at normal speed; the result lands like a voiceover (with its ducking). Pause cutting is always a suggestion first: nothing changes until the owner taps Cut.

### 2026-12-12 — Version code 22

Milestone 7 Part B ships as 0.7.1-m7b, versionCode 22, signed with the same debug keystore, so it installs over 0.7.0-m7a and keeps projects and imported models. Projects saved by it use manifest schema 13; 0.7.0-m7a refuses them with its "newer version" message.

### 2026-12-12 — Milestone 7 Part C: MediaPipe picture models

Picture models use MediaPipe Tasks vision 1.3.0 (the newest on Google Maven when pinned), in the AI engine's process like the speech models, in a new `:ai:vision` module. Owners import the plain `.tflite` files MediaPipe publishes; the kind is read from the file's contents (MediaPipe's embedded metadata: segmenter, object detector, or BlazeFace's face-detection marker), because the files are often renamed; a file without MediaPipe metadata is refused with that reason instead of being guessed at. `.task` bundles are refused with a note. Each model is loaded from a memory-mapped buffer and run once on a small test picture before it counts as loaded. MediaPipe's GPU delegate reports failures, so picture models offer CPU or GPU; the GPU is kept only after a load and a test run there succeed (AI-09). Background removal writes a transparent PNG (subject alpha = segmenter confidence, background label inverted) and swaps it into the clip with the existing Replace edit, so transforms, effects and keyframes stay and the original photo is untouched; preview and export draw it through the same photo path, which already blends premultiplied alpha. Pictures are decoded at most 4096 px on the longer side. MediaPipe brings Google's datatransport telemetry libraries; the app's manifest already removes INTERNET and ACCESS_NETWORK_STATE, so nothing can be sent (DEPENDENCIES.md).

### 2026-12-12 — AI-06 (video subject segmentation) moves to Milestone 8

A pre-rendered video matte needs a new kind of track the compositor decodes in step with the video, for both preview and export, plus a background job that runs the segmenter on every frame and encodes the matte. That is a compositor change of its own, and Milestone 8 (performance, proxies) is where decoder budgets are reworked. The segmenter loading and mask code from AI-05 is shared, so only the matte track and the per-frame job remain. Marked NOT STARTED, milestone 7 → 8, in FEATURES.md; not silently dropped.

### 2026-12-12 — Version code 23

Milestone 7 Part C ships as 0.7.2-m7c, versionCode 23, same debug keystore, installs over 0.7.1-m7b. No manifest schema change (still 13): cut-outs are ordinary photo media items.


### 2026-12-12 — Milestone 8 in parts

Milestone 8 is split into parts, each its own PR merged on fully green CI (build job and emulator job). Part A (0.8.0-m8a): shape masks (VID-12) and video background removal (AI-06). Part B: speed ramps (VID-14) and reverse (VID-15). Part C: scene detection (VID-13), beats to markers (AUD-15), aligning recordings (AUD-16), track groups (TL-07). Part D: stabilization (VID-16), tracking (VID-18), smart reframe (AI-12). Part E: the remaining STRETCH items (AI-11, AI-13..AI-16, VID-17, EXP-15) are built where the locked runtimes allow it, otherwise marked BLOCKED with the reason.

### 2026-12-12 — Shape masks (VID-12)

A mask is part of a clip's look (`ClipVisual.mask`, schema 14) and lives in the clip's own box (the cropped picture as placed, before its rotation), so it follows every move, zoom and turn of the clip, as in CapCut. Shapes: Linear, Mirror, Circle, Rectangle (with rounded corners), each with Invert and a soft edge. The mask is applied inside the layer shaders themselves (a signed distance in pixels of the box, turned into coverage over the feather), not by an extra render pass, so an unmasked layer costs one branch and a masked one no extra buffer: no preview or export slowdown. The same formulas are in `MaskMath` for the tests. Masks apply to video and photo clips; text clips have none. Masks are not animated by keyframes in this part (KF values unchanged); a later part may add that with its own migration.

### 2026-12-12 — AI-06 as packed-alpha video, not a separate matte track

The plan was a matte track decoded beside the video. Instead, the cut-out is one H.264 video whose every frame holds the picture and, beside it, its alpha as grey ("packed alpha": below the picture for landscape frames, to its right for portrait ones, in the stored orientation). The compositor decodes it with one decoder and one shader reads both halves, so the alpha can never be a frame off the picture, a second decoder is never needed (the decoder budget counts the frame's doubled pixels), and preview and export share it. The picture half is copied from the decoder's own YUV (no colour conversion); the alpha is the segmenter's confidence, upright at most 512 px for the model, turned back and scaled bilinearly. The video covers only the clip's part of the source (plus 0.1 s), with times shifted so frame 0 is the first frame shown; the clip then shows it with the same timing (`CutoutEdits`), and its linked sound keeps playing from the original. Sizes are shrunk in eighths only when the phone's H.264 encoder reports it can't take the doubled frame (`isSizeSupported`). Packed videos get no proxies. HDR sources are refused with the reason (the pipeline is 8-bit SDR). MediaMuxer can't store a marker for the packing, so it lives in the media item's metadata (`MediaMetadata.packedAlpha`, schema 14).

### 2026-12-12 — Version code 24

Milestone 8 Part A ships as 0.8.0-m8a, versionCode 24, same debug keystore, installs over 0.7.2-m7c. Projects saved by it use manifest schema 14 (masks, packed alpha); 0.7.2-m7c refuses them with its "newer version" message.

### 2026-12-12 — Speed ramps (VID-14)

A ramp is a list of points (timeline offset from the clip's start in microseconds, speed in whole percent, 25 to 400 like constant speed) with straight lines between them, stored as `Clip.speedCurve` (schema 15); it replaces `speedPercent`, which is then 100. Source time is the integral of the speed, evaluated exactly with integers (BigInteger for the square term) and rounded down for what is shown, up for what is needed, so preview, export, trims, splits and the file-length checks all agree; outside the points the edge speeds hold, which is what transitions use for footage past a clip's edges. Offsets are absolute rather than a fraction of the clip, so a tail trim leaves the rest of the ramp unchanged and a split's first half keeps the ramp whole; the second half starts at the cut with the speed there. Like a constant speed change, applying or editing a ramp keeps the part of the source the clip shows and changes its length (CapCut behaves the same), and the linked sound gets the same ramp. The sound follows the ramp in the existing speed stage: WSOLA frames start at the ramp's integral (keep pitch), or varispeed reads at it; this uses floating point inside the DSP only, never for timeline positions. The six shapes (Montage, Hero, Bullet, Jump cut, Flash in, Flash out) are our own point lists, not copies of another app's curves. The curve is edited with toolbar tools (graph, Point speed slider, Add point at the playhead, Delete point), because tool actions stay in the toolbar row (owner decision 2026-12-08).

### 2026-12-12 — Milestone 8 Part B in two PRs, version code 25

Part B is split: B1 is speed ramps (VID-14), shipped as 0.8.1-m8b, versionCode 25, same debug keystore, installs over 0.8.0-m8a. Projects saved by it use manifest schema 15 (speed ramps); 0.8.0-m8a refuses them with its "newer version" message. B2 is reverse (VID-15).

### 2026-12-12 — Reverse (VID-15) as a pre-rendered copy

The decoder can't play backwards efficiently (H.264 frames depend on earlier ones), so Reverse writes a reversed copy instead of reversing in the renderer: the part of the file the clip shows plus 0.1 s each side (so small trims still fit) is decoded one group of pictures at a time from the end, each group into a scratch file as 8-bit YUV 4:2:0, then encoded from its last frame to its first; the copy's time r shows the original's `until − r`. The sound is decoded to 16-bit PCM in a scratch file and AAC-encoded backwards. The copy is an ordinary media item with `MediaMetadata.reversedFrom` (original id and part; manifest schema 16), so preview and export need no change and stay one render path; the clip's `sourceInUs` becomes `until − (in + need)` and a speed ramp is mirrored. Reverse again swaps back to the original without re-rendering, and a copy that already covers a clip is reused. The job runs in the AI engine's foreground `mediaProcessing` service (`AiJob.ReverseVideo`) although it needs no model: that service already gives long media jobs a separate process, progress, Cancel and partial-file cleanup (CLAUDE.md "Device resources"). A sound the phone can't decode or encode leaves the copy silent with the reason shown; HDR sources are refused (8-bit SDR pipeline).

### 2026-12-12 — Version code 26

Milestone 8 Part B2 (reverse) ships as 0.8.2-m8b2, versionCode 26, same debug keystore, installs over 0.8.1-m8b. Projects saved by it use manifest schema 16 (`reversedFrom`); 0.8.1-m8b refuses them with its "newer version" message.

### 2026-12-12 — Milestone 8 Part C: sound and picture analysis without models

Scene detection (VID-13), beats (AUD-15) and lining up two recordings (AUD-16) use classic signal processing, not AI models, so they work with nothing imported and give the same answer every time. They run as jobs in the AI engine's foreground `mediaProcessing` service like Reverse, because that service already gives long media jobs their own process, progress, Cancel and readable failures. Scenes: a 48-bin colour histogram of a sparse grid of every decoded frame; a cut needs a jump of at least 0.3 and three times the usual change around it, at least 0.5 s after the last, and single-frame flashes are skipped; gradual transitions are not detected. Beats and line-up share one onset envelope (spectral flux of 64 ms windows every 10 ms at 16 kHz); beats use autocorrelation for the tempo (weighted towards 120 a minute) and Ellis's dynamic programming for the beat places; line-up cross-correlates the two envelopes by FFT and needs a clear winner (score at least 0.35 and 1.6 times any lag more than 0.1 s away; raised from 0.2 and 1.25 after the emulator matched two unrelated click recordings at 0.23) before anything moves. Results are applied as ordinary undoable edits (markers, splits, a move), snapped to frames like every other edit.

### 2026-12-12 — Track groups (TL-07)

A track group is a shared `Track.groupId` (schema 17): grouped tracks lock, hide, mute and solo together, each as far as its kind allows (only layers hide, text has no sound, only audio tracks solo). Groups are made from the track header menu (Group with… a track; joining another group brings the whole old group along) and left one track at a time; a group with one track left ends. Groups do not change layer order or move tracks, and collapsing tracks remains TL-06. A group's colour shows on its headers' left edge.

### 2026-12-12 — Version code 27

Milestone 8 Part C ships as 0.8.3-m8c, versionCode 27, same debug keystore, installs over 0.8.2-m8b2. Projects saved by it use manifest schema 17 (`groupId`); 0.8.2-m8b2 refuses them with its "newer version" message.

### 2026-12-12 — Milestone 8 Part D: stabilization and tracking without models

Stabilization (VID-16) and tracking (VID-18) measure motion with classic methods in the engine's media-job service: block matching with a similarity fit (outliers dropped so a moving subject does not count as camera shake) and normalized cross-correlation on a small luma picture. No model is needed and the answer is the same every time. The result is stored, not re-measured: stabilization as a per-source-frame window shift and turn (`Clip.stabilization`, schema 18), applied as crop, rotation and cover zoom in `Clip.shownAt`, the one place the compositor reads a clip's look, so preview and export cannot differ. Tracking and smart reframe (AI-12) write ordinary position keyframes, so the existing keyframe engine draws them and the owner can adjust them by hand. Smart reframe uses the face or object detection model the owner already imports for AI-07 (MediaPipe), no new runtime. Optical-flow interpolation (VID-17) needs a flow model or a dense flow solver that is too slow on the CPU at video size; it stays NOT STARTED for now.

### 2026-12-12 — Version code 28

Milestone 8 Part D ships as 0.8.4-m8d, versionCode 28, same debug keystore, installs over 0.8.3-m8c. Projects saved by it use manifest schema 18 (`stabilization`); 0.8.3-m8c refuses them with its "newer version" message.

### 2026-12-12 — Milestone 8 Part E: what can be built offline with the allowed runtimes

Highlights (AI-13) and Auto enhance (AI-14) are built with classic statistics in the engine's media-job service, like Parts C and D: highlights rank half-second windows by sound level and picture motion within the clip (no model, so it finds lively moments but does not understand content), and auto enhance picks Adjust slider values from sampled pixels (grey-world white balance, exposure, contrast, saturation), checked with the CPU colour reference the shader follows, and stores them as an ordinary Adjust clip the owner can change. Four items are BLOCKED rather than faked or built on an unapproved runtime: voice isolation from music (AI-11; the pinned sherpa-onnx Android library has no source-separation API), subtitle translation and script help (AI-15, AI-16; a language model needs `tasks-genai`, experimental, or LiteRT-LM, a new runtime, plus a gigabyte-size model the owner must choose), optical-flow interpolation (VID-17; no flow model in the allowed runtimes, CPU flow too slow), and MOV export (EXP-15; locked out of scope). Each needs an owner decision to go further.

### 2026-12-12 — Version code 29

Milestone 8 Part E ships as 0.8.5-m8e, versionCode 29, same debug keystore, installs over 0.8.4-m8d. No manifest change (schema 18).

### 2026-12-12 — Milestone 9 in two parts

Milestone 9 (release) is split like Milestone 8, each part its own PR merged on fully green CI (build job and emulator job). Part A (0.9.0-m9a): the accessibility pass (UI-09), made checkable: one audit (`core/ui/A11yAudit.kt`) walks a screen's semantics tree and reports anything tappable without a name TalkBack can read, any tap target under 48 dp (the node's whole layout, so Material's minimum interactive size counts), and any text cut off without an ellipsis. Robolectric tests run it at the phone's size at 100% and 200% font size (the largest Android offers) on every screen that can be built in a unit test: editor (main level, every group, clip tools and the panels they open, text sheet tabs, media and export sheets, menus), projects, settings, device capabilities, Effects Studio and AI Studio. Part B (0.9.1-m9b): documentation (QA-06), licensing review of every dependency (QA-07), the feature completion report (QA-08) and a full test pass. Version 1.0.0 is left for after the owner's phone checks, since VERIFIED can only come from the owner.

### 2026-12-12 — Language setting (SET-08): English only

The owner decided (2026-12-12, "English only") that the app stays in English, so SET-08 (a language choice, SHOULD) is not built; a setting with one choice would be fake UI (hard rule 1). It is marked with a new status, DROPPED (added to CLAUDE.md "Statuses"), for features the owner decided not to have, so it is neither counted as open work nor as BLOCKED.

### 2026-12-12 — Version code 30

Milestone 9 Part A ships as 0.9.0-m9a, versionCode 30, same debug keystore, installs over 0.8.5-m8e. No manifest change (schema 18).

### 2026-12-12 — Version code 31

Milestone 9 Part B ships as 0.9.1-m9b, versionCode 31, same debug keystore, installs over 0.9.0-m9a. No manifest change (schema 18).

### 2026-12-12 — One licence table for the app and CI (QA-07)

The licence review is kept as a table in the app's assets (`feature/settings/src/main/assets/licences/libraries.tsv`), one row per Maven group, rather than only in DEPENDENCIES.md. The Open-source licences screen reads it and CI checks every library in `debugRuntimeClasspath` against it, so a new transitive library can't ship without someone checking its licence. Licence texts come from the SPDX licence list; MIT and BSD rows carry the copyright notice those licences require. No licence plugin (such as OSS Licenses or AboutLibraries) was added: they bring their own dependencies and network-facing metadata, and a 25-row table needs neither.

### 2026-12-12 — Post-Milestone 9 backlog item 1 in two parts, version code 32

The owner's backlog item 1 (many more text animations, plus more effects and transitions) is split like a milestone: Part A is TXT-13, the effect-heavy text animation set (88 presets: 36 In, 28 Out, 24 Loop, original designs), shipped as 0.10.0-b1a, versionCode 32, same debug keystore, installs over 0.9.1-m9b. Part B adds more effects and transitions in its own PR. No manifest change (schema 18): presets are stored by id, and every TXT-07 id and order is kept, the new presets coming after them in each tab.

### 2026-12-12 — TXT-13 effects are per-piece shader settings, not Milestone 5 effects

The effect-heavy text presets need glitch, pixel, colour-split, wave and tint looks on single letters or words while they move. Rather than running the Milestone 5 effect passes (which work on whole layers through framebuffers) per letter, the text effect shader (`EffectShaders`) gained five cheap settings applied while sampling each piece from its atlas cell: wavy rows, glitch slices (a hashed shift per slice that changes with a step number), pixel blocks, an RGB split (red and blue read from either side) and a tint towards a hue. Distances are in atlas texels measured from the cell's corner, so a piece looks the same wherever it sits in the atlas and at every export scale; nothing samples outside its cell. Each is off (a skipped branch) unless a preset sets it, so text without these presets draws exactly as before. The tint applies to the letters only, not their outline, shadow or glow, so the outline stays readable. Several active presets combine by keeping the strongest of each effect.

### 2026-12-13 — Backlog item 1 Part B: a second set of effects and transitions, version code 33

Part B adds 11 effects (FX-12: Duotone, Sketch, Emboss, Letterbox, Double Vision, Posterize, Halftone, Night Vision, Glass Tiles, Thermal, Fog) and 14 transitions (FX-13: Diamond, Barn Doors, Blinds, Checkerboard, Shutter, Light Fade, Flash, Elastic Slide, Split, Squeeze, Pixelate, Ripple, Zoom Blur, Swirl), all original designs, in the existing frameworks: effects as `EffectDef`s with shader passes, transitions as new kinds of the one transition shader. They follow the first set in each group or tab, so the owner's original order is kept; ids and shader numbers of existing ones are unchanged, so no manifest change (schema 18). Grain-like patterns (Night Vision) are laid out in canvas heights, not pixels, so the preview's lower scale and the export draw the same grain. Shipped as 0.10.1-b1b, versionCode 33, same debug keystore. The transition shader picks its kind with one flat `if` per kind, each returning, instead of an else-if chain: with 30 kinds the chain is 30 levels deep, which exhausted the emulator GLSL compiler's parser ("memory exhausted"), and a phone's driver could have the same limit. The kind is a uniform, so every pixel takes the same branch either way.

### 2026-12-13 — Backlog item 2 Part A: keyframe engine and overshoot inside the existing keyframes, schema 19, version code 35

The project instructions ask for an Alight Motion-style engine (cubic-bezier solver, property tracks, layer animator) that extends the KF-* keyframes rather than running beside them. So there is one curve class: `animation.CubicBezier` is the solver, and `keyframe.BezierCurve` is now a type alias for it, so every stored curve, the split maths (`part`) and the editor use the same code. The manifest keeps one keyframe list per clip, each keyframe holding every value; `LayerTracks` turns it into one `PropertyTrack` per transform property and `LayerAnimator` evaluates them, built once per clip (`Clip.motion`, lazy, not saved) so a frame costs a binary search per property, not a rebuild. Keyframing each property at its own times (separate diamonds per property, as in Alight Motion) would need a new stored shape and is left for a Part B; the engine is already per property. Overshoot: y control points may go from −1 to 2 (x stays 0..1, so time never runs backwards); a new easing `OVERSHOOT` = cubic-bezier(0.34, 1.56, 0.64, 1). Every value moves by the same eased progress, overshoot included, and each result is kept within its limits only when the progress is outside 0..1: opacity 0..1, scales at least the model's minimum (0.05), crop inside the picture, volume 0..1000% (sound keeps going in decibels past the end); effect settings are already clamped where effects read them. Inside 0..1 the values are exactly the old interpolation. A split inside an overshoot stores the unclamped values at the cut, so both halves trace the same motion. Transitions keep their four preset easings (Overshoot and Custom refused) and clamp their progress. TransformState carries the uniform scale and the X/Y stretch separately, as stored, plus their products. Schema 19 adds no field; `v18ToV19` only bumps the version (and refuses a v18 file that already overshoots) so older app versions refuse a v19 project instead of misreading its curves. Version code 35 (0.11.0-b2a): 34 is taken by the stabilizer fix in PR #34.

### 2026-12-13 — Backlog item 2 Part B: per-property keyframes in the one keyframe list, schema 20, version code 36

The owner asked for Alight Motion-style timing (2026-12-13: "Yes bruh like a light motion"). Each property gets its own keyframe times and easing without a second keyframe system: a clip still has one keyframe list, one keyframe per frame, and each keyframe now says which channels it keys (`only`: Position, Scale with its X/Y stretch, Rotation, Opacity, Crop, Volume, Settings; null keys all, which is what every older keyframe does) and may give a channel its own easing (`channelEasing`). One keyframe per frame keeps every existing edit (move, trim, split, speed, copy and paste, the timeline diamonds and their selection by offset) unchanged; two properties keyed on the same frame share that keyframe but can still ease differently. Evaluation: each property moves between the keyframes that key it (`LayerTracks` builds one track per property from those), and a property no keyframe keys takes the clip's own value, so the clip's plain look is the base under the animation. Editing follows Alight Motion: changing a property that has keyframes keys that property alone at the playhead (before, every value was written into a new keyframe, freezing the other properties' motion there); changing one without keyframes sets the clip's value. The control-row diamond still keys everything (CapCut-style, and what older projects expect); the Advanced panel's Position, Zoom and Rotate tabs get a diamond each for their property. Removing a property's last key leaves it at the value it had there, so nothing jumps. A split stores, at the cut, every channel the keyframes key, with each crossing channel's curve cut in two as that channel's own easing, so all motion stays exact. Writing a look into a keyframe no longer resets that keyframe's volume and effect settings to defaults (it used to write the look with volume 100%, harmless before because pictures ignore volume). Schema 20 adds `only` null and `channelEasing` empty to every keyframe. Version code 36 (0.11.1-b2b).

### 2026-12-13 — Cleaner background removal edges (AI-05, AI-06), version code 37

The owner's export of a video cut-out with the selfie model (2026-12-13, "Can you do it, bro? Make the edges cleaner.") showed stair-stepped shirt edges and patches of the old background by the hair and the hand. Cause: the model answers on a 256 px grid and its matte was scaled up bilinearly, so its soft, blocky edge ignored the picture. Fix, in pure Kotlin (`:core:model` `ai/MatteRefiner.kt`, `ai/GuidedFilter.kt`), run by the AI engine before the matte is stored, so preview and export draw the same baked result with no extra cost: (1) videos only, each matte value leans halfway on the previous frame's where they differ by under 0.1, fading to none at 0.35, so edges stop shimmering but movement is never smeared; (2) a contrast curve (smoothstep 0.2 to 0.8) removes the faint halo; (3) subject islands under 0.25% of the picture (except the largest) are dropped and enclosed background holes under 0.1% filled, so real gaps such as between an arm and the body stay; (4) a grey guided filter (He et al. 2010; radius covering 1.5 grid steps and about 0.5% of the longer side, eps 0.002) guided by the frame's luma at up to 1024 px snaps the edge to the picture. A colour guide or a dedicated matting model would separate hair from a background of the same brightness better; neither is needed for the reported case, and no new model or runtime is added. Cost: one more pass per frame in the cut-out job only (linear in pixels); playback and export are unchanged. Version 0.11.2-edges.
### 2026-12-13 — Project background colour (PRJ-22): a canvas colour in the project settings, a new-project sheet, schema 21, version code 38

The owner asked (2026-12-13) to choose a background colour when creating a project, "a lot of background color or you can give their RGB or hex", for a 1080 × 1920, 9:16 portrait project, "something like in CapCut where you choose a background", and then add overlays and so on on top. The colour is a project setting, `ProjectSettings.backgroundColor` (opaque ARGB), not a clip: `Compositor.renderFrame` clears its canvas with it instead of black, so it shows wherever no layer draws (no clip, gaps, a clip made smaller or moved) in the preview and in the export through the one render path, costs one clear that was already there (no performance change), and changing it later recolours the whole project. A generated colour photo on the main track was considered and not chosen: it would have needed a file per colour and would no longer match the project's colour once that changed. Schema 21: `Migrations.v20ToV21` adds black, so every older project looks exactly as before. New project no longer goes straight to the photo picker (this replaces part of 2026-12-08 "New project without a setup screen"): it opens a full-screen sheet with the shape (Original or a fixed ratio; a fixed ratio starts at 1080p, so 9:16 is 1080 × 1920) and the colour (40 swatches, hex, red/green/blue 0–255), then **Add videos and photos** (the picker, as before; the first video still sets size class and frame rate) or **Start with just the colour** (an empty project, needs a fixed shape). The sheet remembers the last shape and colour (Settings' default aspect, and a new `default_background_argb` preference). Project settings › Background colour changes it later as an undoable settings change.

### 2026-12-13 — Lasting text (TXT-14): a flag on the text clip, kept fitted after every edit, schema 22, version code 39

The owner asked (2026-12-13) for a text option, labelled "lasting text", that shows the text throughout the video. It is a flag on a text clip, `Clip.lasting`, not a new kind of layer: the clip still has a start and end like any clip, and `LastingText.settle`, run by `ProjectSession.edit` after every edit (next to `Transitions.prune`) and after a frame-rate change, sets them to 0 and the end of the last clip that is not lasting text (the length of the export). So the preview, the export, text animations (In at the start of the video, Out at its end, Loop throughout) and keyframes work through the existing path with no change to `Compositor.renderFrame` and no cost per frame; keyframes keep their timeline times when the start moves to 0. A render-time rule ("draw this text at every time") was not chosen: the timeline, the export length, animations and keyframe offsets would all have needed their own special case. Rules: only text clips (subtitle cues follow their track); when other clips share its track, turning it on moves it to a new text track just above, so it covers nothing and keeps its place among the layers; a clip that later ends up overlapping a lasting clip on its track moves to another text track. An edit that changes the lasting clip's own times (trim, move, split, exact timing) turns lasting off, so the owner's edit stands and the switch shows it; copies, duplicates and the second half of a split are normal text. Off keeps the clip where it is. With nothing else on the timeline it keeps its last length. Schema 22: `Migrations.v21ToV22` writes `lasting: false` on every clip, so older projects open unchanged.

### 2026-12-13 — Font library (TXT-15): the owner's 150 fonts unmodified in the APK, weights from the font, schema 23, version code 40

The owner sent a list of 150 fonts in ten groups (2026-12-13) and asked for them built in, offline, with favourites, recent fonts, an imported-fonts section, weights, strikethrough, direction and gradient text. All 150 were found in the Google Fonts repository and ship unmodified (no subsetting), so their licences apply as published: 145 OFL 1.1, five Apache 2.0. Impact, Arial and Helvetica are proprietary; the owner accepted open look-alikes (Antonio, Arimo, Hanken Grotesk), named "(Impact style)" and so on, so nothing pretends to be the original. Only upright faces ship: variable fonts give every weight through the `wght` axis, static families Regular and Bold; italic stays a slant, as before, because italic files would roughly double the 48.3 MB. The six earlier fonts keep their ids and files, so old projects draw exactly as before. Weight is a number (100 to 1000, default 400) next to the existing Bold switch, which adds 300 (at least 700), so a v22 style with Bold on draws the same bold face as before. Gradient text fills the letters with a linear gradient across the text's own box, drawn in `TextBlock.drawFront`, so preview, animated pieces and export share it. Direction uses Android's text direction heuristics; Left and Right alignment keep meaning the screen's left and right. Fonts are loaded only when drawn: file buffers (24 MB) and typefaces (48) are LRU caches, emptied on memory pressure. Favourites and recent fonts live in app storage (`font-library.json`), outside projects. Schema 23: `Migrations.v22ToV23` writes weight 400, no strikethrough, direction Auto and no gradient on every text style. The owner also asked for a light theme in the font screen; the dark theme is a locked decision (UI), so it was not changed; asked, the owner chose "Keep dark only" (2026-12-13).

### 2026-12-13 — Auto captions keep one language, and drop what is not speech (AI-03), version code 42

The owner's export of a Tagalog song captioned with Whisper tiny had captions such as "'Somano' 'Mandokon' 'A' 'I' 'R' 'Indico'". Running the owner's model files off-device on the video's sound, cut by the same Silero VAD settings, showed two app causes and one model limit. Each VAD piece was recognised with its own language guess, and short or sung pieces were guessed as Japanese, Korean, Vietnamese or Arabic; and Whisper's sound tags ("[Music]", "(music)", "*sad*") and loops ("kong kong kong…") were kept as captions. Now, with a multilingual Whisper, the longest piece is heard first and its language is set on every other piece's stream (sherpa-onnx's per-stream `language` option, so the model is not reloaded and no piece is heard twice); `SpeechText.cleanRecognized` removes tags (an unclosed one to the end), cuts three or more of the same word in a row to one (two stay: Tagalog repeats words, "araw araw") and cuts CJK character runs; when it changes a piece's text, the piece's word times are estimated rather than measured. Other model types are unchanged. The limit: Whisper tiny does poorly on singing over music in Tagalog; Whisper small, run the same way, got closer but was still wrong. A bigger model or a language choice in the caption tool is the owner's call; nothing is changed there. The emulator tests now also download the owner's Whisper tiny archive (SHA-256 checked) to run Whisper through the engine. Version code 42, because 41 is taken by the app icon PR #41.

### 2026-12-13 — Caption languages and every Whisper size (AI-03, AI-01), version code 43

The owner said yes to a language choice for Auto captions and to bigger Whisper models, and asked whether medium and large can be used. With a multilingual Whisper, Auto captions now opens a level in the toolbar (no sheet, per the UI rules) with Auto and twelve languages, Filipino and English first; the choice is passed to the engine (`AiJob.Transcribe.language`) and set on every piece's stream, and remembered in settings. Auto keeps the longest-piece lock. Other models (Moonshine, English-only Whisper and the rest) take no language and start at once, as before. Every Whisper size already detected by name; the gap was large and turbo in full precision, whose weights sit in a `<name>.weights` file next to each `.onnx` (sherpa-onnx's export script) and were left out of the import. They are now kept, and counted in the memory estimate, so a model too big for half the phone's RAM is refused with the reason instead of failing to load. Medium, large and turbo are allowed rather than blocked; the import message says plainly that they are slow on the phone's processor (no measured speeds yet: the owner's phone will tell). Version code 43, after PR #42's 42.


### 2026-12-13 — App icon: Iso Stack, version code 41

The owner asked for logo ideas, turned down two earlier sets (V and track-bar shapes) and picked design 5, "Iso Stack", from a new set of twelve (2026-12-13: "Let's use #5 bruh"). Three isometric layers stand for the multi-track timeline and a play triangle sits on the top layer; colours are blue #2F49D1, purple #7146F0 and a cyan-to-green gradient #00E5FF to #7CFFB2 on navy #0B1020, which fits the dark theme. Because `minSdk` is 35, the icon ships only as an adaptive vector icon in `mipmap-anydpi` (no per-density PNGs): a solid background, the foreground scaled into the 66 dp safe circle, and a monochrome layer for Android's themed icons, where the play triangle is cut out of the top layer and moved a little so it sits wholly over the middle layer. The master SVG, a PNG and a launcher preview are in docs/brand/.

### 2026-12-13 — Style tab (FX-14), version code 44 (42 before PR #42 took 43)

The owner asked for a CapCut-style Style tab on a tapped video with Video effects and Body effects, 20 video effects, and pose-tracked body effects with an accurate model. Video effects ship first (0.13.0-style); body effects follow in their own PRs (FX-15 segmentation, FX-16 pose). The 63 existing effects stay in the Effects library; Style › Video effects shows 20 new, original looks (none a renamed copy, tested), added to the one effect registry as group Style, so they are drawn once in `Compositor.renderFrame` and appear in the Effects library too. A Style effect is an ordinary effect clip spanning exactly the clip, applied to its layer only (the existing `EffectEdits.addOnClip`), not a new per-clip field: no schema change, no new render path, and it trims, splits, keyframes and undoes like any effect clip. The tab bar shows only Video effects until body effects work (no empty tabs).
