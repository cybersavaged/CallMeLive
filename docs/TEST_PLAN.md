# CallMeLive — Test Plan

## Test layers

| Layer | Tooling | What it covers | Status (BUILD 003.1) |
|---|---|---|---|
| JVM unit tests | JUnit 4 | FpsMeter math, PerformanceMonitor aggregation, latency percentiles, adaptive gate, pipeline ordering, frame metadata, SSD anchors, detection decoding + NMS, frame geometry/alignment, temporal tracking, YUV conversion, warp geometry, width warp, mask, CPU compositor, warp parameters/controller, renderer mesh-ownership copy | Automated in CI |
| Robolectric tests | Robolectric 4.14 (SDK 34) | Application init, perception fallback behavior, diagnostics collection, privacy guard (no INTERNET permission), MainActivity permission states, mesh topology asset, viewport math + renderer lifecycle, device-validation report format | Automated in CI |
| Lint | Android Gradle Plugin lint | Android correctness/security checks | Automated in CI |
| Emulator smoke (optional) | adb + emulator | App launches, UI navigation; **no real camera HAL** — never counts as a device result | Not run |
| Physical device | Manual procedure + in-app report export + adb (docs/DEVICE_VALIDATION_REPORT.md) | Live preview, perception accuracy/latency, tracking stability, warp quality, lifecycle, thermal/battery | **Framework defined; execution pending** |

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

### Build 003.1 device-qualification suites

- `DeviceValidationReportTest` — the `callmelive-device-report/2` JSON report:
  schema/section structure, counter values carried through from
  `PerformanceMonitor` verbatim, model-evidence block, string escaping
  (quotes/backslashes/control
  characters), US-locale finite numbers, app-private `validation/` save path,
  emulator-flag detection on the Robolectric environment (Robolectric)
- `SlotMeshFillTest` — Build 003.2 mesh-ownership fix: submissions copy mask
  vertex arrays into slot-owned storage, source-array mutation after
  submission cannot change slot data, full 504-vertex capacity, oversized
  meshes rejected loudly (JVM)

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

### Build 004 validation, acceleration, thermal and tracking suites

- `ModelBinaryValidationTest` — **genuine model validation against the real
  vendored binaries** (docs/DECISIONS/0017): reads both assets via the
  `TfLiteModelInspector` dependency-free flatbuffer parser and asserts the
  pinned SHA-256 digests, TFLite schema version 3, exact input tensor contracts
  (`[1,128,128,3]` float32 detection / `[1,192,192,3]` float32 mesh), output
  contracts (`[1,896,16]`+`[1,896,1]` / `[1,1,1,1404]`+`[1,1,1,1]`), float32 inputs/outputs
  (float32) storage, and corruption rejection (truncated/mutated bytes fail
  inspection). These are structural binary tests, not mock-based tests
- `FaceTrackerStabilityTest` — 8 temporal-stability scenarios: rapid movement,
  expression-driven box resize, occlusion → recovery, leave-frame → new
  identity on re-entry, teleport rejection, brighter-rival starvation (a
  second, higher-scoring face must not steal an actively tracked face),
  primary acquisition by score, and `lastMatchedDetection` exposure
- `ThermalPolicyTest` — skip-bias mapping for all thermal statuses + readable
  status names
- `ThermalGateIntegrationTest` — thermal status forces skips on an otherwise
  fast pipeline; thermal bias never loosens load-driven skips (floor semantics,
  docs/DECISIONS/0018)
- `DeviceValidationReportTest` (extended) — schema v2: model-evidence block
  (digests, contract flags, requested vs effective acceleration),
  full-pipeline p50/p95, thermal status/name, unavailable-runtime block,
  qualification metadata (refresh rate, GLES version, total RAM, app version,
  git commit), pipeline sample count, session duration, gate skip level,
  mesh-copy median
- `SlotMeshFillTest` (extended) — Build 004 mesh-copy qualification: refill
  fully overwrites the previously drawn vertex range, and a 200-sample JVM
  smoke benchmark bounds the 504-vertex copy median far below 1 ms (a
  regression bound, explicitly not a hardware measurement)
- `PerformanceMonitorTest` (extended) — session duration on the monotonic
  clock, pipeline percentile sample counts, gate skip level, `warp_mesh_copy`
  stage recording

Run: `./gradlew :app:testDebugUnitTest`

Robolectric android-all jars are resolved by Gradle and served from a local
directory (`robolectric.dependency.dir`), so unit tests are hermetic — see
`docs/DECISIONS/0006-ci-hermetic-robolectric.md`.

### On-device numeric model validation (pending hardware)

Genuine numeric inference tests (golden inputs → expected landmark/detection
outputs with tolerances) **cannot run in CI**: the LiteRT interpreter requires
the Android native library, and no physical device or emulator is attached to
the build environment (docs/DECISIONS/0017). Deliberately **no golden outputs
were invented**. The on-device procedure, to be executed as part of the device
matrix:

1. Install the debug build on the device; the runtime contract check
   (`ModelContract`) verifies digest + tensor shapes at every perception
   creation — failures degrade to UNAVAILABLE and are visible in the report's
   model block.
2. Run DV-05/DV-06 scenarios; export reports (`Save report`) and confirm the
   `model.models[*].contractVerified: true` and `effectiveAcceleration` fields
   reflect the real device state.
3. Record per-model inference medians/p95 from the report's perception block
   as the numeric execution-time evidence.
