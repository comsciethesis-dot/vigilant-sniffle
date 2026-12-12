# DEPENDENCIES.md

Every third-party dependency, pinned in `gradle/libs.versions.toml` at Milestone 1 setup (2026-12-06). None of them are upgraded mid-milestone.

## Build tooling

| Dependency | Version | License | Why |
|---|---|---|---|
| Gradle (wrapper) | 9.9.3 | Apache-2.0 | Build system |
| Android Gradle Plugin | 9.5.3 | Apache-2.0 | Android builds; also provides Kotlin compilation (built-in Kotlin) |
| Kotlin (compose, serialization, jvm plugins) | 2.4.21 | Apache-2.0 | Language. Pinned below 2.5 because of Hilt (see DECISIONS.md) |
| KSP | 2.3.15 | Apache-2.0 | Annotation processing for Room and Hilt (no kapt) |
| Room Gradle plugin | 2.8.5 | Apache-2.0 | Exports the Room schema to `core/data/schemas` |

## Runtime libraries

| Dependency | Version | License | Why |
|---|---|---|---|
| kotlinx-coroutines-core / -android | 1.11.0 | Apache-2.0 | Async work and Flow |
| kotlinx-serialization-json | 1.13.0 | Apache-2.0 | `project.json` manifest |
| Hilt (`hilt-android`, `hilt-compiler`) | 2.61 | Apache-2.0 | Dependency injection |
| `javax.inject` | 1 | Apache-2.0 | `@Inject` in pure-Kotlin modules |
| AndroidX Hilt lifecycle-viewmodel-compose | 1.4.0 | Apache-2.0 | `hiltViewModel()` in Compose |
| AndroidX Core KTX | 1.19.1 | Apache-2.0 | Kotlin extensions |
| AndroidX Activity Compose | 1.13.0 | Apache-2.0 | Compose host activity, SAF result contracts |
| AndroidX Navigation Compose | 2.10.2 | Apache-2.0 | Screen navigation |
| AndroidX Lifecycle (runtime-compose, viewmodel-compose) | 2.11.1 | Apache-2.0 | ViewModels, lifecycle-aware state |
| Compose BOM | 2026.12.00 | Apache-2.0 | UI, graphics, Material 3, tooling |
| Compose Material Icons Extended | 1.7.8 | Apache-2.0 | Icon set; no longer in the BOM, so pinned to its last release |
| Room (runtime, ktx, compiler) | 2.8.5 | Apache-2.0 | Project index for lists and search |
| DataStore Preferences | 1.3.0 | Apache-2.0 | App settings |
| Media3 ExoPlayer + UI | 1.11.1 | Apache-2.0 | Single-file preview in the media library only |
| AndroidX DocumentFile | 1.1.0 | Apache-2.0 | Writing to the user-chosen backup mirror folder (SAF tree) |
| AndroidX ExifInterface | 1.4.2 | Apache-2.0 | Image rotation when probing photos |

Milestone 2 Part B (playback) adds no third-party library. `:engine:render` and `:engine:audio` use only the Android platform (MediaExtractor, MediaCodec, MediaCodecList, SurfaceTexture, EGL14/GLES30, ImageDecoder, AudioTrack) and kotlinx.coroutines, which was already a dependency.

## Test-only

| Dependency | Version | License | Why |
|---|---|---|---|
| JUnit 4 | 4.13.2 | EPL-1.0 | Unit and instrumented tests |
| kotlinx-coroutines-test | 1.11.0 | Apache-2.0 | Testing coroutines |
| AndroidX Test core / runner / ext-junit | 1.7.0 / 1.7.0 / 1.3.0 | Apache-2.0 | Instrumented tests; `core` and `ext-junit` also in the editor's JVM UI test |
| Robolectric | 4.18.1 | MIT | Added in M2 Part A (2026-12-07); used by `:feature:projects` tests from Part D. Runs the editor and projects screens on the JVM with native graphics, so real touches can be tested without an emulator (this container has no KVM, and the CI emulator job is manual) |
| Compose UI test (`ui-test-junit4`, `ui-test-manifest`) | from Compose BOM 2026.12.00 | Apache-2.0 | Added in M2 Part A. Drives the editor screen in the Robolectric test: taps, swipes, long-press, pinch, screenshots |

