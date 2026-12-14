# User guide

Everything VEDIT Studio does, by task. Each link goes to the section that explains it. The app works fully offline.

## Getting started

- Install and update without losing projects, and what each permission is for: [INSTALL.md](INSTALL.md).
- Projects screen: create, open, rename, duplicate, delete, export and import `.vedit` files: [EDITOR.md › Opening a project](EDITOR.md#opening-a-project) and [EDITOR.md › New project](EDITOR.md#new-project-part-d) (shape, or start with a colour clip).

## Editing

- Screen layout, toolbar levels and clip tools: [EDITOR.md › Screen layout](EDITOR.md#screen-layout-top-to-bottom), [Bottom toolbar](EDITOR.md#bottom-toolbar).
- Timeline gestures, tracks, snapping, playback, saving and undo: [EDITOR.md › The timeline](EDITOR.md#the-timeline), [Tracks](EDITOR.md#tracks), [Preview and playback](EDITOR.md#preview-and-playback), [Saving and undo](EDITOR.md#saving-and-undo).
- Transform, crop, masks, blend, speed: [EDITOR.md › Look, overlays and speed](EDITOR.md#look-overlays-and-speed-milestone-3-part-a).
- Keyframes: [EDITOR.md › Keyframes](EDITOR.md#keyframes-milestone-3-part-c).
- Large font sizes and TalkBack: [EDITOR.md › Large font sizes and TalkBack](EDITOR.md#large-font-sizes-and-talkback).

## Text, effects and colour

- Text, subtitles and the text sheet: [EDITOR.md › Text and subtitles](EDITOR.md#text-and-subtitles-milestone-3-part-b-sheet-in-part-b2).
- Text animations: [TEXT_ANIMATIONS.md](TEXT_ANIMATIONS.md).
- Video effects and Effects Studio, and a clip's Style tab (video effects, body effects, arm and leg effects): [EFFECTS.md](EFFECTS.md).
- Transitions: [TRANSITIONS.md](TRANSITIONS.md).
- Filters, Adjust, LUTs and chroma key: [COLOR.md](COLOR.md).

## Audio

- Volume, fades, channels, extract audio, voiceover: [EDITOR.md › Audio](EDITOR.md#audio-milestone-4-part-a).
- Voice and audio effects, master limiter: [EDITOR.md › Audio effects](EDITOR.md#audio-effects-milestone-4-part-b).

## AI (on the phone)

- Importing models, AI Studio, captions, voice, background removal: [AI.md](AI.md).
- Beats, Line up, scenes and track groups: [EDITOR.md › Beats, Line up and track groups](EDITOR.md#beats-line-up-and-track-groups-milestone-8-part-c).
- Stabilize, Track, Smart reframe: [EDITOR.md › Stabilize, Track and Smart reframe](EDITOR.md#stabilize-track-and-smart-reframe-milestone-8-part-d).
- Highlights and Auto enhance: [EDITOR.md › Highlights and Auto enhance](EDITOR.md#highlights-and-auto-enhance-milestone-8-part-e).

## Preview speed and export

- Proxies, preview quality and heat: [PERFORMANCE.md](PERFORMANCE.md).
- Export sheet: format, sound only, parts, codec, queue and history: [EDITOR.md › Export](EDITOR.md#export) and [EXPORT.md](EXPORT.md).
- Measuring the phone: [BENCHMARK.md](BENCHMARK.md).

## Settings

**Settings** (bottom navigation) holds: new-project defaults, export defaults, saving and backups (how many backups to keep), a backup folder that mirrors every backup outside the app, preview options, AI, appearance, storage (cache, thumbnails, proxies), diagnostics (export or clear the local log) and About (version, and the open-source licences of every library in the app). **Device capabilities** shows the codecs, memory and thermal state the app measured on this phone.

## When something goes wrong

- Every failure shows a message with the real reason. Media that can't be read is marked missing; relink it from the project's media list.
- After a crash, the app offers the newest valid save on the next launch.
- **Settings › Diagnostics › Export log file** saves the local log as a text file you can share yourself.
