# CallMeLive — Test Plan

## Test layers

| Layer | Tooling | What it covers | Status (BUILD 003) |
|---|---|---|---|
| JVM unit tests | JUnit 4 | FpsMeter math, PerformanceMonitor aggregation, latency percentiles, adaptive gate, pipeline ordering, frame metadata, SSD anchors, detection decoding + NMS, frame geometry/alignment, temporal tracking, YUV conversion, warp geometry, width warp, mask, CPU compositor, warp parameters/controller | Automated in CI |
| Robolectric tests | Robolectric 4.14 (SDK 34) | Application init, perception fallback behavior, diagnostics collection, privacy guard (no INTERNET permission), MainActivity permission states, mesh topology asset, viewport math + renderer lifecycle | Automated in CI |
| Lint | Android Gradle Plugin lint | Android correctness/security checks | Automated in CI |
| Physical device | Manual + adb | Live preview, perception accuracy/latency, tracking stability, lifecycle, thermal/battery | **Not performed for BUILD 002 delivery** (no device attached to CI or the build environment) |

## Automated tests in the repo

- `FpsMeterTest` — fps computation, window trimming, reset
- `PerformanceMonitorTest` — frame counts, processing aggregation, init time, drops
- `PerceptionMonitorTest` — perception stage latency percentiles, confidence, face loss/recovery events, adaptive frame gate
- `LatencyHistogramTest` — median/p95 math, ring-buffer behavior
- `FramePipelineTest` — stage ordering, metadata preservation, monitor integration
- `CameraFrameTest` — orientation helpers
- `YuvToRgbConverterTest` — BT.601 conversion correctness, rowStride padding, semiplanar pixelStride, alpha
- `SsdAnchorsTest` — 896 anchors, grid structure, fixed anchor size, exact first-anchor coordinates
- `DetectionDecoderTest` — anchor-relative decoding (verified against the MediaPipe calculator semantics), sigmoid scoring, threshold filtering, weighted NMS
- `FrameGeometryTest` — letterbox projection, crop round trips, eye-line horizontalization
- `FaceAlignerTest` — 1.5× square ROI, eye-line rotation
- `FaceTrackerTest` — identity stability, smoothing, coasting, loss, recovery, jump rejection, confidence decay
- `CameraPrivacyPolicyTest` — manifest has no INTERNET permission (Robolectric)
- `CallMeLiveApplicationTest` — app singletons initialize correctly (Robolectric)
- `OnDeviceFacePerceiverFallbackTest` — perceiver degrades gracefully when the native runtime is unavailable; metadata-only frames produce no results (Robolectric)
- `MainActivityTest` — permission-denied shows overlay + disabled controls; permission-granted enables controls, hides overlay (Robolectric)

### Build 003 transformation suites

Fixtures: `app/src/test/resources/face_mesh_topology_test.bin` (the vendored
topology asset, loadable on the JVM) and `canonical_face_2d.bin` (the 468
canonical-model positions projected to 2D, upright, normalized — used to build
deterministic synthetic landmark sets without Android hardware).

- `WarpParametersTest` — intensity validation/clamping, identity fast path,
  max-displacement limit, controller enable/intensity/effect/reset/mid-stream
  changes
- `FaceWarpGeometryTest` — face frame center/radii from the oval, exact
  to/from-face-space inverse, eye-line rotation convention, degeneracy
  detection (flipped triangle), landmark-index contract
- `FaceMeshTopologyTest` — vendored asset: 898 triangles / 468 vertices,
  index range, full vertex coverage, oval loop starts at vertex 10, closed
  walk, deterministic extraction (Robolectric)
- `FaceWidthWarpTest` — identity at 0% intensity, monotonic intensity response,
  displacement cap at 100%, cheek symmetry (234/454), center preservation
  (nose 1), neighbor smoothness (max jump bound), triangle orientation
  preserved at full intensity, rotated-face axis alignment
- `FaceMaskGeneratorTest` — 504 mask vertices / 970 triangles, alpha 1 inside /
  0 at ring, ring outside displaced contour, outward extrusion direction,
  mask/warp array consistency, skirt triangle composition, feather-fraction
  effect
- `FaceCompositorTest` — identity mapping exact, deterministic output,
  background preserved outside the mask, resampling under displacement,
  feather alpha blending (incl. exact half-blend), degenerate triangle skip
- `WarpRendererTest` — viewport math: center invariance for all rotations +
  mirror, fill-center coverage/scale, mirror axis flip, 90° edge mapping,
  unsupported rotation rejection, activation callback once-per-change, release
  stops events (Robolectric)
- `WarpLifecycleTest` — disabled → no plan/inactive renderer; enabled + face →
  mesh submitted with mirroring flag; face loss → plan cleared + renderer
  deactivated + no further submissions; invalid pixels → no-op; CPU-reference
  path produces composited pixels; slot cleared/released without crash;
  released renderer ignores calls; no new permissions; mid-stream parameter
  changes (Robolectric)

