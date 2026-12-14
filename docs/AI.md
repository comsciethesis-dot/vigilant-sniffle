# AI Studio and models (Milestone 7)

Everything runs on the phone. The app has no internet permission and never downloads a model: you bring the files.

## Importing a model

AI Studio (bottom navigation, **AI**) › **Import model**, then pick either:

- a sherpa-onnx model archive as you downloaded it (`.tar.bz2`, `.tar.gz`, `.tar` or `.zip`), keeping its original name, or
- all of a model's files together (for example `encoder.onnx`, `decoder.onnx`, `joiner.onnx`, `tokens.txt`), or a single-file model such as `silero_vad.onnx`.

The app unpacks it, works out what it is, keeps only the files the model needs (test recordings, notes and the second copy of files that come in two precisions are left out), and loads it once to check that it works. That first load is measured: the card then shows the load time and the memory it really uses. A model that doesn't load is not kept, and the message says why. The file you picked is never changed.

Supported:

| Task | Models |
|---|---|
| Voice activity | Silero VAD, TEN VAD |
| Noise reduction | GTCRN, DPDFNet |
| Speech to text | Whisper, Moonshine, SenseVoice, Paraformer, NeMo CTC, Zipformer (offline transducer or CTC). Streaming (live) models are refused. |
| Text to speech | Piper (VITS), Kokoro, Kitten |
| Subject segmentation (background removal) | MediaPipe image segmenters (`.tflite`): Selfie segmenter, Selfie multiclass, DeepLab v3, Hair segmenter |
| Face detection | MediaPipe BlazeFace (`.tflite`) |
| Object detection | MediaPipe object detectors (`.tflite`), for example EfficientDet-Lite |
| Body pose (arm and leg effects) | MediaPipe Pose Landmarker bundle (`.task`): `pose_landmarker_lite`, `_full` or `_heavy` (Heavy is the most accurate, about 30 MB) |

Picture models are single MediaPipe `.tflite` files from MediaPipe's model pages. The app recognises them by what is inside the file (MediaPipe writes its own metadata into them), so a renamed file still works. The Pose Landmarker is the one model imported as its `.task` bundle (MediaPipe needs it whole): the app recognises it by the two models inside it and keeps the file as it is. Any other `.task` bundle is refused with a note to import its `.tflite` instead.

Settings › AI › **When a model comes in two sizes** picks between the small (int8) files and full-precision ones for future imports.

### Bigger Whisper models

Every Whisper size from sherpa-onnx's releases imports the same way: tiny, base, small, medium, large (v1, v2, v3) and turbo, each as its `sherpa-onnx-whisper-<size>.tar.bz2`. Bigger is more accurate (it matters most for songs and for languages other than English) but slower and heavier, because speech models run on the phone's processor:

| Size | What to expect |
|---|---|
| tiny, base | Fast; rough on singing and on Filipino. |
| small | A good step up; still quick enough for a few minutes of video. |
| medium | Better again; captions can take longer than the clip itself. |
| large, turbo | The most accurate; captions can take several times the clip's length, and the phone may get warm. |

With full-precision files, large and turbo come with a `.weights` file beside each `.onnx`, which is kept; they need far more memory, and a model that needs more than half of the phone's RAM is refused with the reason. After importing a medium or large model, the import message says how slow it will be. The newest speech-to-text model is used for captions unless another was chosen; to switch, tap **Use this one** on a model's card. Try a big model on a short clip first.

## Each model's card

Name, family, number of files, size, where it runs (CPU or GPU), memory (estimated until the first load, then measured), the start of its checksum and the result of the last load.

- **Check it loads**: loads it again and measures time and memory.
- **Check files**: re-reads every file and compares its SHA-256 with the one recorded at import.
- **Use this one**: when several models do the same task, the one the tools use (otherwise the newest).
- **Runs on CPU / GPU** (picture models only): switching to the GPU loads the model there and runs it once on a test picture; only if that works is the choice kept. Otherwise the model stays on the CPU and the card says why.
- **Try on a photo** (face and object detectors): pick a photo and see what the model finds, with a box around each find and its score.
- **Rename**, **Remove** (frees the space).