4. If a golden fixture set is later produced from a licensed reference
   implementation run on desktop LiteRT, wire it into a Robolectric-excluded,
   device-only test task — never approximate it in CI.

### Latest automated result (Build 004)

[Android CI run 50122380728](https://github.com/cybersavaged/CallMeLive/actions/runs/50122380728)
(head `0e4e0a4`, `vibe/build004-ondevice-validation-6a0ba8`): **157 tests, 0
failures, 0 skipped across 32 suites**, plus successful
`:app:assembleDebug`, `:app:assembleRelease`, and `:app:lintDebug`.
Build 004 added 32 tests over the Build 003.2 baseline (125): 6 real-binary
`ModelBinaryValidationTest`, 8 `FaceTrackerStabilityTest`, 4
`ThermalPolicyTest`, 2 `ThermalGateIntegrationTest`, and 8 (from 4)
`DeviceValidationReportTest` for the schema-v2 evidence block. Per-suite
counts are in the run's `unit-test-results` artifact.

The qualification-addendum commits on `feature/build004-device-qualification`
add 6 further tests (4 `PerformanceMonitorTest`, 2 `SlotMeshFillTest`) plus
extended `DeviceValidationReportTest` assertions; the final counts are cited
in the Build 004 pull request and `docs/PERFORMANCE_REPORT.md`.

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

The authoritative scenario catalog lives in
**[docs/DEVICE_VALIDATION_REPORT.md](DEVICE_VALIDATION_REPORT.md)** (DV-01…
DV-16 functional scenarios + VQ-01…VQ-07 visual-quality scenarios), executed
with the Build 003.1 evidence tooling (`Save report` JSON export, see
docs/DECISIONS/0012). Summary of coverage:

1. Install, first launch, permission grant/deny (DV-01, DV-02)
2. Front/rear camera preview with FPS + frame-drop recording (DV-03, DV-04)
3. Face detection/tracking across motion, angles, distances (DV-05)
4. Face Width Warp intensity sweep 0–100% with per-checkpoint captures (DV-06)
5. Expressions, head angles, face loss/reacquisition (DV-07, DV-08)
6. Orientation, mirroring/rotation correctness (DV-09, DV-10)
7. GL renderer init, context churn, background/foreground, camera switching,
   repeated start/stop (DV-11, DV-12, DV-13)
8. 5-minute sustained session: FPS stability, battery, thermal (DV-14)
9. Airplane-mode offline verification (DV-15)
10. Logcat privacy audit (DV-16)

### Measurement procedures per metric

| Metric | Instrument | Procedure |
|---|---|---|
| Actual preview FPS | In-app `FpsMeter` (2 s window) in diagnostics/report | Read from report JSON after ≥ 2 min steady scene; cross-check with `adb shell dumpsys gfxinfo com.callmelive.debug framestats` |
| Frame drops | `PerformanceMonitor.framesDropped` (gated frames counted) | Report JSON; dropped/delivered ratio per session |
| Face perception latency (detection/mesh/tracking/total) | `PerformanceMonitor` histograms, median + p95 over last 120 frames | Report JSON; session ≥ 2 min with a face present |
| Warp geometry / mask / compositing / copy latency | `PerformanceMonitor.onWarpStage` histograms (median + p95) | Report JSON with warp enabled at a fixed intensity |
| GL rendering latency | Not timed in-app by design | `adb shell dumpsys gfxinfo com.callmelive.debug` (janky frames, percentiles) during a warped session |
| End-to-end frame latency | Derived: camera capture → display; no single in-app counter | Approximate as perception total + warp stages + one display period; treat as an estimate until a hardware-level measurement (e.g. camera-to-display timestamp diff) is added |
| Memory | `ActivityManager.MemoryInfo` (report) + `adb shell dumpsys meminfo com.callmelive.debug` | Report JSON plus before/after meminfo for leak scenarios (DV-11–DV-13) |
| Battery | `adb shell dumpsys battery`, `dumpsys batterystats --reset` + `--charged` | DV-14: level at 0/1/3/5-minute marks; batterystats diff for the session |
| Thermal | `adb shell dumpsys thermalservice` (API 29+) | DV-14: thermal status + FPS at the same marks to expose throttling |
| p50 / p95 | `LatencyHistogram` (120-sample ring, sorted-copy percentiles) | All report-JSON latency fields; long-run overlays additionally checked against gfxinfo percentiles |

### Latency measurement session conditions

Device model, Android version, build type, screen brightness fixed at 50%,
≥ 2-minute session (5 minutes for DV-14), front camera 640×480-class analysis
stream, static well-lit scene unless the scenario says otherwise. One report
JSON per checkpoint; conditions recorded in the execution log of
docs/DEVICE_VALIDATION_REPORT.md.

### Acceptance gates (initial)

- Median perception total ≤ 33 ms on mid/high tier (30 FPS evaluation goal)
- No ANR; analyzer thread never blocked > 2× budget
- Face identity stable across normal motion; ≤ 1 spurious loss per minute in good light

## Reporting rules

No physical-device result may be reported as passing unless actually executed
and recorded with its evidence (report JSON, screencap, or adb output) in
docs/DEVICE_VALIDATION_REPORT.md. Emulator runs are recorded only as emulator
observations, never as device results. See docs/REPOSITORY_ASSESSMENT.md and
docs/PERFORMANCE_REPORT.md for what was and was not verified.
