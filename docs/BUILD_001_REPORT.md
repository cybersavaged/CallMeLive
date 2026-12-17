# BUILD 001 Report — Android Foundation & Live Camera Engine

- Branch: `feature/android-camera-foundation`
- CI reference: [Android CI run 49195316732](https://github.com/cybersavaged/CallMeLive/actions/runs/49195316732) (green)
- APK artifact: `callmelive-debug-apk` attached to the CI run above

## 1. Executive summary

BUILD 001 turns the empty CallMeLive repository into a reproducible native Android
project: Gradle Kotlin DSL build, a `:app` module in Kotlin, a working CameraX live
preview engine (front-first, switchable to rear), explicit permission handling with
recovery, lifecycle-safe start/stop, real performance diagnostics, a privacy guard
(no INTERNET permission, enforced and tested), a unit/Robolectric test suite, and a
GitHub Actions workflow that builds debug + release APKs, runs tests, and runs lint.
No AI model, recording, or streaming is included, and no such capability is claimed.

## 2. Repository state: before → after

| Before | After |
|---|---|
| README only (44 bytes) | Native Android project, full docs set, CI |
| No build system | Gradle 8.10.2 wrapper, Kotlin DSL, version catalog |
| No app code | 13 production Kotlin files, 7 test files |

## 3. Architecture implemented

Single `:app` module with package boundaries: `ui`, `camera` (CameraX engine +
state machine), `pipeline` (ordered stage contract), `perception`,
`transformation`, `compositor`, `rendering` (replaceable interfaces + no-op
stubs), `performance` (FpsMeter, PerformanceMonitor), `privacy`
(CameraPrivacyPolicy), `diagnostics` (DiagnosticsCollector). Details in
[ARCHITECTURE.md](ARCHITECTURE.md); decisions in [DECISIONS/](DECISIONS/).

## 4. File inventory

- Build: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`,
  `gradle/libs.versions.toml`, `gradle/wrapper/*`, `gradlew*`, `.gitignore`
- App: `app/build.gradle.kts`, `app/proguard-rules.pro`,
  `app/src/main/AndroidManifest.xml`
- Kotlin (main): `CallMeLiveApplication`, `ui/MainActivity`, `camera/CameraEngine`,
  `camera/CameraFrame`, `pipeline/FramePipeline`, `perception/FacePerceiver`,
  `transformation/FaceTransformer`, `compositor/FrameCompositor`,
  `rendering/FrameRenderer`, `performance/FpsMeter`,
  `performance/PerformanceMonitor`, `privacy/CameraPrivacyPolicy`,
  `diagnostics/DiagnosticsCollector`
- Kotlin (test): `FpsMeterTest`, `PerformanceMonitorTest`, `FramePipelineTest`,
  `CameraFrameTest`, `CameraPrivacyPolicyTest`, `CallMeLiveApplicationTest`,
  `MainActivityTest`
- Resources: `activity_main.xml`, `strings.xml`, `colors.xml`, `themes.xml`,
  launcher icon
- CI: `.github/workflows/android-ci.yml`
- Docs: this file, ARCHITECTURE, PRODUCT_SPEC, TEST_PLAN, PRIVACY_AND_SAFETY,
  PERFORMANCE_REPORT, DECISIONS/0001–0005

## 5. Dependencies and reasons

AndroidX baseline (core-ktx, appcompat, activity-ktx, lifecycle-runtime-ktx),
Material + ConstraintLayout (UI), CameraX 1.4.1 (camera-core/camera2/lifecycle/
view — the engine), JUnit + Robolectric + androidx.test (tests). Apache 2.0
throughout. No networking/ML/DI libraries. Rationale per dependency in
[ARCHITECTURE.md](ARCHITECTURE.md).

## 6. Build commands executed

Executed in CI (GitHub Actions, JDK 17, Gradle 8.10.2 wrapper):

```
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease
./gradlew --no-daemon :app:testDebugUnitTest
./gradlew --no-daemon :app:lintDebug
```

## 7. Exact build results

| Step | Result |
|---|---|
| assembleDebug | SUCCESS (2 m 16 s with release) |
| assembleRelease | SUCCESS (unsigned) |
| testDebugUnitTest | SUCCESS — 23/23 tests (34 s) |
| lintDebug | SUCCESS (24 s) |

## 8. APK artifact

`callmelive-debug-apk` → `app-debug.apk`, downloadable from
[CI run 49195316732](https://github.com/cybersavaged/CallMeLive/actions/runs/49195316732).

## 9. Automated test results

23 tests, 23 passed, 0 failed, 0 skipped (Robolectric SDK 34 + JVM):
FpsMeter ×5, PerformanceMonitor ×5, FramePipeline ×3, CameraFrame ×2,
CameraPrivacyPolicy ×2, CallMeLiveApplication ×3, MainActivity ×3.

## 10. Physical-device testing

**Not performed.** No physical device was available to the build environment that
produced this report. The following are therefore **unverified, not passing**:
APK install on hardware, live front-camera preview, rear switching, on-screen
orientation, start/stop leak behavior, on-device FPS values. The full checklist
to execute is in [TEST_PLAN.md](TEST_PLAN.md).

## 11. Performance measurements

See [PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md). CI build timings are the only
measured values reported; no on-device figures exist yet.

## 12. Known issues and limitations

1. Physical-device acceptance criteria (install, preview, switching, orientation,
   lifecycle) are pending a hardware session.
2. System-level dropped frames are not observable through CameraX's public API;
   the diagnostics counter covers pipeline-owned drops only.
3. Robolectric downloads its android-all runtime at test time; one CI run failed
   transiently on that download and passed on retry.
4. Camera engine HAL interactions are not unit-tested (requires a device or
   emulator with camera emulation; planned as instrumented tests).
5. Release APK is unsigned; signing configuration is intentionally absent.

## 13. Unresolved product decisions

- Minimum SDK 26 is a proposal pending approval (DECISIONS/0002).
- AI model selection (license + compatibility assessment) — open (DECISIONS/0005).
- Recording/streaming codec and transport choices — unstarted.
- Consent/watermarking UX for shared transformed imagery — open (PRIVACY_AND_SAFETY).

## 14. Git references

- Branch: `feature/android-camera-foundation`
- Commits: `65356bc` build init, `c285f75` performance diagnostics,
  `d699596` camera preview + lifecycle + permissions, `ebff3db` tests,
  `6bdf608` CI, then the SAM-conversion fix, the Robolectric test fix, the
  transient-CI retry, and the docs commit.

## 15. Recommended BUILD 002

On-device face perception, per the milestone preview: integrate a face detector
(license-assessed; ML Kit Face Detection or a TFLite model are the leading
candidates and must pass the DECISIONS/0005 assessment), implement
`perception.FacePerceiver` with landmarks, alignment, tracking, confidence
estimation, face-loss recovery, and evaluate the one-face MVP. Move the
perception stage into its own Gradle module when its dependencies land. Add an
instrumented-test harness against a device/emulator with camera emulation, and
run the deferred physical-device checklist from this build first.
