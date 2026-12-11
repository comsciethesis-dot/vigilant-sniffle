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

Settings › AI › **When a model comes in two sizes** picks between the small (int8) files and full-precision ones for future imports.

## Each model's card

Name, family, number of files, size, where it runs (CPU), memory (estimated until the first load, then measured), the start of its checksum and the result of the last load.

- **Check it loads**: loads it again and measures time and memory.
- **Check files**: re-reads every file and compares its SHA-256 with the one recorded at import.
- **Use this one**: when several models do the same task, the one the tools use (otherwise the newest).
- **Rename**, **Remove** (frees the space).

## How it runs

Models run in a separate background process with a notification and **Cancel**, one job at a time. Only one large model (48 MB or more) is loaded at a time; models are unloaded when Android needs memory. A model is refused when it would need more than half the phone's RAM, or more than is free at the moment (with 512 MB left for everything else). If a model makes the AI process stop, the editor keeps running, the job reports it, and the model's card says the last load didn't finish.

Speech models run on the CPU with 2, 4 or 6 threads (Settings › AI). Their library can't tell when a faster path falls back to the CPU, so no other choice is offered.
