# CallMeLive — Test Plan

## Test layers

| Layer | Tooling | What it covers | Status (BUILD 001) |
|---|---|---|---|
| JVM unit tests | JUnit 4 | FpsMeter math, PerformanceMonitor aggregation, pipeline ordering, frame metadata | Automated in CI |
| Robolectric tests | Robolectric 4.14 (SDK 34) | Application initialization, diagnostics collection, privacy guard (no INTERNET permission), MainActivity permission states | Automated in CI |
| Lint | Android Gradle Plugin lint | Android correctness/security checks | Automated in CI |
| Physical device | Manual + adb | Live preview, switching, orientation, lifecycle, leak behavior | **Not performed in BUILD 001 delivery** (no device attached to CI or this build environment) |

## Automated tests in the repo

- `FpsMeterTest` — fps computation, window trimming, reset
- `PerformanceMonitorTest` — frame counts, processing aggregation, init time, drops
- `FramePipelineTest` — stage ordering, metadata preservation, monitor integration
- `CameraFrameTest` — orientation helpers
- `CameraPrivacyPolicyTest` — manifest has no INTERNET permission (Robolectric)
- `CallMeLiveApplicationTest` — app singletons initialize correctly (Robolectric)
- `MainActivityTest` — permission-denied shows overlay + disabled controls;
  permission-granted enables controls, hides overlay (Robolectric)

Run: `./gradlew :app:testDebugUnitTest`

## Camera lifecycle tests

True camera lifecycle behavior requires a camera HAL; CameraX's `ProcessCameraProvider`
is not fully simulatable under Robolectric. BUILD 001 mitigates this with:

- Engine state machine that is unit-testable in isolation (future work: pure state
  machine extraction with tests)
- Lifecycle-safe design: `bindToLifecycle`, explicit `unbindAll()` on stop/error,
  activity `onStop` stops the engine

The pure-logic parts are covered; HAL interactions are deferred to physical testing
and (later) instrumented tests on a device farm.

## Physical-device test checklist (to be executed on hardware)

1. Install debug APK (adb install) — cold start, no crash
2. Permission prompt appears; deny → rationale overlay; grant from settings → controls enable
3. Grant permission → Start camera → live preview appears (front camera default)
4. Orientation: portrait and landscape preview is upright (rotation metadata honored by PreviewView)
5. Switch camera → rear preview works; switch back
6. Start/stop repeatedly (10×) → no crash, no black preview, camera indicator returns to off
7. Background the app while running → camera releases (verify via other app or camera LED);
   foreground again → preview resumes
8. Diagnostics overlay shows non-zero FPS while running; init ms measured once
9. Observe Logcat: no frame data or bitmaps logged

## Reporting rules

No physical-device result may be reported as passing unless actually executed and
recorded. See docs/BUILD_001_REPORT.md and docs/PERFORMANCE_REPORT.md for what was
and was not verified.