## No new library in M2 Part C

Export uses only platform APIs (MediaCodec, MediaMuxer, EGL, foreground service). The high-quality resampler for export is our own Kaiser-windowed sinc in `:engine:audio` (`SincResampler`, DECISIONS.md 2026-12-08), not a library.

## CI (GitHub Actions)

`actions/checkout@v4`, `actions/setup-java@v4`, `gradle/actions/setup-gradle@v4`, `actions/upload-artifact@v4`, `reactivecircus/android-emulator-runner@v2` (instrumented tests). All are MIT-licensed. The release is published with the preinstalled `gh` CLI.

## Manifest permissions removed

- **Media3 ExoPlayer** declares `android.permission.ACCESS_NETWORK_STATE` (and, through its network data sources, may pull in `INTERNET`). Both are removed in `app/src/main/AndroidManifest.xml` with `tools:node="remove"`. Media3's `NetworkTypeObserver` catches the resulting `SecurityException`, and playback only uses `content://` URIs. The build check (`verify<Variant>ManifestPolicy`) and the CI aapt2 check confirm that neither permission is in the merged manifest.

## Milestone 3 Part A

No new dependency. WSOLA time-stretch, blend modes, blur and auto-crop are our own code; the toolbar icons come from the existing Material icons dependency.

## Milestone 3 Part B

No new library. Text layout is Android's own `StaticLayout`; SRT reading and writing is our own code.

**Robolectric in `:engine:render` tests (test-only, same version 4.18.1):** runs the real Android text stack on the JVM for the text layout tests (`TextLayoutTest`).

### Bundled fonts

Shipped in `engine/render/src/main/assets/fonts/`, each with its licence text next to it. All are SIL Open Font License 1.1, from the Google Fonts repository (`github.com/google/fonts`, `ofl/` folder). The OFL lets us bundle them in the app; they are not sold on their own and keep their names.

| Font | Files | Licence file | Size | SHA-256 (first 16) | Why |
|---|---|---|---|---|---|
| Lato | Lato-Regular.ttf, Lato-Bold.ttf | OFL-lato.txt | 656,568 / 656,544 B | d636e4683231f931 / 8a0aace75d33794e | Default text and subtitle font: clean, readable, with a real bold |
| Anton | Anton-Regular.ttf | OFL-anton.txt | 170,812 B | a4ba3a92350ebb03 | Condensed headline |
| Bebas Neue | BebasNeue-Regular.ttf | OFL-bebasneue.txt | 61,400 B | 08e4623805102d81 | All-caps title |
| Abril Fatface | AbrilFatface-Regular.ttf | OFL-abrilfatface.txt | 67,364 B | 5971d4a3758a922a | Display serif |
| Pacifico | Pacifico-Regular.ttf | OFL-pacifico.txt | 329,380 B | 5b6c0d5334a7bf77 | Script / handwriting |
| Space Mono | SpaceMono-Regular.ttf, SpaceMono-Bold.ttf | OFL-spacemono.txt | 99,356 / 98,232 B | 95837e182baeeada / 405e73d41afb7e59 | Monospace |

Emoji and scripts these fonts lack come from the phone's own system fonts (fallback to `sans-serif`, which includes Noto Color Emoji); nothing is downloaded.

**Milestone 3 Part B2:** no new dependencies. Saved text styles use kotlinx.serialization JSON, already on the classpath through `:core:model`; the text sheet uses Compose Foundation and Material 3 components already pinned.

**Milestone 3 Part C:** no new dependencies. Keyframe easing and Bézier curves are plain Kotlin in `:core:model`; the drag-and-drop animations use Compose `Animatable` and haptics from Compose UI, already pinned through the Compose BOM.

**Milestone 4 Part B:** no new dependencies. Equalizer, compressor (Even out), master limiter, pitch shift, echo, reverb, ducking, voice effects and the ITU-R BS.1770 loudness meter are our own Kotlin in `:engine:audio`. The reverb follows the published layout of Jezar's Freeverb, which is public domain; no Freeverb code was copied (no GPL code involved).