Run: `./gradlew :app:testDebugUnitTest`

Robolectric android-all jars are resolved by Gradle and served from a local
directory (`robolectric.dependency.dir`), so unit tests are hermetic — see
`docs/DECISIONS/0006-ci-hermetic-robolectric.md`.

### Latest automated result (Build 002 reference)

[Android CI run 49199941977](https://github.com/cybersavaged/CallMeLive/actions/runs/49199941977)
(head `b3e3a57`): **66 tests, 0 failures, 0 skipped** across 17 suites, plus
successful `:app:assembleDebug`, `:app:assembleRelease`, and `:app:lintDebug`.
Per-suite counts are in the `unit-test-results` artifact of that run. Note that
Robolectric resolves the app targetSdk (35) android-all jar while loading the
app package even though the sandbox runs on SDK 34, so both SDK 34 and 35 jars
are vendored.

### Latest automated result (Build 003)

[Android CI run 49253647740](https://github.com/cybersavaged/CallMeLive/actions/runs/49253647740)
(head `513363b`, `feature/build003-face-transformation`): **125 tests, 0
failures, 0 skipped** across 26 suites (all 66 Build 002 tests plus 59 Build
003 transformation tests), plus successful `:app:assembleDebug`,
`:app:assembleRelease`, and `:app:lintDebug`. Per-suite counts are in the
`unit-test-results` artifact of that run.

Note on CI hardening during this build: Maven Central rate-limited the
hermetic Robolectric jar download on repeated feature-branch runs; the
workflow now caches the jars explicitly (`robolectric-deps`) and retries the
fetch, and Gradle caching is writable on feature branches. The hermetic
guarantee is unchanged: Robolectric still loads the jars from the local
`robolectric.dependency.dir`.

## Camera lifecycle tests

True camera lifecycle behavior requires a camera HAL; CameraX's `ProcessCameraProvider`
is not fully simulatable under Robolectric. Mitigations:

- Engine state machine and all frame-buffer/geometry/tracking logic are pure and unit-tested
- Lifecycle-safe design: `bindToLifecycle`, explicit `unbindAll()` on stop/error,
  `release()` on activity destroy (stops the analyzer thread), activity `onStop`
  stops the engine

## On-device test matrix (to be executed on hardware)

1. Install debug APK — cold start, no crash; perception status shows `active` (or `unavailable` if assets missing)
2. Grant permission → start camera → live preview; diagnostics show non-zero FPS and detection latencies
3. Show a face → confidence line appears; losses/recoveries count small movements/occlusions
4. Occlude the face for ~1–3 s → tracker coasts, then reports loss; uncover → recovery event
5. Rotate head ±30°, move across frame → landmarks follow smoothly (no jumps)
6. Switch cameras 10×; start/stop 10× → no crash, no leaks (adb shell dumpsys meminfo stable)
7. Background/foreground → camera released and resumed; indicator correct
8. Record 5-min session: note median/p95 detection & total latency, sustained FPS, battery drain, thermal state
9. Airplane mode ON → everything still works (offline verification)
10. Logcat audit: no frame data, bitmaps, landmarks, or coordinates logged

### Build 003 device additions (pending)

11. Enable face-width warp → warped preview visible over the camera image;
    background/shoulders/hairline outside the mask unchanged
12. Intensity sweep 0 → 50 → 100% → visibly proportional widening; 0% shows the
    original preview (GL overlay hidden, no warp work in diagnostics)
13. Reset + disable → immediate return to the original preview
14. Turn head / rotate phone (all 4 orientations) → mask follows the face; no
    tearing, no rectangular cutouts, no seam at the feather ring
15. Occlude the face → preview returns to the original image; recovery restores
    the warp without jumps (temporal smoothing reset)
16. Warp stage medians (geometry/mask/composite/copy) recorded from the
    diagnostics overlay — 10 ms warp+composite target checked on hardware
17. GL context churn: rotate/lock screen 10× → no GL errors, no leaks

### Latency measurement procedure

Use the diagnostics overlay (median/p95 are computed in-app over the last 120
frames) plus `adb shell dumpsys gfxinfo` for render stats. Record: device model,
Android version, build type, screen brightness fixed at 50%, 5-minute session,
front camera 640×480-class analysis stream.

### Acceptance gates (initial)

- Median perception total ≤ 33 ms on mid/high tier (30 FPS evaluation goal)
- No ANR; analyzer thread never blocked > 2× budget
- Face identity stable across normal motion; ≤ 1 spurious loss per minute in good light

## Reporting rules

No physical-device result may be reported as passing unless actually executed and
recorded. See docs/REPOSITORY_ASSESSMENT.md and docs/PERFORMANCE_REPORT.md for what was
and was not verified.
