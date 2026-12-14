# The editor

The editor is portrait, CapCut-style. It plays the timeline with sound and exports MP4.

## Opening a project

- Tap a project on the **Projects** screen, or use the **Editor** tab to resume the project you opened last.
- With no projects, the Editor tab says so and offers **Go to Projects**.
- **⋮** at the top right → **Project media, settings and backups**. **Back** returns to the editor.

## Screen layout, top to bottom

| Area | What it does |
|---|---|
| Top bar | Back, project name (tap to rename), save state, **Export**, **⋮** project menu |
| Preview | The live picture at the playhead, full width at the project's aspect ratio |
| Control row | **Play/Pause**, time / total, the keyframe diamond (when a clip is selected), **Undo**, **Redo**, **Full screen**. Drag the row up or down to give the preview or the timeline more room |
| Timeline | Track headers on the left, clips on the right, the playhead fixed in the middle |
| Bottom toolbar | One row of icon-and-label buttons that scrolls sideways; what it shows depends on what is selected (below) |

## Bottom toolbar

The bar never opens a pop-up: a group button swaps the same bar to its tools, with a back arrow fixed at the left that returns one level. Selecting a clip or a marker swaps the bar to its tools; there the back arrow deselects.

| Selected | Buttons |
|---|---|
| Nothing | **Add media**, **Audio** (group: Add audio, Extract, Record), **Overlay**, **Colour clip**, **Text**, **Effects**, **Filters**, **Adjust**, **Subtitles** (group: Import SRT, Add cue, Export), **Add track** (group: Video track, Audio track), **Aspect ratio** (group: Original, 9:16, 16:9, 1:1, 4:5, 4:3, 21:9), **Split all**, **Paste** (after Copy), **Playhead** (group: Previous edit, Next edit, Back one frame, Forward one frame), **Markers** (group: Add marker, Previous and Next marker), **In/Out** (group: Set in, Set out, Clear in/out), **Edit options** (group: Snapping, Ripple mode, Loop playback, Safe area) |
| A video clip | **Split**, **Delete**, **Duplicate**, **Style**, the look tools (**Transform**, **Stretch**, **Crop**, **Flip**, **Opacity**, **Canvas**), **Speed**, **Freeze**, **Reverse**, **Scenes**, **Stabilize**, **Highlights**, **Auto enhance**, **Layer**, **Blend**, **Mask**, **Replace**, **Effects**, **Filters**, **Adjust**, **Chroma key**, the sound tools (**Volume**, **Fade**, **Channels**, **Voice effects**, **Audio effects**, **Extract audio**, **Beats**), **Unlink**, **Copy**, **Ripple delete**. AI tools appear here only when their model is imported (AI.md) |
| A photo | As a video, without the speed and sound tools, with **Duration** |
| A colour clip | **Colour** (40 swatches), **Split**, **Delete**, **Duplicate**, **Transform**, **Stretch**, **Crop**, **Opacity**, **Layer**, **Blend**, **Replace**, **Effects**, **Duration**, **Copy**, **Ripple delete** (and **Transition** at a cut) |
| A sound clip | **Split**, **Delete**, **Duplicate**, the sound tools, **Line up** (two clips), **Copy**, **Ripple delete** |
| A text or subtitle | **Edit text**, **Style** (or **Track style**), **Animation** (or **Track animation**), **Presets**, and for titles **Transform**, **Stretch**, **Layer**, **Opacity**, **Blend**; then **Split**, **Delete**, **Duplicate**, **Copy**, **Ripple delete** |
| Two or more clips | **Link** (or **Unlink** when linked) besides the tools they share |
| A marker (tap it on the ruler) | **Name marker**, **Delete marker** |
| A keyframe diamond | Its easing and the curve editor (Keyframes, below) |

**Add media** opens a full-screen grid of the project's media, with durations, type filters (All, Video, Audio, Images) and search. **Tap** an item to add it at the playhead; **long-press** to preview it. **From gallery** opens the system photo picker; the videos and photos you pick go on the timeline at the playhead in the order you picked them. **Audio › Add audio** opens the same grid filtered to audio; **From files** opens the files app in its Audio section.

## Large font sizes and TalkBack

Everything works with the phone's font size up to the largest (200%): the toolbar grows taller so labels stay whole, short labels in fixed spaces (ruler names, tabs, tiles) are set just small enough that no word breaks, and every button keeps a touch target of at least 48 dp. Every button and control has a name TalkBack reads, and toggles say whether they are on. An automated audit checks this on every screen at 100% and 200% font size (FEATURES.md UI-09).

## The timeline

- **Playhead:** the red line stays in the middle. Drag the timeline left or right to move through time; it settles on the start of a frame. Tap the ruler to jump there.
- **Zoom:** pinch.
- **Scroll tracks:** drag up or down.
- **Select:** tap a clip. A long-press released without moving adds the clip to the selection or takes it out. Tap empty space to clear it.
  - A video and its sound are **linked**: selecting, moving, trimming, splitting or deleting one does the same to the other. The linked partner shows a dashed outline.
