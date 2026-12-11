# Export options (Milestone 6 Part B)

Everything the export sheet offers since 0.6.1-m6b, in the order the sheet shows it. Every export is drawn by the same code as the preview, at full size from the original files (never proxies).

## Make (EXP-13)

- **Video (MP4)**: picture and sound.
- **Sound only (M4A)**: the mix as AAC 192 kbps, 48 kHz stereo, in an MP4 audio file.
- **Sound only (WAV)**: the mix as 16-bit PCM, 48 kHz stereo, lossless. A WAV file holds at most 4 GB (about 6 hours); longer sound is refused with that reason.

Sound only uses the same mixer, effects and loudness setting as a video export. Saved to the gallery, sound goes to **Music/VEDIT Studio**, videos to **Movies/VEDIT Studio**.

## Part (EXP-12)

- **Whole timeline** (default).
- **In to out**: from the in point to the out point set on the timeline. With only one of them, the other end is the start or the end of the timeline.
- **Selected clips**: from the start of the first selected clip to the end of the last one. Everything on other tracks in that span is included, as in the preview.

The sheet shows the span ("0:02.00 to 0:05.00 (3.0 s)"). A range with no marks, no selection or no length is refused with what to do instead.

## Codec (EXP-08) and the encoder's limits (EXP-10)

- **H.264**: plays everywhere.
- **HEVC (H.265)**: about 60% of H.264's bitrate for the same quality, so smaller files. Older phones, TVs and some apps can't play it.

A codec, resolution or frame rate this phone can't encode is shown disabled with the encoder's own reason, read from the phone at run time. Before you export, the sheet names the encoder it will use and its limits, for example "Encoder: c2.mtk.hevc.encoder (hardware), up to 3840×2176; up to 60 fps at 1920×1080". The default codec is set in **Settings › Export defaults › Codec**.

## Queue (EXP-14)

While an export runs, the sheet's button says **Add to queue**: the export waits and starts by itself when the one before ends, in the same background job (it keeps going with the screen off). **Waiting to export** lists the queue with **Remove**. Cancel stops the running export only; the next one then starts.

## History (EXP-11)

**Export history** at the bottom of the sheet lists this project's last exports (newest first, the last 10 shown, 100 kept for all projects): name, when, what was made, the size and time taken, or why it failed or that it was cancelled. Saved ones have **Open** and **Share**. **Remove from list** removes the entry only, never the file. The list is kept in the app's storage and written atomically.

# Copy media into project (MED-16)

Editor › project menu (⋮) › **Copy media into project** copies every picked file the project uses into the project's own folder, so the project keeps working after the originals are moved or deleted. The originals are only read, never changed. Free space is checked first (the media's size plus 256 MB kept free). Each file is copied to a temporary file, synced, checked against the size it had when imported, then put in place; only then does the project use the copy. Progress shows over the preview ("Copying media 2 of 5 · 45%"); the menu item becomes **Stop copying media**. Files copied before a stop or a failure stay copied.

Copies take space in the app's storage and are deleted with the project. A duplicated project gets its own copies. `.vedit` files never carry media, so a project imported from one uses the copies only if they are still on this phone.