## Milestone 7 (offline AI), pinned 2026-12-11

| Dependency | Version | License | Why |
|---|---|---|---|
| sherpa-onnx Android AAR (`com.k2fsa.sherpa.onnx:sherpa-onnx`) | 2.0.4 | Apache-2.0 (bundles ONNX Runtime, MIT) | Speech to text, voice activity, text to speech, noise reduction (CLAUDE.md "AI"). From its GitHub release `v2.0.4/sherpa-onnx-2.0.4.aar`, SHA-256 `1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc`, checked by `:ai:speech` before every build. Its manifest requests no permissions. Only arm64-v8a goes into the app's APK. |
| Apache Commons Compress | 1.28.0 | Apache-2.0 | Unpacking model archives (`.tar.bz2`, `.tar.gz`, `.tar`) in `:core:project`. Brings commons-io 2.x and commons-lang3 3.x (Apache-2.0). |

AI test models (CI only, never in the app): Silero VAD, GTCRN and Moonshine tiny (int8) from sherpa-onnx's releases, checked by SHA-256 in the workflow.

### Milestone 7 Part C, pinned 2026-12-12

| Dependency | Version | License | Why |
|---|---|---|---|
| MediaPipe Tasks vision (`com.google.mediapipe:tasks-vision`) | 1.3.0 | Apache-2.0 | Background removal (ImageSegmenter), face and object detection (CLAUDE.md "AI"), in `:ai:vision`. Brings `tasks-core` 1.3.0 (native MediaPipe and TensorFlow Lite runtime), `litertlm-android`, Flogger, Guava, protobuf-javalite (all Apache-2.0 or BSD-3). Their manifests request no permissions. |
| Google datatransport (`transport-api`, `transport-runtime`, `transport-backend-cct`) | 3.x, via MediaPipe | Apache-2.0 | Not wanted: MediaPipe's usage-logging path. `transport-backend-cct` asks for INTERNET and ACCESS_NETWORK_STATE; the app manifest removes both with `tools:node="remove"` (CLAUDE.md rule 5), so it can't send anything. Left in because MediaPipe's classes reference it. |

AI test files (CI only, never in the app): `selfie_segmenter.tflite`, `blaze_face_short_range.tflite`, `efficientdet_lite0.tflite` (int8) from MediaPipe's model storage, and the test photos `portrait.jpg` and `cats_and_dogs.jpg` from MediaPipe's test assets, each checked by SHA-256 in the workflow.


## Licences (QA-07, Milestone 9 Part B)

Reviewed 2026-12-12. Every library that goes into the APK (Gradle's `debugRuntimeClasspath` of `:app`, including transitive ones) is listed in [`feature/settings/src/main/assets/licences/libraries.tsv`](feature/settings/src/main/assets/licences/libraries.tsv) with its licence. That file is the single list:

- The app shows it in **Settings › About › Open-source licences**, with the full text of each licence (from the SPDX licence list) and the copyright notice that MIT and BSD require, plus the bundled fonts' OFL files.
- CI runs `:app:dependencies --configuration debugRuntimeClasspath` on every push and `.github/scripts/check_licences.py` fails the build if any library has no row. The full table of libraries, versions and licences is in each run's summary.

Result of the review (CI run 49033265008: 195 libraries in `debugRuntimeClasspath`): 191 are under Apache-2.0, one under BSD-3-Clause (protobuf-javalite), the Checker Framework annotations under MIT, sherpa-onnx under Apache-2.0 with ONNX Runtime inside it under MIT, and the fonts under OFL-1.1. `checker-compat-qual` 2.5.3 (annotations only) is offered under either GPL-2.0 with the Classpath exception or MIT; it is used under MIT. All allow use and redistribution in a personal app; nothing in the APK is used under a copyleft licence. The first run found four libraries without a row (Okio, Commons Codec, Jakarta Inject, and the dual licence above), each checked against its Maven POM and added; the check had also passed despite them because the step lacked `pipefail`, now fixed. Test-only libraries (JUnit under EPL-1.0, Robolectric under MIT, and the rest above) are not in the APK. CI-only test models are downloaded by the workflow and never shipped.