- **Move:** drag a *selected* clip. Dragging an unselected clip scrolls instead, so clips don't move by accident.
  - Drop on another track of the same kind to change tracks.
  - A move onto another clip is refused, with the reason.
- **Trim:** drag the yellow handles at the ends of a selected clip. Clips can't be trimmed past the start or end of their file.
- **Magnetic snapping** (Edit options › Snapping, on by default): clip edges, the playhead, markers and in/out points pull dragged edges within about 12 dp.
- **Ripple editing** (Edit options › Ripple mode, off by default):
  - Trimming and **Ripple delete** move the later clips on the same tracks, so gaps stay the same.
  - Clips linked to those later clips move with them.
  - If keeping them together would overlap another clip, the edit is refused and the message says why.

- **Drag and drop:** long-press a clip and drag. It lifts and follows your finger; you feel a light tick each time its drop place changes, and the timeline scrolls by itself near the edges.
  - Up or down: the rows slide apart to open a gap. Drop in the gap (the top or bottom quarter of a row) to put the clip on a new layer there; the layer numbers update. Picture clips can't go below the main track.
  - Onto another row with free space at that time: the clip moves there.
  - Sideways on the main track (the lowest video track): the other clips slide aside and the clip is inserted where you drop it, with no overlaps and no holes.
  - On overlay and text rows it moves freely in time, with snapping.
  - Its linked sound moves with it. Dropping it back where it was cancels. A drop is one undo step.

## Tracks

- Each track is a small icon at the left of its row: a film for video, a note for audio, an eye with a line through it when hidden, a crossed-out speaker when muted, and a small padlock when locked.
- Tap the icon for **Rename**, **Lock** / **Unlock**, **Hide** / **Show** (video) or **Mute** / **Unmute** (audio), **Move up**, **Move down** and **Delete track**. Deleting a track with clips asks first; Undo brings it back.
- Video, text and subtitle tracks are the picture's **layers**: the top track is in front. Their icons show the layer number (1 = front). **Long-press and drag** an icon up or down to move the track among the layers (audio tracks move among audio tracks). One undo step.
- **Lock** blocks every edit to the track's clips. Trying one shows the reason.
- **Hide** takes a video track out of the preview: the track below shows instead.
- **Mute** silences an audio track during playback and export.
- **Solo** (audio tracks): when any track is soloed, only soloed tracks are heard. Mute always wins. A soloed track shows an **S**.
- The **main track** (the bottom video track) has a speaker button at its start, like CapCut's **Mute clip audio**: it silences the sound of every video on that track. The same item is in its track menu.

## Preview and playback

- The preview is drawn by the app's own compositor (OpenGL ES 3), the same one that export will use. Every visible clip is fit and centred over black, upright whatever the phone's rotation metadata. A portrait video in a 16:9 project therefore has black bars at the sides; that is expected.
- Tracks are stacked: the upper video track covers the lower one. Photos show for their whole duration.
- **Play** plays from the playhead and stops at the end (or at the out point). With **Loop playback** on, it starts again from the in point or the start.
- Sound: every audible clip, including a video's linked sound, is mixed at 48 kHz stereo by the same mixer the export uses, so volume, fades, keyframes, channels, mute and solo sound the same in both. Audio underruns are written to the log. The picture follows the sound's clock. With no sound on the timeline, it follows the system clock.
- Touching the timeline (scrolling, tapping the ruler, stepping frames) pauses playback. While paused, the picture follows the playhead live, frame by frame.
- **Full screen** shows only the preview, which may rotate to landscape. **Back** (or the exit button) returns to the portrait editor.
- Notices at the top of the preview say what can't be shown or heard and why: a missing file (relink it in the project's Media), or a format this phone has no decoder for. The editor checks this with the phone's decoders before playing.
- **"Preview can't keep up"** appears when the timeline needs more decoding than the phone reported it can do, or when frames are being dropped. Playback continues and skips frames instead of freezing.
- HDR videos (HLG or PQ, 10-bit) are tone-mapped to normal SDR colours; the preview shows "HDR shown as SDR".
- Leaving the app stops playback and frees the decoders. They come back when you return.

## Saving and undo

- Every edit is saved automatically: a moment after you stop, on a timer, and when the app goes to the background. The top bar shows "Unsaved changes…", "Saving…", then "Saved" (or "All changes saved" when nothing has been edited since opening).
- Undo and Redo keep the last 200 edits of the open project. Closing the project clears them.
- Changing the project's frame rate also clears them, because every clip moves to the nearest frame of the new rate.
- Your media files are never changed: clips only refer to them.

## New project (Part D)

**New project** on the Projects screen opens the **New project** sheet (since 0.11.3-bg, PRJ-22; colour clips since 0.12.4-colourclip, PRJ-23):
- **Shape**: Original (the canvas takes the shape of the first video or photo) or a fixed shape such as **9:16 portrait**. A fixed shape starts at 1080p (9:16 is 1080 × 1920); a first video sets the size class (720p to 4K) and frame rate.
- **Add videos and photos** opens the system photo picker. Pick videos and photos (in the order you want them) and tap **Add**: the project is created as "Project <date> <time>", the clips go on the main video track in that order with their sound linked, and the editor opens. **Cancel** creates nothing. No colour is used: the empty canvas is black.
- **Or start with a colour**: tap one of 40 swatches, or type a hex colour (`#RRGGBB`) or its red, green and blue values (0 to 255); the preview at the top shows it in the chosen shape. **Start with this colour** (needs a fixed shape) creates the project with a 5-second **colour clip** of that colour on the main track and opens the editor.

