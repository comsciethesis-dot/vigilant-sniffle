# Benchmark on the GT 50 Pro (QA-05) and the large-file test (QA-03)

Both are run by the owner on the phone: the emulator can't decode or encode 4K, and CI has no phone. Fill in the template and paste it into the thread; the numbers go into FEATURES.md with the date.

## Before you start

- Install the latest `debug-latest` APK. Settings › Show preview speed: on.
- Phone at room temperature, charging off, battery above 50%, no other apps exporting.
- Note the version from Settings › About.

## QA-03: 10-minute 4K source

1. Import one 10-minute 4K (3840×2160) video from the camera (30 or 60 fps).
2. Put it on the timeline. Wait for the proxy if Proxies is on Automatic.
3. Play from the start for 1 minute. Note the preview label (fps, size, drops).
4. Scrub across the whole clip; tap 10 points. Note any frame that takes more than a second to show.
5. Export the whole timeline at 4K, project frame rate, Auto quality, H.264. Note the time, the file size, and whether it slowed or paused for heat.
6. Play the export in the gallery: check the start, the middle and the last 10 seconds for picture and sound in sync.

## QA-05: report template

```
VEDIT Studio benchmark, GT 50 Pro
Version:                Date:            Room temperature:
Proxy setting:          Preview resolution:

Preview (Show preview speed label)
- 1080p 30 fps, 1 clip, playing:            fps ___ size ___ drops/s ___
- 4K 60 fps, 1 clip, playing:               fps ___ size ___ drops/s ___ proxied ___
- 4K 60 fps, transition between 2 clips:    fps ___ size ___ drops/s ___
- 3 layers (video + PIP + title):           fps ___ size ___ drops/s ___
- 5 effects stacked on 1080p:               fps ___ size ___ drops/s ___

Proxy making
- 1 minute of 4K 60 fps at 720p:            time ___ file size ___

Export (1 minute of timeline, Auto quality)
- 1080p 30 fps H.264:                       time ___ size ___ encoder ___
- 1080p 30 fps HEVC:                        time ___ size ___ encoder ___
- 4K 30 fps H.264:                          time ___ size ___ slowed/paused for heat? ___
- 4K 60 fps H.264:                          time ___ size ___
- Sound only M4A / WAV:                     time ___ / ___

QA-03 (10-minute 4K source)
- Preview fps / drops while playing:        ___
- Slowest scrub point:                      ___ s
- 4K export: time ___ size ___ heat ___
- Sync at end of export (by eye/ear):       ___

Problems seen:
```
