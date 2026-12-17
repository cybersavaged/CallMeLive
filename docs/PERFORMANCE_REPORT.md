# CallMeLive — Performance Report (Build 003.2, instrumentation addendum 004)

## Reporting rules

No number in this document is invented. Every result cites where it was measured.
Where measurement was impossible, that is stated explicitly.

## Build 004 — end-to-end instrumentation and adaptive response

Build 004 extends the instrumentation so the physical test matrix can produce
the full metric set, without introducing any unmeasured claim:

- **Full-pipeline percentiles**: `onFrameProcessed` now feeds a dedicated
  `pipelineLatency` histogram, exposed as `performance.pipelineMedianMs` /
  `performance.pipelineP95Ms` (report fields `pipelineMedianMs`/`pipelineP95Ms`)
  — acquisition → pixel conversion → detection → landmarks → alignment →
  tracking → transformation → compositing, as one p50/p95 pair.
- **Thermal state**: `CameraEngine` registers a
  `PowerManager.OnThermalStatusChangedListener` (API 29+; -1/`unknown` on
  older APIs) and the last status is carried in every snapshot and report
  (`thermalStatus`, `thermalStatusName`). Battery impact itself still requires
  the `dumpsys batterystats` procedure (DV-14); no estimate is offered.
- **Adaptive response**: `ThermalPolicy` maps the status to a skip bias that is
  a floor on the load-driven skip level of `AdaptiveFrameGate` (ADR 0018) —
  the pipeline now responds to device capability (load), thermal conditions,
  and each frame's cost, without ever trading visual correctness for FPS
  (dropping frames degrades responsiveness, not quality).
- **Acceleration evidence**: the report's model block records requested vs
  effective acceleration per model, so NNAPI delegate fallbacks are visible
  per device instead of assumed.
- **What remains not measured**: everything on-hardware (see the explicit
  list below — unchanged by this build; no physical device was attached to
  any Build 004 environment).

### Build 004 qualification instrumentation (added on the same branch)

- **Session duration**: `PerformanceMonitor` records the first delivered frame
  on its monotonic clock; `performance.sessionSeconds` (report field
  `sessionSeconds`) measures the live session without wall-clock reads.
- **Sample counts**: `performance.pipelineSampleCount` (report
  `pipelineSampleCount`) states how many samples back the pipeline percentiles.
  All latency histograms are 120-sample ring buffers, so sample counts are
  bounded by 120 and the count is reported alongside every percentile read.
- **Backpressure indicator**: the adaptive gate publishes its effective skip
  level every frame; `performance.gateSkipLevel` (report `gateSkipLevel`,
  0 = full rate) distinguishes deliberate load shedding from camera-side drops,
  which CameraX does not expose (documented limitation, unchanged).
- **Mesh-copy duration (Build 003.2 fix qualification)**:
  `GpuWarpRenderer` times its slot-owned mesh vertex-array copy and reports it
  through the `warp_mesh_copy` warp stage (report
  `warp.meshCopyMedianMs`/`meshCopyP95Ms`, overlay "MeshCopy"). Distinctions:
  - **Copy duration** — measured: analyzer-side `System.arraycopy` of the five
    504-float vertex arrays into slot-owned storage, per submission.
  - **Memory footprint** — static: 3 pooled slots × 5 × 504 floats ≈ 30 KB
    once, allocated at pool creation; zero per-frame allocation.
  - **GPU rendering duration** — **unavailable in-app**: GLES 2.0 provides no
    accurate CPU-side draw timing and no timer-query support is implemented;
    substituting an estimate would violate the reporting rules. GPU cost is
    qualified on hardware via `adb shell dumpsys gfxinfo` (framestats,
    janky-frame percentiles) per docs/TEST_PLAN.md — recorded as evidence, not
    as an in-app number.
- **JVM smoke bound**: `SlotMeshFillTest` asserts the 504-vertex fill median
  stays far below 1 ms on the JVM (regression bound only — explicitly not a
  hardware measurement; the on-device truth is the `warp_mesh_copy` histogram).
- **Build provenance**: the app embeds its version name and the short git
  commit SHA at build time (`BuildConfig.VERSION_NAME`/`GIT_COMMIT`, resolved
  from the checkout at configuration time); every report's device block cites
  them (`appVersion`, `gitCommit`), so evidence is attributable to an exact
  build. `refreshRateHz`, `glEsVersion` and `totalRamMb` complete the device
  metadata required by the compatibility matrix.

## Integration stabilization (Build 003.2)

The Build 003.2 integration audit found and fixed one cross-thread defect in
the renderer submission path: the GL thread could read the analyzer thread's
reusable `MaskMesh` arrays after the next frame's mask generation had started
overwriting them. Submissions now copy the mesh vertex arrays into
slot-owned, pre-allocated storage (`SlotMeshFill`, docs/DECISIONS/0013). The
copy is O(mesh) — five arrays × 504 floats ≈ 10 KB per active frame — and is
**not** included in any reported warp-stage number (it happens on the
renderer-submission path alongside the existing `warp_copy` timing). The
on-device cost will be visible in the `warp_copy` median/p95 during device
qualification; no number is claimed here.

