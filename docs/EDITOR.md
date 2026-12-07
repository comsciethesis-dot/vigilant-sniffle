# The editor (Milestone 2 Part A)

The editor opens in landscape. Part A edits the timeline and shows still frames; playback, audio and export come in Part B.

## Opening a project

- Tap a project on the **Projects** screen, or use the **Editor** tab to resume the project you opened last.
- With no projects, the Editor tab says so and offers **Go to Projects**.
- The **⚙ (sliders)** button at the top left opens the project's media, settings and backups. **Back** returns to the editor.

## Screen layout

| Area | What it does |
|---|---|
| Top left | Project name and save state, then the **Media** list: **Import media**, and **+** to add an item at the playhead |
| Top centre | The frame under the playhead, with its timecode (H:MM:SS:FF) |
| Top right | Undo, Redo, **Snap**, **Ripple**, **+Video** and **+Audio** tracks, **−1 fr** and **+1 fr**, **Marker** |
| Middle bar | What is selected, and the actions for it |
| Bottom | Track headers and the timeline |

## The timeline

- **Playhead:** the red line stays in the middle. Drag the timeline left or right to move through time; it settles on the start of a frame. Tap the ruler to jump there.
- **Zoom:** pinch.
- **Scroll tracks:** drag up or down.
- **Select:** tap a clip. Long-press adds or removes clips from the selection. Tap empty space to clear it.
  - A video and its sound are **linked**: selecting, moving, trimming, splitting or deleting one does the same to the other. The linked partner shows a dashed outline.
- **Move:** drag a *selected* clip. Dragging an unselected clip scrolls instead, so clips don't move by accident.
  - Drop on another track of the same kind to change tracks.
  - A move onto another clip is refused, with the reason.
- **Trim:** drag the yellow handles at the ends of a selected clip. Clips can't be trimmed past the start or end of their file.
- **Snap** (on by default): clip edges, the playhead, markers and in/out points pull dragged edges within about 12 dp.
- **Ripple** (off by default):
  - Trimming and **Ripple delete** move the later clips on the same tracks, so gaps stay the same.
  - Clips linked to those later clips move with them.
  - If keeping them together would overlap another clip, the edit is refused and the message says why.

## The selection bar

| Button | Shown | What it does |
|---|---|---|
| Split | always | Splits the selected clips, or every clip under the playhead if nothing is selected |
| Delete | clips selected | Removes the clips and leaves a gap |
| Ripple delete | clips selected | Removes the clips and closes the gap |
| Duplicate | clips selected | Puts a copy right after the selection |
| Copy | clips selected | Copies the clips |
| Paste | something copied | Pastes at the playhead: on the original track if there's room, else another track, else a new one |
| Unlink / Link | linked clips / two or more clips | Unlinks a video from its sound, or links the selected clips |
| Duration | a photo selected | Sets the photo's length in seconds (at most 3600) |
| Name marker, Delete marker | a marker selected | Tap a marker on the ruler to select it |
| Prev edit, Next edit | always | Jump to the previous or next clip edge, marker or the start |
| Set in, Set out, Clear in/out | always | Mark a range at the playhead |

## Tracks

- **Track name:** tap it for **Rename**, **Move up**, **Move down** and **Delete track**. Deleting a track with clips asks first; Undo brings it back.
- **Lock** blocks every edit to the track's clips. Trying one shows the reason.
- **Hide** (video tracks) removes the track from the preview.
- **Mute** (audio tracks) is saved now and silences the track once playback arrives in Part B.

## Preview

- The preview shows the real frame of the topmost visible clip under the playhead, a moment after you stop scrolling. A spinner shows while it loads.
- When there is no frame, it says why:
  - nothing is under the playhead,
  - the file is missing (relink it in the project's Media),
  - or the device can't decode that frame (the decoder's reason is shown).
- HDR videos are shown without tone mapping, with a note saying so.

## Saving and undo

- Every edit is saved automatically: a moment after you stop, on a timer, and when the app goes to the background. The top left shows "Unsaved changes…", "Saving…", then "Saved" (or "All changes saved" when nothing has been edited since opening).
- Undo and Redo keep the last 200 edits of the open project. Closing the project clears them.
- Changing the project's frame rate also clears them, because every clip moves to the nearest frame of the new rate.
- Your media files are never changed: clips only refer to them.
