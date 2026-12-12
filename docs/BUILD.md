# Building VEDIT Studio

## Requirements

- JDK 21 (17 or newer works with AGP 9.5.3; CI uses Temurin 21).
- Android SDK with:
  - `platforms;android-37.2` (compileSdk 37, minor API level 2)
  - `build-tools;37.0.0`
  - `platform-tools`
- Network access to Google's Maven (`dl.google.com`, `maven.google.com`), Maven Central, the Gradle plugin portal and GitHub release downloads (`github.com`, `objects.githubusercontent.com`). These are needed for the build only; the app itself is offline.
- The sherpa-onnx Android library (speech AI) is published only as a GitHub release file, not on Maven. `settings.gradle.kts` maps the `com.k2fsa.sherpa.onnx` group to that release, and `:ai:speech` checks its SHA-256 before every build (see [DEPENDENCIES.md](../DEPENDENCIES.md), Milestone 7).

## Local build

1. Point Gradle at the SDK: create `local.properties` (git-ignored) with `sdk.dir=/path/to/android-sdk`, or set `ANDROID_HOME`.
2. Install the SDK packages:

```bash
sdkmanager "platforms;android-37.2" "build-tools;37.0.0" "platform-tools"
```

3. Build the APK and run every unit test:

```bash
./gradlew assembleDebug testDebugUnitTest :core:model:test :core:project:test
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Every build type is signed with `keystore/vedit-debug.keystore` (alias and passwords `vedit-debug`), so each build installs over the previous one.

Other tasks:

| Task | What it does |
|---|---|
| `./gradlew -p buildSrc test` | Tests the manifest policy check |
| `./gradlew :app:verifyDebugManifestPolicy` | Fails if the merged manifest has `INTERNET` or `ACCESS_NETWORK_STATE`, if `allowBackup` is not `false`, or if the data-extraction rules don't exclude cloud backup. `assemble`, `package`, `bundle` and `check` all depend on it. |
| `./gradlew :engine:media:connectedDebugAndroidTest :feature:media:connectedDebugAndroidTest :engine:export:connectedDebugAndroidTest :ai:runtime:connectedDebugAndroidTest` | Instrumented tests: media probing, thumbnails, fingerprints and relink; preview-versus-export parity for every visual feature; export, audio mix and effects; proxies; analysis jobs; the AI engine. Needs a device or an emulator with API 35+. Test media are generated on the device. The AI tests also need the test models the CI job downloads (Silero VAD, GTCRN, Moonshine tiny, MediaPipe selfie segmenter, BlazeFace, EfficientDet-Lite0 and two test photos, each checked by SHA-256 in `.github/workflows/android.yml`); without them those tests are skipped with the reason. |
| `./gradlew :app:dependencies --configuration debugRuntimeClasspath` | Every library that goes into the APK; CI checks each one has a reviewed licence (see "Licences" in [DEPENDENCIES.md](../DEPENDENCIES.md)). |

If KSP fails with "Number of loaded files in snapshots differs", run `./gradlew clean`. Incremental KSP is already off (see DECISIONS.md).

## CI build

`.github/workflows/android.yml` runs on every push:

1. **Build job**:
   1. Install the SDK packages with the runner's preinstalled `sdkmanager`.
   2. Run the buildSrc tests.
   3. Run `assembleDebug testDebugUnitTest :core:model:test :core:project:test`.
   4. Check the APK with `aapt2 dump permissions` (fails if `INTERNET` appears).
   5. Check every library in the APK has a reviewed licence (`.github/scripts/check_licences.py`; see "Licences" in [DEPENDENCIES.md](../DEPENDENCIES.md)).
   6. Upload test reports.
   7. **APK release gate** (`.github/scripts/check_apk.sh`): on the exact file to be published, check zip integrity, `apksigner verify --verbose --print-certs` (v2 or v3, one signer, the project certificate `c64d5d27…ad7f`), `aapt2 dump badging` (package, minSdk 35), the manifest has no `android:testOnly`, and `zipalign -c -P 16 -v 4`. If any check fails, the job stops and nothing is published.
   8. Move the `debug-latest` tag to the commit.
   9. Publish `vedit-studio-debug.apk` to the `debug-latest` pre-release, with the unit-test totals and the gate results in the release notes, then download the published asset and fail if its SHA-256 differs from the checked file.

To run the gate locally: `ANDROID_HOME=<sdk> .github/scripts/check_apk.sh app/build/outputs/apk/debug/app-debug.apk`.

The APK stores dex files compressed (`packaging.dex.useLegacyPackaging = true`), which kept the debug APK near 28 MB instead of 81 MB at Milestone 2. Since the AI runtimes (sherpa-onnx with ONNX Runtime, MediaPipe; arm64-v8a only) it is about 55 MB.
2. **Instrumented job**: runs **only when the workflow is started by hand** (Actions → Android CI → Run workflow). It runs after the build job, on an API 36 x86_64 emulator (KVM), and writes its totals into the same release notes. It frees runner disk first, because the emulator needs about 7 GB.

Results: the repository's **Actions** tab, or the notes of the `debug-latest` release.
