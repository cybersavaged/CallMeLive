# CallMeLive

AI face-transformation video engine for mobile — Android first, iOS later.
All AI inference runs **on-device**. No cloud face processing, ever.

[![Android CI](https://github.com/cybersavaged/CallMeLive/actions/workflows/android-ci.yml/badge.svg?branch=feature%2Fandroid-camera-foundation)](https://github.com/cybersavaged/CallMeLive/actions/workflows/android-ci.yml)

## Status: BUILD 001 — Android foundation & live camera engine

What works in this build:

- Native Android app (Kotlin, Gradle Kotlin DSL, single `:app` module)
- Live front/rear camera preview via CameraX
- Camera permission handling with rationale and recovery
- Start/stop lifecycle with explicit resource release
- Real performance diagnostics overlay (FPS, processing time, init time, memory)
- Unit tests (JUnit + Robolectric) and GitHub Actions CI producing a debug APK

What is explicitly **not** in this build:

- AI face transformation (no model integrated, none licensed yet)
- Recording or streaming
- iOS

## Requirements

- Android Studio Ladybug (or newer) or any Gradle 8.10.2-capable environment
- JDK 17
- Android SDK with platform 35 (Android Studio installs this automatically)
- A physical Android device with a camera, API 26+ (recommended for testing)

The manifest declares `android.hardware.camera.any` as required; the app targets phones only.

## Build

```bash
./gradlew :app:assembleDebug        # debug APK -> app/build/outputs/apk/debug/
./gradlew :app:assembleRelease      # unsigned release APK (foundation only)
./gradlew :app:testDebugUnitTest    # unit + Robolectric tests
./gradlew :app:lintDebug            # Android lint
```

Open the project in Android Studio, let it sync, then Run on a physical device.
Emulator cameras are not a substitute for validating the live preview on hardware.

## Install on a device

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — modules, pipeline, rendering plan
- [docs/PRODUCT_SPEC.md](docs/PRODUCT_SPEC.md) — product scope for BUILD 001
- [docs/DECISIONS/](docs/DECISIONS/) — architecture decision records
- [docs/TEST_PLAN.md](docs/TEST_PLAN.md) — automated + physical-device test plan
- [docs/PRIVACY_AND_SAFETY.md](docs/PRIVACY_AND_SAFETY.md) — privacy-by-design rules
- [docs/PERFORMANCE_REPORT.md](docs/PERFORMANCE_REPORT.md) — measured vs. not-yet-measured
- [docs/BUILD_001_REPORT.md](docs/BUILD_001_REPORT.md) — build 001 delivery report

## Privacy

The app declares **no INTERNET permission**. Camera frames cannot leave the device
at the OS level. A runtime guard (`CameraPrivacyPolicy`) asserts this stays true.
See [docs/PRIVACY_AND_SAFETY.md](docs/PRIVACY_AND_SAFETY.md).
