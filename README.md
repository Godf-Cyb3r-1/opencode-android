# OpenCode Android — 2.2.7

A standalone Android application for running the native ARM64 OpenCode engine on-device and using its matching OpenCode graphical web interface.

## What is included

- OpenCode engine pinned to upstream version **2.2.7**.
- Matching upstream web UI built from commit `fedc6f208aa2bd54c1019227214568083f6380ad`.
- Local Android service that runs the engine on the device.
- Embedded WebView host with local asset routing, session route restoration, file chooser support and engine recovery controls.
- ARM64 (`arm64-v8a`) debug APK.
- Existing application package ID is preserved.

This build is OpenCode-only. Jarvis, speech recognition, text-to-speech, voice dashboards, voice model code, audio permissions and Sherpa/ONNX speech dependencies have been removed.

## Build

GitHub Actions builds the app on pushes to `main` and can also be started manually from the Actions tab.

The workflow:
1. Checks out the pinned OpenCode source revision.
2. Builds the matching web UI with Bun 1.4.4.
3. Verifies and bundles the UI assets.
4. Downloads and verifies the pinned OpenCode 2.2.7 ARM64 runtime and Android bootstrap.
5. Builds the Android APK and creates a source ZIP.

Artifacts:
- `opencode-upgraded-0.1.apk`
- `opencode-upgraded-0.1-source.zip`

## Local build requirements

- Java 17
- Android SDK platform 36 and build-tools 36.0.0
- Android NDK 29.0.14206865
- Python 3
- `dpkg-deb`, `unzip`, and `zip`

Run:

```bash
chmod +x gradlew scripts/build.sh
bash scripts/build.sh
```

The build script verifies the bundled UI, fetches hash-pinned runtime/bootstrap inputs, and assembles the debug APK.

## Notes

The app runs the OpenCode engine locally; provider/model credentials and network access may still be required for AI requests. Preserve an independent backup of important projects and application data before installing experimental builds. The APK is built with the existing package ID and debug signing configuration; installation over an existing differently signed APK may require the matching signing key.
