# CallMeLive — Repository Assessment

Assessment date: 2026-12-14, at branch `feature/android-camera-foundation` (HEAD
`5693501` "test: seed Robolectric memory info for diagnostics collector test").

## Repository state found

- `main` contained only a one-line README. The Android foundation lives on
  `feature/android-camera-foundation` (6 commits ahead of `main`), which was not
  fetched locally in the initial clone and had to be fetched explicitly.
- No pull requests existed. CI runs existed on the feature branch.

## CI history analysis (actual causes)

| Run | Commit | Result | Actual cause |
|---|---|---|---|
| 1 | `6bdf608` ci: add Android build workflow | FAILURE | Kotlin compile error: `MainActivity` passed a lambda where `CameraEngine.StateListener` was expected (no SAM conversion for a non-`fun` interface). |
| 2 | `1c4b110` fix: make StateListener a fun interface | FAILURE | One unit test failed: `CallMeLiveApplicationTest > application initializes diagnostics collector` (AssertionError, line 39). The test asserted device memory values from Robolectric without seeding `ActivityManager.MemoryInfo`, which is zeroed in the JVM environment. |
| 3 | `5693501` test: seed Robolectric memory info | FAILURE | Infra-level failure, not code: Robolectric's `MavenArtifactFetcher` threw `IOException` while downloading the `android-all-instrumented` jar from Maven Central at test execution time. Five previously passing tests failed together with artifact-fetch errors. This exposed a CI reliability defect: unit tests depended on network availability. |

## Code state found (Build 001)

Implemented and real:

- CameraX preview with lifecycle-safe binding, front/rear switching, explicit
  unbind on stop/error, activity `onStop` stops the engine.
- Pipeline skeleton `Camera → FramePipeline → (perception, transformation,
  compositor)` with metadata-only frames (`CameraFrame`: timestamp, rotation,
  size, format). The analyzer closed every `ImageProxy` in a `finally` block.
- Real performance measurements: FPS meter, per-frame processing time, camera
  init time, frame delivered/dropped counters.
- Privacy: no INTERNET permission, runtime guard + Robolectric test, camera-active
  badge, permission rationale UI.
- 23 automated tests (JUnit + Robolectric).

Placeholders (correctly labeled, not working features):

- `NoopFacePerceiver`, `DisabledFaceTransformer`, `PassThroughCompositor`,
  `FrameRenderer` — interfaces only.

Weaknesses identified:

1. `ImageAnalysis` analyzer ran on the **main thread executor** — a direct
   hazard the moment perception became real.
2. The pipeline carried no pixels, so no perception work was possible.
3. Robolectric downloaded its android-all jar at test time (network-dependent CI).
4. No hermetic unit-test story for camera pixel handling (pure logic was not
   separated from `ImageProxy`).

## Actions taken from this assessment

- Build 001.1: made Robolectric dependency resolution hermetic (see
  `docs/DECISIONS/0006-ci-hermetic-robolectric.md`); kept the memory-info seed
  fix; verified privacy guarantees unchanged.
- Build 002: pixel acquisition, on-device perception engine, diagnostics,
  documentation (see `docs/ARCHITECTURE.md` and `docs/PERFORMANCE_REPORT.md`).

## What was NOT verified

- No physical-device or emulator execution has occurred in this environment
  (no Android SDK, no device attached). All build/test/lint verification comes
  from GitHub Actions runs on the actual code. Perception model accuracy,
  latency, and FPS on hardware remain to be measured (Build 002 test matrix).