## What has actually been measured (and where)

### CI-verified automated results (GitHub Actions, ubuntu-latest, JDK 17)

All four checks pass on the delivery branch. Reference run:
[Android CI run 50122380728](https://github.com/cybersavaged/CallMeLive/actions/runs/50122380728)
(head `0e4e0a4`, Build 004 branch, 2026-12-17):

| Check | Result |
|---|---|
| `:app:assembleDebug` | SUCCESS |
| `:app:assembleRelease` | SUCCESS (minify + resource shrink) |
| `:app:testDebugUnitTest` | SUCCESS — 157 tests, 0 failures, 0 skipped (32 suites) |
| `:app:lintDebug` | SUCCESS |

Model-binary validation results (Build 004, from the CI test run over the
real vendored binaries — the only execution environment available):

| Fact | Detection | Mesh |
|---|---|---|
| Schema version | 3 | 3 |
| Input contract | `[1,128,128,3]` float32 | `[1,192,192,3]` float32 |
| Output contracts | `[1,896,16]` + `[1,896,1]` | `[1,1,1,1404]` + `[1,1,1,1]` |
| I/O quantization | none declared | none declared |
| Internal storage | FLOAT16 kernels + INT32 constants | FLOAT32 + INT32 constants |
| Operator codes | 9 | 6 |
| Digest pins | both match `MODEL_LICENSE_REGISTER.md` |

(The mesh output shapes were initially assumed to be `[1,1404]`/`[1,1]`;
parsing the actual binaries corrected them to 4-D — the on-device
`ModelContract` was aligned before any device ever ran, avoiding a
guaranteed UNAVAILABLE degradation.)

The unit-test breakdown per suite is in `docs/TEST_PLAN.md`.

Earlier runs on the branch also exposed and fixed two transient runner-side
failures (a Maven Central 429 during dependency resolution and an initial
non-hermetic Robolectric setup); the reference run above is fully hermetic:
no network access is required after dependency resolution.

CI is the only build/test execution environment available for this delivery:
the working sandbox has no JDK, no Android SDK, and no shell network access, so
no local Gradle invocation was possible. This is not a device test result.

### What has NOT been measured yet (explicit)

- **On-device inference latency** (detection / landmarks / total): not measured.
  No physical device or emulator was attached to any environment used in this
  delivery. The Build 003.1 measurement methodology below defines exactly how
  these numbers are produced; the diagnostics overlay and the JSON validation
  report print median/p95 for every stage.
- **Sustained FPS on hardware**: not measured (same reason).
- **Battery, thermal, CPU/GPU/NPU utilization**: not measured.
- **Build 003 warp/composite latency on any device**: not measured. The Build
  003 delivery environment has no device, and the sandbox/CI cannot execute
  camera pipelines. The instrumentation below exists so the physical test
  matrix can produce these numbers; **no estimate is offered in their
  place**.

Any latency/FPS figures for real devices will be appended here with device
model, Android version, build type, and session conditions when the physical
test matrix is executed.

## Measurement methodology (Build 003.1)

Each metric below has a defined instrument, procedure, and evidence format
(full details in docs/TEST_PLAN.md "Measurement procedures per metric";
scenarios in docs/DEVICE_VALIDATION_REPORT.md). Evidence is captured with the
in-app JSON report (`callmelive-device-report/2` since Build 004; docs/DECISIONS/0012):
`Save report` → `adb pull .../files/validation/report-*.json`.

| Metric | Instrument | Evidence |
|---|---|---|
| Actual preview FPS | In-app `FpsMeter` (2 s sliding window) | report `performance.cameraFps`; cross-check `dumpsys gfxinfo framestats` |
| Frame drops | `PerformanceMonitor.framesDropped` (adaptive-gated frames counted) | report `framesDelivered` / `framesDropped` |
| Face perception latency | `PerformanceMonitor` perception histograms | report `perception.{detection,landmark,tracking,total}{Median,P95}Ms` |
| Warp geometry latency | `onWarpStage(GEOMETRY)` | report `warp.geometry{Median,P95}Ms` |
| Mask generation latency | `onWarpStage(MASK)` | report `warp.mask{Median,P95}Ms` |
| Compositing latency | `onWarpStage(COMPOSITE)` (CPU reference) | report `warp.composite{Median,P95}Ms` |
| Texture upload / slot copy | `onWarpStage(COPY)` | report `warp.copy{Median,P95}Ms` |
| GL rendering latency | Not timed in-app (GL thread); `adb shell dumpsys gfxinfo` percentiles + janky-frame count | gfxinfo output stored with the session evidence |
| End-to-end frame latency | Analyzer-thread full pipeline histogram (Build 004: `pipelineLatency` fed by `onFrameProcessed`); display-interval component still derived | report `pipeline{Median,P95}Ms`; camera-to-display timestamp delta remains an estimate until instrumented |
| p50 / p95 | `LatencyHistogram` (120-sample ring, sorted-copy percentiles) | All `*MedianMs` / `*P95Ms` report fields |
| Memory | `ActivityManager.MemoryInfo` in-report + `adb shell dumpsys meminfo` | report `memory.*`; meminfo before/after leak scenarios |
| Battery | `adb shell dumpsys battery` (+ `batterystats` reset/charged diff) | DV-14 marks at 0/1/3/5 min |
| Thermal | In-app `PowerManager` thermal status (API 29+, Build 004) + `adb shell dumpsys thermalservice` | report `thermalStatus`/`thermalStatusName`; DV-14 marks, correlated with FPS to expose throttling |

Methodology rules: one report JSON per checkpoint; ≥ 2-minute sessions (5 for
battery/thermal); brightness fixed at 50%; conditions recorded in the
execution log; emulator reports never recorded as device results.

## In-app measurements available today

The diagnostics system (rendered in the debug overlay, exportable as JSON via
the `Save report` button — docs/DEVICE_VALIDATION_REPORT.md) reports, per
session:

- Camera FPS (2 s sliding window), frames delivered/dropped (gated frames count
  as dropped), average/max pipeline processing time, camera init time.
- Perception stage latencies with median and p95 over the last 120 processed
  frames: detection, landmarks (mesh), tracking, perception total.
- Build 003 warp stage latencies with median and p95 over the last 120
  processed frames (`performance.WarpStage` measurement points):
  - `warp_geometry` — face-frame projection + displacement + validation +
    smoothing (FaceWarpEngine)
  - `warp_mask` — feathered mask generation (FaceMaskGenerator)
  - `warp_composite` — CPU-reference compositing when that mode is selected
  - `warp_copy` — pixel copy into renderer slots on the GPU path
  - (the GL draw itself is not timed in-app; use `adb shell dumpsys gfxinfo`
    on hardware)
- Perception status (`active` / `unavailable` / `idle`), smoothed face
  confidence, face-loss and face-recovery event counts.
- Build 004 additions: full-pipeline median/p95, last thermal status (+name),
  and — in the JSON validation report — the verified model-evidence block
  (per-model digest, contract flag, requested vs effective acceleration).

These are the instruments for the device test matrix; they are honest
measurements, not simulated ones.

Measurement caveats carried over from the Build 001 report (still true):

- The FPS figure measures the analysis stream (camera timestamps as delivered
  to `ImageAnalysis`), not display refresh — the two track each other closely
  at steady state but can diverge during surface transitions.
- System-level dropped frames inside CameraX are not observable via public
  API; only pipeline-owned drops are counted.

## Performance architecture decisions relevant to the target

- Analysis stream is bounded by `STRATEGY_KEEP_ONLY_LATEST`: the queue can hold
  at most one frame; stale frames are dropped by CameraX, never queued up.
- An additional adaptive gate (`AdaptiveFrameGate`) drops analyzer frames when
  the measured pipeline average exceeds the 33 ms frame budget (2× over budget
  → process every 3rd frame), with hysteresis to avoid oscillation. Dropped
  frames are counted, so sustained-throughput numbers remain truthful.
- All perception work runs on a dedicated `HandlerThread`
  (`callmelive-analysis`); the UI thread never performs inference.
- Per-frame allocations are avoided: YUV plane buffers, the ARGB int array, and
  the frame bitmap are reused across frames on the analyzer thread.
- 30 FPS evaluation goal: the initial analysis resolution is the CameraX
  default (640×480-class). If on-device median perception total exceeds
  the budget on capable hardware, the documented levers are (in order): GPU
  delegate for the detector, detector stride skipping (landmarks every Nth
  frame), and lower analysis resolution. None of these trade-offs have been
  exercised yet on hardware.

## Build 003 performance design (targets, not measurements)

- Budget split: 33.3 ms total frame budget at 30 FPS; **10 ms target for warp
  + compositing** (geometry, mask, composite/copy combined). The 468-vertex
  displacement and 970-triangle mask/raster work are O(mesh) with reusable
  buffers — no per-frame array allocation in the engine, mask generator, or
  renderer submission path.
- Zero intensity and disabled effect short-circuit **before** any geometry
  work: no plan is produced, the GL overlay is hidden, and the preview shows
  the original camera image untouched.
- The adaptive frame gate and `KEEP_ONLY_LATEST` strategy from Build 002 are
  unchanged and continue to bound end-to-end latency on the analyzer thread.
- GPU path work per active frame: one texture upload (analysis frame, size
  change detected) + two draw calls (background quad, warped mesh). Texture
  upload dominates; it is the measured `warp_copy`-adjacent cost to watch on
  hardware.
- All targets above are design goals. None has been validated on hardware;
  see the explicit not-measured list.

## Device test matrix (to be executed)

| Tier | Example devices | Expectation to validate |
|---|---|---|
| Low (4× A53-class) | e.g. Moto G series | 15–24 FPS with adaptive gating active, graceful degradation |
| Mid (6–7× mid-core) | e.g. Pixel 6a, Galaxy A54 | ~30 FPS sustained perception |
| High (8-gen-class) | e.g. Pixel 8/9 Pro, Galaxy S24 | 30 FPS with headroom; GPU delegate evaluation |

Procedure, conditions, and acceptance gates: `docs/TEST_PLAN.md`.