The sheet starts from the last shape and colour you used; the back arrow closes it and creates nothing. Rename the project by tapping its name in the editor's top bar, or from the project list.

**Colour clips** (PRJ-23) are clips like photos: tap one to select it, drag its ends to trim or stretch it, use **Duration** for an exact length, **Colour** to change its colour, **Delete** to remove it. Videos and photos added with **Add media** while the playhead is on a colour clip go on the main track right after it, so the colour is never behind them. For a colour behind a photo or video, add the picture with **Overlay** (it goes on a track above the colour clip). **Colour clip** on the main bar adds a new one at the playhead in the last colour you chose. The canvas itself is always black. A project made with 0.11.3-bg to 0.12.3 on a coloured canvas opens with that colour as a colour clip: on its own track under everything (from the start to the end of the video), so it looks exactly as before; delete that clip to get rid of the colour.

## Export

**Export** in the top bar opens the export sheet:
- **File name**: the project name, plus the date and time if the name has no date already; edit it freely.
- **Resolution**: 720p, 1080p, 2K or 4K at the project's shape; options the phone's encoder can't make are greyed out with the reason. Above your largest clip it says exporting larger won't add detail.
- **Frame rate**: 24, 25, 30, 50 or 60 (plus the project's own rate). A different rate shows the nearest project frame for each output frame.
- **Quality**: Auto (matches your clips' bitrate), Smaller, Standard or High. The estimated size updates as you change things.
- **Save location**: the gallery (Movies/VEDIT Studio) by default; **Change** picks a folder and file instead.
- **Loudness** (Milestone 4 Part B): **Off** (default), **Social media (−14 LUFS)** or **Broadcast (−23 LUFS)**. With one on, export first measures the whole mix ("Measuring loudness…" with a percentage), then applies one gain and the limiter. The measured value is saved with the project, so the preview plays at the same loudness afterwards.

Defaults for all of these are in Settings › Export defaults.

## Offline files

If a file used in the project is renamed, moved or deleted (or its access is lost), its clip shows **Offline** on the timeline and a slim banner at the top of the preview names the file. Tap **Relink** on the banner, pick the file again, and VEDIT Studio checks it is the same file (it warns if not, and you can still use it). The check runs again every time you come back to the app.

## Look, overlays and speed (Milestone 3 Part A)

**Overlay** (main toolbar level) opens the photo picker. Each pick goes on the playhead on the nearest free video track above the main track (or a new top track), at 50% size and centred, and is selected.

### On the preview

**Tap** a clip on the preview to select it: the topmost one under your finger, text included. Tap empty canvas to deselect. With one video, photo or text clip selected and the playhead on it, the preview shows its box.

- With a clip selected, gestures work **anywhere on the preview**, not only on the clip: **drag** with one finger to move it; **pinch** to scale; **twist** with two fingers to rotate. Pinch and twist pivot around the point between your fingers. A tap without moving selects what is under your finger instead.
- Pink guide lines appear and the phone ticks when the clip's centre or edges reach the canvas edges or centre lines. Rotation catches the nearest multiple of 90° (within about 3°) with a tick; it never jumps back to 0.
- Rotation is unbounded, as in CapCut: twisting past 360° keeps counting (450°, 720°, 1080°, and negative the other way). While you twist, the angle shows at the top of the preview (for example "450.0°"); it goes away when you lift your fingers.
- Each gesture is one undo step.

### Clip tools

Select a video or photo clip (Transform, Stretch, Layer, Opacity and Blend also work on text clips). Each of these opens its own row in the toolbar. **←** returns to the clip tools, and **←** there deselects.

| Tool | Row |
|---|---|
| **Advanced** | Opens the Advanced panel (below) straight from the clip tools, the same as Transform › Advanced |
| **Transform** | **Rotate** adds 90° per tap (four taps make 360°, "1x 0°", not 0). **Mirror** flips the clip left-right; tap again to flip back. **Advanced** opens the Advanced panel (below) |
| **Stretch** | **Scale X %** and **Scale Y %** fields (type, then Done): stretch the width or height on top of the zoom; **Reset stretch** |
| **Crop** | Shows the whole picture with a crop frame: drag a corner or the middle. **Free**, **9:16**, **16:9**, **1:1**, **4:5** keep their shape while you drag. **Auto-crop** finds black bars in the clip and crops them. **Reset crop** |
| **Flip** | **Horizontal**, **Vertical** |
| **Opacity** | Slider, 0–100% |
| **Canvas** | **Fit** or **Fill**; background **None**, **Blur** or a colour swatch. The background fills the canvas under that clip |
| **Speed** (videos and audio) | Slider 0.25x–4x; **Keep pitch** (on by default). The clip gets longer or shorter, its linked sound follows, and later clips on those tracks move along. **Curve** (speed ramps): **None**, **Montage**, **Hero**, **Bullet**, **Jump cut**, **Flash in**, **Flash out**; with a ramp, a small graph (the dot is the point nearest the playhead), **Point speed**, **Add point** (at the playhead) and **Delete point**. A ramp keeps the footage the clip shows, so its length changes; the sound follows the ramp |
| **Reverse** (videos) | Plays the clip backwards. The first time, the part of the file the clip shows is rendered backwards, picture and sound, with progress and **Cancel** over the preview; the reversed copy appears in the project's media and the clip (and its linked sound) switches to it. **Reverse** again plays it forwards (instant). The original file is never changed. HDR videos are refused with a message |
| **Scenes** (videos) | Looks at every frame the clip shows (progress and **Cancel** over the preview) and finds where the picture cuts to another shot. The Scenes level then offers **Split at N** (the clip and its sound, one Undo step) and **Mark N** (a "Scene" marker at each). Slow fades and dissolves are not found; the back arrow closes it |
| **Freeze** (videos) | Splits at the playhead and inserts a 3-second still of that frame |
| **Blend** | **Normal**, **Multiply**, **Screen**, **Overlay**, **Lighten**, **Darken** |
| **Mask** (videos and photos, Milestone 8) | **None**, **Linear** (keeps the side above a line), **Mirror** (a band), **Circle**, **Rectangle**. With a mask: a slider for the value picked next to it: **Size**, **Feather** (soft edge), **Move X**, **Move Y**, **Width**, **Height**, **Rotate**, **Round** (rectangle corners); **Invert** keeps the outside. The mask moves, zooms and turns with the clip; what is below shows through. Each change is one undo step. Masks are not animated by keyframes yet |
| **Replace** | Opens the photo picker; the new video or photo takes the clip's place, length, speed and look |
| **Layer** (also for text) | **Bring forward**, **Send backward** (one layer), **Bring to front**, **Send to back**. The clip moves to the track above or below, or onto a new track when that one is busy; clips never overlap |

### Transform › Advanced (Milestone 3 Part C2)

**Advanced** opens a panel in place of the toolbar, with three tabs. Each tab has a tick ruler: drag it left or right and the ticks slide under the fixed teal line; the preview follows live, and you feel a light tick at each large mark and at the default. The value is on the right; tap it to type an exact number.

| Tab | Ruler |
|---|---|
| **Position** | **X axis** and **Y axis**, in percent of the canvas from its centre; 0 is centred. Y counts upwards |
| **Zoom** | Percent; 100% is the original size (5–2000%) |
| **Rotate** | Degrees, unbounded. The value shows full turns and the angle left over: "63°", "1x 0°" at 360°, "6x 63°" at 2223°, "-1x 90°" at -450°. Type a plain number (2223) or the same form (6x 63) |

Under the rulers: **Reset** puts the current tab back to its defaults, **Advanced** is the title, and **✓** closes the panel keeping the changes (the system back gesture does the same). Each ruler drag, typed value and Reset is one undo step. The keyframe diamond stays in the control row above the panel.

Where the old Transform row's controls went: X, Y, Scale and Rotate fields → the Advanced rulers (tap a value to type it); Rotate 90° → **Rotate**; Scale X/Y → **Stretch**; Reset → **Reset** on each Advanced tab and **Reset stretch**. Flip vertical stays under **Flip**, opacity under **Opacity**, crop under **Crop**.

**Edit options › Safe area** shows action-safe (93%) and title-safe (90%) frames and a centre cross over the canvas. Guides are never exported.

Everything above is drawn by the same renderer for the preview and the export.

## Text and subtitles (Milestone 3 Part B, sheet in Part B2)

**Text** (main toolbar) adds "Text" at the playhead for 3 seconds, centred, on a Text track above the video, and opens the **text sheet** with the keyboard.

### The text sheet

The sheet replaces the timeline and toolbar; the preview stays above it with the whole canvas, so the text stays in view.

- **Text field** at the top. The ⤢ button opens it full screen for long text; ✓ (or Back) finishes. Typing shows on the preview at once and is one undo step.
- **Handle**: drag it up for nearly the full height, down to just the field. It opens at half height.
- **Fonts**: 150 built-in fonts (list and licences: [FONTS.md](FONTS.md)). Search, **A–Z** (alphabetical instead of the list's order), **My text** (each tile shows your text instead of the font's name), chips **All**, **Favourites**, **Recent**, **My Fonts** (imported), then the ten groups (Modern & Clean, Bold & Strong, Cinematic & Elegant, Aesthetic & Minimalist, Handwritten & Signature, Gaming & Futuristic, Retro & Vintage, Subtitle & Readability, Serif & Editorial, Decorative & Creative). A two-column grid where each font is drawn in its own typeface; tap to apply (one undo step; everything else in the style is kept), ☆ to add it to Favourites. **Import font** (first tile) picks a TTF or OTF file; it is checked and copied into the app, so the project keeps working if the file is moved; the same file imported again is recognised and not copied twice. An imported font's ⋮ menu has **Rename** (only the name shown changes) and **Delete** (projects that use it then report it missing). Impact, Arial and Helvetica can't be shipped; Antonio, Arimo and Hanken Grotesk stand in for them and say so in their names.
- **Styles**: a row of quick "Aa" looks (**None** resets), then sub-tabs, each with its controls one under another:
  - **Text**: colour (palette, or **Custom** with hue, saturation, brightness), size, opacity
  - **Gradient**: on/off, ready-made gradients, two to five colours (pick a colour's number to change it, **Add**, **Remove**), angle; opacity still applies
  - **Stroke**: colour, width, thickness levels (Off, Thin, Medium, Thick, Extra thick)
  - **Glow**: on/off, colour, intensity, size
  - **Background**: on/off, colour, opacity, corner radius, padding
  - **Shadow**: on/off, colour, opacity, blur, distance, angle
  - **Spacing**: letter spacing, line spacing, alignment left / centre / right, direction (Auto, Left to right, Right to left)
  - **Bold italic**: **B**, **I**, **U** (underline), **S** (strikethrough), and **Weight** from Thin 100 to Black 1000 (fonts with every weight change smoothly; Regular-and-Bold fonts switch to Bold from 600; others get a drawn bold). Bold adds 300 to the weight.
  - **Case**: As typed, UPPER, lower, Title (the text you typed is kept)
  Sliders preview live; letting go is one undo step.
- **Presets**: built-in looks (they keep the size and alignment), **Save current style** (kept in the app for all projects), and your saved styles with a ✕ to delete.
- **Animations** (next to Styles): see "Text animations" below.

With a text clip selected the toolbar has **Edit text**, **Style** (opens the sheet on the tab you used last, Fonts included), **Animation**, **Presets**, **Lasting text**, then **Transform**, **Layer**, **Opacity**, **Blend** as for pictures.

**Lasting text** (TXT-14, after Presets) is an On/Off switch. On: the text shows for the whole video, from the first frame to the last, and keeps doing so when you add, delete or trim other clips. If other texts share its track, it gets a track of its own just above, so nothing is covered. Its animations (In, Out, Loop) play at the start and end of the video, and its keyframes stay where they were on the timeline. Off: the text stays where it is now, as normal timed text. Trimming, moving or splitting a lasting text yourself turns the switch off, so your edit stands; copies and duplicates are normal text. Undo brings it back.

Trim and move text clips on the timeline like any clip. Emoji work.

**Subtitles** (main toolbar) opens: **Import SRT**, **Add cue**, and **Export** for each subtitle track.

- Import reads UTF-8 SRT files (with or without BOM, Windows or Unix line ends, multi-line cues). If any entry is malformed, nothing is imported and each problem is listed with its line number. Overlapping cues go onto a second track, never dropped or moved.
- Select a cue to get **Edit text**, **Track style**, **Track animation**, **Presets** (the text sheet), **Timing** (start and end in seconds, or to the playhead), **Position** (height on the canvas), **Add cue** and **Export SRT**. Style, font, alignment and position apply to the whole track.

Text is drawn by the same renderer for the preview and the export, at the export's own resolution, so it stays sharp.

### Text animations (Milestone 3 Part D, TXT-13)

**Animation** on a text clip's toolbar (or the **Animations** tab of the text sheet) opens the animations. 236 presets, all free; docs/TEXT_ANIMATIONS.md describes each one. Each tab lists the basic set first, then the effect-heavy set (from **Glitch In**, **Glitch Out** and **Glitch**): glitches, pixels, colour splits, rainbow tints, wavy and heat-haze distortion, neon, hologram and TV looks. Search finds them by name (try "glitch", "neon" or "rainbow").

- Top row: **search** (finds names in all four tabs), **bookmarks** (your bookmarked animations, kept in the app for all projects), then the tabs **In**, **Out**, **Loop** and **Captions**.
- The grid shows 4 tiles per row, **None** first. Each tile shows "ABC123" moving with its animation. The chosen tile has a white outline. **Tap** a tile to apply it: it plays once on your text in the preview, then the playhead returns. **None** removes that tab's animation. **Press and hold** a tile to bookmark it (or remove the bookmark).
- **Duration bar** (In, Out and Captions tabs): the whole text's length. The **teal** part from the left is the In and the **red** part from the right is the Out; drag the end of either. The length shows while you drag. Each is 0.5 s at first, at least 0.1 s, and In plus Out never exceed the text.
- **Loop** tab: a **speed** slider from Slow (0.5×) to Fast (2×) replaces the bar.
- **Captions** tab: Highlight Box, Simple Karaoke and Word Highlight add a **Highlight colour** row.
- Every change is one undo step. Animations play on top of keyframes and never change them.

How they combine (one of each can be on at once):
- **In** plays from the start for its length, **Out** ends at the end, **Loop** runs over the whole text, **Captions** spread the words over the whole text.
- Movements add up: letter, then word, line and the whole text; within each, Captions, then In, Loop and Out. Opacity and brightness multiply, so a letter shows only where every animation shows it. The strongest blur wins; wipes cut each other down; the highlight colour comes only from Captions.
- If In plus Out would be longer than the text (for example after trimming), both are shortened in proportion.
- **Split:** the first part keeps the In, the second the Out; both keep Loop and Captions. **Duplicate** copies everything.
- **Subtitles:** the animation is set for the whole track (**Track animation**) and plays on every cue, each over its own length.
- **Background box** in letter, word or line animations: the box is drawn once behind the whole text. It fades in over the In and out over the Out and follows only whole-text movement, so the letters move inside a steady box.
- **Captions timing:** each word gets a share of the text's length in proportion to its letters. Milestone 7's speech recognition will be able to supply real word timings.
- Random-looking animations (Random, Shuffle, Rain Down, Jitter…) use a fixed pattern per clip, so the preview and the export always match. **Flash**, **Blink** and **Strobe** never go above 3 flashes per second, at any speed.

## Keyframes (Milestone 3 Part C)

Videos, photos and text can be animated: position, scale (and the X/Y stretch in Stretch), rotation, opacity and crop.

- Select a clip. The **diamond** in the control row adds a keyframe of the clip's current look at the playhead. The diamond is filled whenever the playhead is within half a frame of a keyframe (the clip's first and last frames included); tap it to remove that keyframe.
- Once a clip has keyframes, any change to it at the playhead (drag, pinch or twist on the preview, Rotate, the Advanced rulers and typed values, Reset, Stretch, the opacity slider, crop) goes into the keyframe within half a frame of the playhead, or adds one on the nearest frame. With the playhead off the clip, a change is refused with a message.
- Rotation animates by its raw values: keyframes at 0° and 1080° make three full turns.
- On the timeline, an animated clip shows small diamonds along its lower edge. With the clip selected:
  - tap a diamond to jump the playhead to it; the toolbar then shows **Linear**, **Ease in**, **Ease out**, **Ease in-out**, **Overshoot** (passes the next keyframe and settles back), **Custom curve**, **Delete keyframe** and the copy tools; the easing applies from that keyframe to the next;
  - drag a diamond to move it along the clip; it snaps to frames.
- **Custom curve** opens the curve editor in place of the toolbar. It shapes the motion from the selected keyframe to the next one (the line under the title says how long that is). Drag the two control points, or pick a preset (Linear, Ease in, Ease out, Ease in-out, Overshoot, Smooth); ✓ closes it. The shaded square is the way from this keyframe's value to the next one's: drag a point above it to overshoot (go past the next value and come back) or below it to pull back first. Time always runs forwards.
- An overshoot never makes a clip more than fully opaque or flips it through zero size, and a crop stays inside the picture; position and rotation overshoot freely.
- **Each property on its own (Alight Motion-style).** In Transform › Advanced, the Position, Zoom and Rotate tabs each have their own diamond at the right of the tabs: it keys only that property at the playhead (filled when it has a key there; tap again to remove it). A property that has keyframes is keyed automatically, alone, when you change it at the playhead; a property without keyframes simply takes the new value everywhere. So position can move on one beat and rotation on another, each with its own curve.
- With a keyframe selected that keys several properties, the toolbar starts with **All properties** and one button per property (Position, Scale, Rotation, Opacity, Crop). Pick one, and the easing buttons, **Custom curve** and **Delete … key** work on that property only; **All properties** sets every property's easing at once (and drops their own ones) and deletes the whole keyframe.
- The control-row diamond still keys every property at once, as before. Projects from earlier versions open with every keyframe keying every property, so they move exactly as they did.
- **Copy keyframes** and **Paste keyframes** copy a clip's whole animation to another clip, at the same times from its start.
- Keyframes stay with the clip: moving keeps the animation, trimming keeps hidden keyframes, splitting keeps the motion smooth across the cut, and a speed change stretches it.
- The preview and the export draw keyframes with the same code, so they match.

## Audio (Milestone 4 Part A)

### Where the buttons are

| Where | Buttons |
|---|---|
| Main toolbar › **Audio** | **Add audio** (mp3, m4a/aac, wav, flac, ogg/opus from the media grid or the files app, placed at the playhead on an audio track), **Extract** (pick a video with the photo picker; only its sound is added at the playhead), **Record** (voiceover) |
| A selected clip with sound (video or audio) | **Volume**, **Fade**, **Channels**, and **Extract audio** on a video |
| Main track, left of its first clip | the speaker button (**Mute clip audio** / **Unmute clip audio**) |
| Track icon menu (audio tracks) | **Solo** / **Stop solo** next to **Mute** |

### Volume

A ruler from 0% to 1000% (default 100%) in place of the toolbar. The value is at the right; tap it to type one. **Reset** returns to 100%; ✓ closes. 0% is true silence. Loud mixes go through the master limiter (Part B), so even 1000% never goes above −1 dBFS and never crackles. The clip's waveform grows and shrinks with its volume. Undo takes back each change.

With the Volume panel open, the **diamond** in the control row adds a volume keyframe at the playhead, or removes the one there. Once a clip has volume keyframes, the ruler, a typed value and Reset all write into the keyframe at the playhead. Between keyframes the volume moves evenly in decibels with the keyframe's easing; a 0% keyframe is true silence. A thin line over the waveform shows the volume.

### Fade

Two rulers, **Fade in** and **Fade out**, in seconds, each up to half the clip. The fades are shaded ramps in the clip's corners. The curve rises as the square of the time (−12 dB halfway), which sounds even. Split keeps the fade in on the left part and the fade out on the right.

### Channels

**Stereo** (default), **Mono mix**, **Left only**, **Right only**. Every source is converted to 48 kHz stereo: mono plays equally in both ears, and 5.1 or more is folded down with the standard downmix (centre and surrounds at −3 dB, LFE left out).

### Extract audio

On a selected video, **Extract audio** puts its sound on a new audio clip directly below at the same frames and turns the video's own sound to 0% (bring it back with **Volume**).

### Record (voiceover)

**Audio › Record** opens the Voiceover panel with a big round button.

- The first time, the app asks for the microphone with a one-line reason. If you refuse, the panel says so and **Open settings** goes to the app's settings.
- Recording starts at the playhead. The video plays muted; turn **Hear video** on when you wear earphones.
- The clip and its waveform grow on the timeline as you speak, on a free audio track (a new one when needed). When you stop, the clip sits exactly where recording started, corrected for the microphone's input delay.
- A notification shows while the microphone is on, with **Stop**.
- If the phone runs out of space or another app takes the microphone, recording stops and everything recorded so far is kept.
- **Re-record** replaces the last take. Takes can be played, trimmed and deleted like any clip; all of it can be undone.
- Takes are saved as WAV files (lossless) inside the project folder and are included in `.vedit` files, so a backup keeps your voice.

## Audio effects (Milestone 4 Part B)

### Where the buttons are

Select any clip with sound (a video with sound, an audio clip or a voiceover). Its toolbar shows **Volume**, **Fade**, **Channels**, then **Voice effects** and **Audio effects**. ✓ closes a panel; every change is one undo step; split and duplicate keep the effects. The effects play in preview and in the export the same way, and starting playback in the middle of a clip sounds the same as the export there.

### Voice effects

A grid of tiles, 4 per row: **None**, **Chipmunk**, **Deep Voice**, **Monster**, **Robot**, **Telephone**, **Megaphone**, **Old Radio**, **Underwater**, **Echo**, **Small Room**, **Hall**, **Cave**. The chosen tile has a white outline. Tapping a tile applies it and plays the clip from the playhead so you hear it at once (the playhead goes back afterwards). Under the grid, the **Strength** ruler (0–100%, tap the value to type) sets how much of the effect you hear. **Reset** or **None** removes it.

### Audio effects

Tabs across the top; rulers work like Transform › Advanced: drag the ruler, or tap the value to type one; **Reset** sets the tab back; ✓ closes.

- **Equalizer**: **Bass** (180 Hz), **Middle** (1 kHz) and **Treble** (3.5 kHz), −12 to +12 dB, plus chips **Flat**, **Bass boost**, **Clear voice**, **Podcast**, **Treble boost**.
- **Pitch**: −12 to +12 semitones. The clip keeps its speed and length.
- **Reverb**: **Room**, **Hall** or **Church**, and **Amount**.
- **Echo**: **Delay** (50–1000 ms) and **Amount**.
- **Even out**: one ruler, 0–100%: quiet and loud parts come closer together (at 100% a 24 dB gap becomes about 5 dB); the level is made up automatically.
- **Ducking**: the switch **Lower other sounds while this plays** and **Amount** (−3 to −24 dB, default −12 dB). While this clip sounds, every other sound dips by the amount, and comes back in pauses longer than about a second. New voiceover takes have it on; everything else starts off. A muted or un-soloed clip ducks nothing.
- **Normalize**: measures the clip (ITU-R BS.1770) and sets its volume so it plays at −14 LUFS. It shows as a normal volume change (the new value is shown), which Undo takes back. Volume can't go above 1000%, so a very quiet clip may stay under −14 LUFS.

Reverb and echo ring out naturally after a clip ends (up to a few seconds), in preview and export.

### Master limiter

Always on at the output: no sample goes above −1 dBFS, smoothly, so loud mixes don't crackle.

## Video effects (Milestone 5 Part A)

The full list of the 52 effects, their settings and the rules they keep is in [EFFECTS.md](EFFECTS.md).

### Where the buttons are

- **Main toolbar › Effects:** the Effects panel replaces the timeline: search, bookmarks, group tabs and four moving
  tiles per row. A tile adds a purple effect clip at the playhead (3 s, or to the end of the clip under the playhead)
  and plays it; with that clip still selected, another tile replaces its effect. Long-press a tile to bookmark it. The
  check mark closes the panel.
- **Selected effect clip:** Replace, Adjust, Apply to, Split, Duplicate, Delete. Effect clips also trim, move, copy and
  drag like other clips.
  - **Adjust:** rulers (tap the value to type), colour swatches and option chips; Reset; check mark. The keyframe
    diamond in the control row keys every setting.
  - **Apply to:** All layers below, Main track only, One layer (chips for the layers below the Effects track).
- **Selected video or photo clip › Effects:** adds an effect clip over that clip, applied to its layer only.
- **Selected video or photo clip › Style** (FX-14): the Style panel replaces the timeline, with the **Video effects**
  tab: None and 20 moving tiles. A tile puts that effect on the clip (an effect clip spanning it, on its layer only),
  another replaces it, None removes it; sliders above the tiles set its strength and other numbers.
- **Selected video clip › Style › Body effects** (FX-15): 12 effects around the person (Neon Outline, Glow Aura,
  Shadow Clone, Colour Pop, Background Blur, Spotlight, Fire Edge, Sparkle Edge, Electric Edge, Hologram, Rainbow
  Body, Background Colour). The first one finds the person in the clip with the image segmentation model imported in
  AI Studio (a progress card while it runs); the clip keeps its whole picture, and the original file is not changed.
  A clip has at most one body effect and one video effect; None on each tab removes that one. Undo takes the effect
  and the person matte off together. Photos and freeze frames have no Body tab.
- **Arm and leg effects** (FX-16), the last eight tiles of **Body effects**: Lightning Hands, Fire Hands, Neon
  Skeleton, Light Trails, Energy Orb, Power Fists, Sparkle Steps and Laser Eyes. The first one on a clip tracks the
  person's 33 body points in every frame of the clip (up to 30 a second) with the MediaPipe Pose Landmarker imported
  in AI Studio (Heavy is the most accurate); a progress card shows while it runs, and the points are kept in a small
  file beside the project, so later arm and leg effects on that clip start at once. Frames where nobody is found get
  no effect. The tracking runs once: a clip made longer later has no effect where it wasn't tracked.
- **Effects** in the bottom navigation: Effects Studio, with Try on my video and Add to project.
- **Settings › Preview › Show preview speed:** frames per second in the preview's top-right corner.

## Colour (Milestone 5 Part C)

### Where the buttons are

- Main toolbar: **Filters** and **Adjust** add an Adjust clip over everything below and open the colour panel.
- Selected video or photo clip: **Filters**, **Adjust** and **Chroma key** work on that clip's layer only.
- Selected Adjust clip: **Adjust** reopens the colour panel. Selected Chroma key clip: **Adjust** opens its settings.

The colour panel's tabs (Filters, Adjust, HSL, Curves, Wheels, LUT), the hold-to-compare button and LUT import are
described in [COLOR.md](COLOR.md).

## Beats, Line up and track groups (Milestone 8 Part C)

- **Beats** (sound clip tools, one clip with sound selected): finds the beat of the clip's sound and puts a "Beat" marker on each beat it plays, one Undo step. With no steady beat, it says so and adds nothing.
- **Line up** (sound clip tools, two clips with sound selected, such as a video and a separate microphone recording): compares when sounds start in both and moves the audio-only clip (or the later one) with its linked clips so they play in step. Both must play at 1x. Without a clear match nothing moves.
- **Track groups** (track header menu): **Group with…** › a track puts them in one group, shown by a coloured edge on their headers. Lock, Hide, Mute and Solo on any track of a group act on all of them (Hide only on layers, Solo only on audio tracks). **Leave Group N** takes a track out.

## Stabilize, Track and Smart reframe (Milestone 8 Part D)

### Stabilize

Select a video clip, then **Stabilize** in its tools. Pick **Low**, **Medium** or **High**. The first time, the app measures the camera's shake in the part of the clip you use (a progress bar shows it; you can cancel). Stronger settings smooth more and zoom in more (11%, 19%, 32%) to hide the moving edges. **Off** removes it. The setting is kept with the clip; splitting keeps it, replacing or reversing the clip removes it.

### Track

Put an overlay (a text, sticker, photo or video on a track above) with its centre over the thing it should follow, at the moment it should start. Select the overlay and tap **Track**. The app follows that spot in the video below to the end of the overlay and adds position keyframes so the overlay moves with it. If the spot is covered or leaves the picture, the overlay stops there and the message says when. Undo removes the whole track in one step.

### Smart reframe

Import a face or object detection model in AI Studio first. Change the project's aspect ratio (for example to 9:16), select a video clip and tap **Smart reframe**. The clip fills the canvas and pans to keep the face (or main object) in view, as position keyframes you can still adjust.

## Highlights and Auto enhance (Milestone 8 Part E)

### Highlights

Select a video clip of at least 6 seconds and tap **Highlights**. The app listens to the clip's sound and watches how much the picture moves (a progress bar shows it). Then choose **Keep 15 s**, **Keep 30 s** or **Keep 60 s** (only lengths shorter than the clip are offered): the clip is cut down to its loudest, liveliest parts, back to back, with its sound. **Mark** adds a "Highlight" marker where each of those parts starts instead. Undo restores the clip. It picks lively moments; it does not know what is in the picture.

### Auto enhance

Select a video or photo clip and tap **Auto enhance**. The app looks at the picture (eight frames of a video) and sets gentle Exposure, Temperature, Tint, Contrast and Saturation on the clip's own Adjust clip. Open **Adjust** to see or change the values; Undo removes them. A picture that already looks balanced is left alone.
