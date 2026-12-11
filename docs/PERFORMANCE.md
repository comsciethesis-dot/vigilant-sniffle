# Preview performance (Milestone 6 Part A)

How VEDIT Studio keeps the editor's preview smooth on large videos, and what the owner can change. Exports are never affected by anything on this page: they always decode the original files at full size.

## Proxies (PRV-08)

A proxy is a smaller copy of a large video, made only for the preview. It holds every frame of the original with the same timing and orientation, so cuts, trims, transitions, keyframes and speed changes look and land exactly as with the original. The sound always comes from the original.

- **Settings › Preview › Proxies**
  - **Automatic** (default): a video on the timeline gets a proxy when it is larger than the proxy size and playing it takes more than a quarter of what this phone's decoders can do together (measured on the phone, not assumed). On the GT 50 Pro that means 4K videos (60 fps and 30 fps); 1080p 60 fps does not need one.
  - **Only when I ask**: open the editor's project menu (⋮) › **Make proxies for a smooth preview**. Every video on the timeline larger than the proxy size gets one.
  - **Off**: proxies are never made or used.
- **Proxy size**: 540p, 720p (default) or 1080p.
- Proxies are made in the background, one at a time, with a notification that shows progress and has **Cancel**. They wait while an export runs, pause when the phone is hot, and refuse to start without enough free space (the message gives the numbers).
- The preview switches to each proxy as soon as it is finished. The small label "Making proxy · 45%" over the preview shows progress.
- Proxy files are stored in the app's own storage, shared by every project that uses the same video. **Settings › Preview** shows how much space they use and has **Delete proxy files**; they are made again when needed.
- A proxy that can't be read is skipped and the original is used.

## Preview resolution (PRV-07)

**Settings › Preview › Preview resolution**:

- **Auto** (default): the preview composes frames at full size. While playing, if frames are dropped because composing (effects, transitions, layers) takes too long, it composes one step smaller (75%, 50%, 35%), and goes back up after 4 seconds without drops. Paused frames are always full size.
- **Full**, **Half**, **Third**: a fixed size.

## Rendering status (PRV-10)

**Settings › Show preview speed** puts a label in the corner of the preview: frames per second while playing, the composing size when below 100%, how many pictures come from proxies, and frames dropped in the last second. It is never drawn into an export.

## Heat (DEV-06)

The app reads the phone's thermal status and its 10-second forecast.

| Level | When | Preview | Export and proxies |
|---|---|---|---|
| Normal | | full | full speed |
| Warm | MODERATE, or the forecast says throttling is near | at most 75% while playing | about 20% slower (they rest a quarter of each frame's work) |
| Hot | SEVERE | at most 50% while playing | pause until the phone is back to MODERATE |
| Critical | CRITICAL or above | playback stops | pause |

A badge over the preview and a message say when the level changes; the export sheet and notification say when an export runs slower or is paused.

## Hardware acceleration (SET-05)

**Settings › Preview › Hardware acceleration** is on by default. Off makes the app use software (CPU) video decoders and encoders only. That is slower, and some sizes may be refused (the GT 50 Pro's software encoders stop at 1808 pixels, so a 1080p export needs hardware); the message then names this setting.

## Memory (DEV-05, QA-04)

When Android reports low memory, the preview drops its decoders, picture and text textures and effect buffers; the next frame decodes again and looks the same (checked by `PerformanceRenderTest.memoryTrimsBetweenFramesChangeNothing`).
