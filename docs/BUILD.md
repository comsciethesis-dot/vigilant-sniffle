# Building VEDIT Studio

## Requirements

- JDK 21 (17 or newer works with AGP 9.5.3; CI uses Temurin 21).
- Android SDK with:
  - `platforms;android-37.2` (compileSdk 37, minor API level 2)
  - `build-tools;37.0.0`
  - `platform-tools`
- Network access to Google's Maven (`dl.google.com`, `maven.google.com`), Maven Central and the Gradle plugin portal. These are needed for the build only; the app itself is offline.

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
| `./gradlew :engine:media:connectedDebugAndroidTest :feature:media:connectedDebugAndroidTest` | Instrumented tests (probing, thumbnails, fingerprints, duplicates, missing media, relink). Needs a device or an emulator with API 35+. Test media are generated on the device; nothing is downloaded. |

If KSP fails with "Number of loaded files in snapshots differs", run `./gradlew clean`. Incremental KSP is already off (see DECISIONS.md).

## CI build

`.github/workflows/android.yml` runs on every push:

1. **Build job**:
   1. Install the SDK packages with the runner's preinstalled `sdkmanager`.
   2. Run the buildSrc tests.
   3. Run `assembleDebug testDebugUnitTest :core:model:test :core:project:test`.
   4. Check the APK with `aapt2 dump permissions` (fails if `INTERNET` appears).
   5. Upload test reports.
   6. **APK release gate** (`.github/scripts/check_apk.sh`): on the exact file to be published, check zip integrity, `apksigner verify --verbose --print-certs` (v2 or v3, one signer, the project certificate `c64d5d27…ad7f`), `aapt2 dump badging` (package, minSdk 35), the manifest has no `android:testOnly`, and `zipalign -c -P 16 -v 4`. If any check fails, the job stops and nothing is published.
   7. Move the `debug-latest` tag to the commit.
   8. Publish `vedit-studio-debug.apk` to the `debug-latest` pre-release, with the unit-test totals and the gate results in the release notes, then download the published asset and fail if its SHA-256 differs from the checked file.

To run the gate locally: `ANDROID_HOME=<sdk> .github/scripts/check_apk.sh app/build/outputs/apk/debug/app-debug.apk`.

The APK stores dex files compressed (`packaging.dex.useLegacyPackaging = true`), which keeps the debug APK near 28 MB instead of 81 MB.
2. **Instrumented job**: runs **only when the workflow is started by hand** (Actions → Android CI → Run workflow). It runs after the build job, on an API 36 x86_64 emulator (KVM), and writes its totals into the same release notes. It frees runner disk first, because the emulator needs about 7 GB.

Results: the repository's **Actions** tab, or the notes of the `debug-latest` release.