## How it runs

Models run in a separate background process with a notification and **Cancel**, one job at a time. Only one large model (48 MB or more) is loaded at a time; models are unloaded when Android needs memory. A model is refused when it would need more than half the phone's RAM, or more than is free at the moment (with 512 MB left for everything else). If a model makes the AI process stop, the editor keeps running, the job reports it, and the model's card says the last load didn't finish.

Speech models run on the CPU with 2, 4 or 6 threads (Settings › AI). Their library can't tell when a faster path falls back to the CPU, so no other choice is offered. Picture models run with MediaPipe on the CPU by default, or on the GPU when the check above passes; MediaPipe reports a GPU failure instead of falling back quietly.

## AI tools in the editor (Part B)

Each tool appears only when the models it needs are imported. While it runs, a strip over the preview shows what it is doing and how far it is, with **Cancel**; the result is one edit, so **Undo** takes it back.

Select a clip with sound (a video with sound, or an audio clip):

- **Auto captions** (needs a speech-to-text model and a voice activity model): the speech becomes captions on a new subtitle track named "Captions", cut into short lines (at most 42 characters or 5 seconds). Where the model gives word times, the word-by-word caption animations follow the voice; otherwise the times are estimated from the letters (the sherpa-onnx Whisper downloads give none). With a multilingual Whisper, **Auto captions** first shows the languages: **Auto** uses the language heard in the longest stretch of speech for every stretch (so a short line is not written in another language); **Filipino**, **English** and the others make the model write in that language. The last one used is marked next time. With other models it starts at once. Then music and noise tags such as "[Music]" and words the model repeats over and over are left out. Small models do poorly on singing over music: expect wrong words on songs, and see Bigger Whisper models above. Captions that would overlap go on a second track. Edit, restyle or export them as SRT like any subtitles.
- **Cut pauses** (needs a voice activity model): finds the pauses and shows them as a suggestion before anything changes: choose the shortest pause to cut (0.4, 0.7, 1 or 2 s) and the bar shows how many pauses and how many seconds that is; **Cut** removes them and closes the gaps, together with the clip's linked picture or sound. A little silence (0.15 s) is kept at each side so words aren't clipped.
- **Reduce noise** (needs a noise reduction model): makes a cleaned copy of the clip's sound as a new WAV in the project's recordings folder, puts it under the clip, linked to it, and mutes the original clip's sound (its volume goes to 0; volume keyframes move to the copy). The original file is never changed.

Select a text clip or a caption:

- **Read aloud** (needs a text-to-speech model): the words are spoken by the model into a WAV and added on an audio track where the text starts, like a voiceover.

Select a photo clip:

- **Remove background** (needs a subject segmentation model): the photo's subject is cut out by the model into a transparent PNG in the project's folder (at the photo's size, up to 4096 pixels on the longer side), and the clip shows the cut-out instead of the photo, with its position, size, effects and keyframes unchanged. Whatever is below the clip on the timeline (or the background colour) shows through. The original photo is never changed; **Undo** brings it back. If the model finds no subject (for example a selfie model on a landscape), it says so and nothing changes. The model's outline is cleaned up before it is used: faint leftovers of the old background and small stray specks are removed, and the edge is snapped to the outline in the picture itself (hair, shirt, hands) instead of the model's coarse grid.

Select a video clip (Milestone 8 Part A):

- **Remove background** (same model): every frame of the part of the video the clip shows goes through the model, with progress and **Cancel** over the preview. The result is a new video in the project's folder whose frames carry the picture and its transparency side by side; the clip shows it with the same start, length, speed and look, and the clip's sound keeps playing from the original file. Whatever is below the clip shows through, in the preview and in exports alike. The original video is never changed; **Undo** brings it back. The same edge clean-up runs on every frame, and the outline is steadied from one frame to the next so edges don't shimmer, while real movement is followed at once. Long clips take a while (each frame is analysed); HDR videos are refused with that reason. A model made for people (the selfie model) keeps people only.
