# CallMeLive — Architecture (BUILD 003, addenda 003.1–003.2, validation addendum 004)

## Goals for this build

A reproducible native Android foundation with a working live camera preview, a
fully on-device face perception engine (detection, landmarks, alignment,
temporal tracking) fed by real camera pixels, and — new in Build 003 — a real-
time, fully offline **face warp & compositing engine** (first effect: face
width) layered behind the existing `FaceTransformer` contract, with a GPU
renderer integrated into the visible preview and a deterministic CPU reference
rasterizer for correctness testing.

Build 004 adds the validation/qualification layer on top without changing the
architecture: verified model-binary contracts at runtime, an opt-in hardware-
acceleration seam with a guaranteed CPU fallback (ADR 0016), thermal-adaptive
frame gating (ADR 0018), geometrically consistent primary-face selection in
the tracker, full-pipeline p50/p95 instrumentation, and a richer
machine-readable device-validation report (schema v2).

## Model validation & acceleration (Build 004)

- **Model contract checks** (docs/DECISIONS/0017): at perception creation
  time, each vendored `.tflite` binary is digest-verified against its pinned
  SHA-256 (`BlazeFaceDetector.MODEL_SHA256`, `FaceMeshLandmarker.MODEL_SHA256`)
  and its interpreter tensor shapes/dtypes are checked against the expected
  input/output contract. A violation closes the runner and degrades perception
  to UNAVAILABLE — a wrong or corrupted binary can never silently produce
  garbage detections. CI additionally parses the raw flatbuffers
  (`TfLiteModelInspector`, `ModelBinaryValidationTest`), so schema version,
  tensor shapes, quantization and operator codes are structurally asserted
  against the real vendored bytes, not against mock artifacts.
- **Acceleration seam** (docs/DECISIONS/0016): `LiteRtModelRunner` accepts an
  `AccelerationMode` (CPU default, NNAPI on API 27+). A delegate that fails at
  init falls back to CPU; a delegate that fails **during inference** is
  permanently torn down, the runner downgrades to CPU for the rest of the
  session, and the error is rethrown into the perceiver's existing per-frame
  error handling. GPU delegates remain deliberately unimplemented until
  measured on the device matrix. The actual mode in use is exposed as
  `effectiveMode` and recorded in the device-validation report.
- **Thermal gating** (docs/DECISIONS/0018): `CameraEngine` registers a
  `PowerManager.OnThermalStatusChangedListener` (API 29+) for its lifetime;
  `ThermalPolicy` maps the status to a skip bias that acts as a **floor** on
  the load-driven skip level in `AdaptiveFrameGate` (thermal can tighten the
  gate, never loosen it). The last observed status is recorded in the report.

## Module layout

BUILD 002 remains a single Gradle module (`:app`) with strict package boundaries.
The package structure is the module map; splitting into Gradle modules happens
when a boundary earns its own build cache and API surface (see docs/DECISIONS/0003).

```
com.callmelive
├── ui             MainActivity, permission flow, warp controls, diagnostics (extended)
├── camera         CameraEngine (CameraX), pixel acquisition, YUV       (extended)
├── pipeline       FramePipeline + PipelineStage contract               (present)
├── perception     FacePerceiver, detector, mesh, aligner, tracker      (real)
├── runtime        LiteRtModelRunner (inference runtime wrapper)        (present)
├── transformation FaceWarpEngine, effects, topology, mask, warp stage   (real, BUILD 003)
├── compositor     FaceCompositor (CPU reference) + compositing stage    (real, BUILD 003)
├── rendering      WarpRenderer, GpuWarpRenderer (GL ES), WarpViewport   (real, BUILD 003)
├── recording      reserved — no code yet
├── streaming      reserved — no code yet
├── performance    FpsMeter, PerformanceMonitor, LatencyHistogram       (extended)
├── privacy        CameraPrivacyPolicy runtime guard                    (present)
└── diagnostics    DiagnosticsCollector, device-validation report export (BUILD 003.1)
```

## Data flow (BUILD 002)

```
Camera (CameraX, Preview + ImageAnalysis)
  → Frame acquisition (ImageAnalysis, KEEP_ONLY_LATEST, YUV_420_888,
    dedicated HandlerThread, adaptive frame gate)
    → Pixel acquisition: copy YUV planes → ARGB bitmap (reused, thread-confined)
    → Face perception (on-device, synchronous on the analyzer thread):
        BlazeFace detection → alignment ROI → 468-point mesh → temporal tracking
      → Transformation (FaceWarpStage: landmarks → WarpPlan, BUILD 003)
        → Compositing   (GPU path: pixel copy into pooled slots; or CPU reference rasterizer)
          → Rendering   (GpuWarpRenderer GLSurfaceView over PreviewView; or PreviewView alone)
```

## Face warp engine (BUILD 003)

The transformation stage (`FaceWarpStage`, implements the existing
`FaceTransformer` contract) consumes the perception result and produces an
immutable, dispatch-scoped `WarpPlan` consumed by the compositing and rendering
stages. All geometry work runs on the analyzer thread; zero intensity or a
disabled effect produces **no plan and no per-frame work**.

### Components

| Component | Responsibility |
|---|---|
| `WarpParameters` | Immutable config: enabled, effect id, intensity ∈ [0,1], max displacement fraction (default 0.25, hard limit 0.5), temporal smoothing (default 0.5). `identity()` fast path. |
| `FaceWarpEffect` | Effect interface: compute per-vertex displacements for the 468 mesh vertices. |
| `FaceWidthWarp` | First effect (below). |
| `FaceWarpEngine` | Orchestrates face-space projection, displacement, degeneracy validation, temporal EMA smoothing keyed by face id; outputs `WarpMesh` (source + displaced positions). |
| `FaceMeshTopology` | Triangle connectivity of the canonical 468-point mesh + derived face-oval loop (docs/DECISIONS/0010). |
| `WarpGeometry` | Pure math: face-local frame (center, eye-line rotation, radii), to/from face-space, signed areas, degeneracy counting. |
| `FaceMaskGenerator` | Feathered boundary mask from the displaced contour (below). |
| `FaceCompositor` | Deterministic CPU reference rasterizer (barycentric inverse mapping, nearest sampling, alpha feather blending). |
| `WarpRenderer` / `GpuWarpRenderer` | GL ES 2.0 renderer integrated into the preview (docs/DECISIONS/0011). |
| `WarpViewport` | Pure preview-mapping math: fill-center crop, rotation, mirroring (unit-tested). |

### Face width warp algorithm

1. Landmarks (frame-normalized, analysis-bitmap coordinate space) are
   converted to pixel space and projected into a **face-local frame**:
   origin at the face-oval centroid, x-axis along the eye line (landmarks
   **33** left / **263** right of the vendored `face_landmark.tflite` output,
   same pair and atan2 convention as `FaceAligner`), radii from the oval
   extent. The mapping is an exact invertible similarity transform
   (unit-tested round trip).
2. Per-vertex horizontal displacement in face space:
   `du = u · lateral(|u|) · band(v) · amount` with
   `lateral = smoothstep(0.15 → 0.55)`,
   `band = smoothstep(−1.05 → −0.30 on v) × (1 − smoothstep(0.60 → 1.05 on v))`,
   `amount = intensity × maxDisplacementFraction × faceRadiusX`.
   Central features (nose 1, eyes 33/263, mouth) stay fixed: `lateral` is 0
   for |u| < 0.15. Constants live in `FaceWidthWarp` companion and are
   unit-tested (identity at 0, monotonic, capped at max, symmetric in u).
3. Every displaced triangle is validated by comparing the **sign** of its
   signed area against the source triangle (winding in the mesh projection is
   mixed, so no fixed orientation is assumed). Degenerate/flipped triangles
   are repaired by deterministic bisection shrink of the displacement (max 6
   iterations, floor 0.02, else identity for that triangle).
4. Displaced positions are temporally smoothed (EMA, configurable, keyed by
   face id; state resets on face loss, disable, or identity).
5. `FaceMaskGenerator` extrapolates the 36 face-oval ring vertices outward
   from the face center by `featherFraction` (default 0.10) of the face radius
   **beyond the displaced contour**, forming a 72-triangle skirt: mesh alpha 1
   inside, ring alpha 0 at the skirt edge (linear feather), ring texture
   coordinates extrapolated from the source positions. No rectangular
   cutouts; the mask follows rotation and motion with the mesh.

### Landmark index provenance

No landmark index is invented. The only indices referenced by name come from
the vendored `face_landmark.tflite` output indexing and are cross-checked
against the official MediaPipe canonical face model (docs/DECISIONS/0010):
**33 / 263** (eye corners, eye-line axis — same pair as Build 002's
`FaceAligner`), **1** (nose tip, center-preservation test), **234 / 454**
(left/right outer cheek contour, symmetry test), **10** (forehead top, oval
loop start). The full triangle connectivity and the 36-vertex oval loop are
derived from the vendored topology asset, not hardcoded.

### Coordinate-system conventions

- Perception landmarks are frame-normalized in the **analysis bitmap's own
  coordinate space** (sensor orientation). They are never treated as preview
  coordinates.
- Display rotation and front-camera mirroring are applied **only in the
  renderer**, via pure `WarpViewport` transforms that reproduce PreviewView's
  fill-center crop, the CameraX clockwise `rotationDegrees` convention, and
  horizontal mirroring for front lenses — all unit-tested (`WarpRendererTest`).
- The warp plan carries `mirrored = frame.isFrontLens` so the GPU mesh path
  mirrors exactly like the background quad; CPU reference output is in
  analysis-frame space and is verified before display mapping.

### Masking & background preservation

The original camera frame is always the base layer: the GPU background pass
textures the full-screen quad from the frame itself, and only mesh triangles
(inside the feathered oval skirt) are drawn on top with per-vertex alpha.
Nothing outside the mask can change — no segmentation model is used and none
is needed. The CPU reference compositor likewise copies the source image and
blends only inside mask triangles (`FaceCompositorTest` asserts background
bytes are preserved exactly outside the warped region).

## Frame-buffer strategy (docs/DECISIONS/0007)

- The `ImageAnalysis` use case uses `STRATEGY_KEEP_ONLY_LATEST`: the in-flight
  queue holds at most one frame; stale frames are dropped by CameraX. No
  uncontrolled queue exists anywhere in the pipeline.
- An additional `AdaptiveFrameGate` skips analyzer frames when the measured
  pipeline average exceeds the frame budget, with hysteresis; gated frames are
  counted as dropped in diagnostics.
- YUV_420_888 planes are **copied** out of the `ImageProxy` into reusable
  thread-owned byte arrays (handling rowStride/pixelStride padding and both
  planar and semiplanar layouts), converted to ARGB (BT.601), and the
  `ImageProxy` is closed in a `finally` block. It is never touched afterwards.
- Pixels travel in a `PixelFrame` whose bitmap is reused for the next frame and
  valid **only during the synchronous pipeline dispatch** — the explicit
  ownership contract is documented on the class. No frame is ever persisted,
  logged, or transmitted.

## Face perception

Implementation: `OnDeviceFacePerceiver` (package `perception`), running entirely
on the analyzer thread, offline.

```
BlazeFaceDetector   models/face_detection_short_range.tflite (128x128, 896 SSD anchors,
                    anchor decoding + sigmoid + weighted NMS replicated from the
                    verified MediaPipe graph: docs/DECISIONS/0009)
FaceAligner         detection → rotated ROI (eye-line rotation, 1.5x, square long side)
FaceMeshLandmarker  models/face_landmark.tflite (192x192 crop, 468 landmarks,
                    presence flag sigmoid > 0.5)
FaceTracker         identity, EMA smoothing, IoU+distance matching, jump gating,
                    5-frame coasting grace, loss/recovery events
```

- Detection runs on a letterboxed, rotation-upright 128×128 input; coordinates
  are projected back into upright frame space by exact inverse transforms.
- Landmarks run on the aligned rotated crop; back-projection uses the exact
  inverse of the crop transform (unit-tested round trip).
- Coordinate system contract: `docs/PRODUCT_SPEC.md`.
- If the model assets or LiteRT runtime are unavailable, the perceiver degrades
  to `PerceptionStatus.UNAVAILABLE` (visible in diagnostics/UI) and emits no
  fabricated results.

## Replaceable seams

| Component | Interface | Swap mechanism |
|---|---|---|
| Camera provider | `CameraEngine` wraps CameraX | engine-level swap; pipeline untouched |
| Frame-buffer implementation | `PixelFrame` ownership contract | analyzer-level swap |
| Face detection model | `BlazeFaceDetector` (self-contained) | replace class, same output type |
| Landmark model | `FaceMeshLandmarker` | replace class, same output type |
| Inference runtime | `LiteRtModelRunner` | ONNX Runtime / ExecuTorch drop-in |
| Hardware acceleration | `AccelerationMode` (CPU / NNAPI) inside the runner | delegate change only; CPU fallback guaranteed (ADR 0016) |
| Tracking | `FaceTracker` (pure Kotlin) | replaceable without touching models |
| Warp effect | `FaceWarpEffect` | add an implementation, select by id |
| Warp renderer | `WarpRenderer` (`GpuWarpRenderer` today) | full GL camera pipeline drop-in |
| Compositing mode | `FaceCompositorStage.Mode` (GPU / CPU_REFERENCE) | per-run selection |

The transformation stage consumes `FacePerceiver.latestResult` (an immutable
snapshot); no camera or analyzer changes were required beyond carrying the
lens facing on `CameraFrame` (additive field, used for mirroring).

## Diagnostics

`PerformanceMonitor` records: camera FPS, frames delivered/dropped, avg/max
pipeline time, camera init time, perception stage latencies (detection,
landmarks, tracking, total), and — since Build 003 — warp stage latencies
(geometry, mask, composite, copy) as median/p95 over a 120-frame ring buffer,
perception status, smoothed confidence, and face loss/recovery counts.
Since Build 004 it also records the **full-pipeline p50/p95**
(`PerformanceSnapshot.pipelineMedianMs/pipelineP95Ms`) and the last observed
thermal status. Diagnostics contain **no** image data, coordinates, or
biometric information.

Since Build 003.1 the diagnostics layer can also export a **device-validation
report** (`Save report` button → JSON in the app-private
`files/validation/` directory, retrieved with `adb pull`;
docs/DECISIONS/0012): static device facts (manufacturer, model, Android/SDK,
hardware, SOC on API 31+, ABIs, display geometry, emulator flag) plus the live
performance snapshot, `schema: callmelive-device-report/1`. Since Build 004
the report is `callmelive-device-report/2` and additionally carries a verified
model-evidence block (per-model digest, contract status, requested vs
effective acceleration) plus full-pipeline percentiles and thermal status.
The qualification addendum (docs/DECISIONS/0019) completes the evidence set:
build provenance (`appVersion`, embedded git commit), device metadata
(refresh rate, GLES version, total RAM), session duration, pipeline percentile
sample counts, the adaptive gate's skip level, and the renderer's mesh-copy
median/p95 (the Build 003.2 slot-ownership copy, timed on the analyzer thread
via an optional renderer callback). GPU draw time is deliberately not
estimated in-app — it is qualified on hardware via `dumpsys gfxinfo`.
The report is the
evidence format for the physical-device qualification procedure
(docs/DEVICE_VALIDATION_REPORT.md, docs/DEVICE_COMPATIBILITY_MATRIX.md) and
carries counters and device identifiers only.

## Camera engine (docs/DECISIONS/0001)

CameraX was selected over raw Camera2 for BUILD 001 and retained for BUILD 002:

- Lifecycle-aware binding (`bindToLifecycle`) removes an entire class of resource leaks.
- `PreviewView` handles surface management, scaling/cropping, and rotation correctly.
- `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST` gives the frame stream the AI
  pipeline will consume, with system-managed backpressure.
- Raw Camera2 remains reachable later via `camera-camera2` interop for per-frame
  control (exposure, OIS readout) if quality work requires it.

Engine behavior:

- Front camera is the default (product: face transformation).
- `start/stop/switchCamera` rebind use cases explicitly; `unbindAll()` releases
  camera resources even on error paths; `release()` (called from
  `Activity.onDestroy`) also stops the analyzer thread.
- State machine: `Idle → Starting → Running | Error`, delivered on the main thread.
- On lifecycle STOP the activity stops the engine and resumes it on START — the
  camera is never held in the background.
- All perception/analysis work runs on the dedicated `callmelive-analysis`
  `HandlerThread`; the main thread executor is used only for camera binding.

## Rendering (docs/DECISIONS/0004, docs/DECISIONS/0011)

The base preview is still `PreviewView` (GPU-composited by the system); the
perception engine does not render. Build 003 adds `GpuWarpRenderer`, a
`GLSurfaceView` layered above the preview that displays the warped result
whenever a warp plan is active and hides itself (revealing the untouched
`PreviewView`) when the transformation is disabled, intensity is zero, or the
face is lost — the "return to original preview" guarantee. GL resources are
rebuilt on context loss, released in `release()`, and the frame-slot pool is
fixed at 3 entries (drops are counted). A deterministic CPU reference
rasterizer (`FaceCompositor`) is kept as a separate, unit-tested correctness
layer and can be selected as the compositing mode per run.

### Frame ownership (Build 003 additions, corrected in 003.2)

The `PixelFrame` dispatch-scoped validity contract is unchanged. The warp plan
and all mesh arrays are created and consumed within one analyzer dispatch.
`WarpRenderStage` **copies** pixels into a pooled, renderer-owned slot before
submitting. Build 003.2 fixed an integration defect found in the audit: the
renderer's slot also retained a *reference* to the analyzer thread's reusable
`MaskMesh` arrays, so the GL thread could draw geometry that the next frame's
mask generation was already overwriting (one-frame-lagged warp geometry).
Submissions now copy the mesh vertex arrays into slot-owned storage at
submit time (`SlotMeshFill`; `SlotMeshFillTest`), matching the pixels rule.
The triangle index list is immutable after construction and is shared by
reference. The renderer keeps at most one `displayed` slot alive (recycled
only when replaced) and never retains a `PixelFrame`. `WarpLifecycleTest`
covers disabled, face-loss, invalid-pixel, slot-clearing, release, and
mid-stream parameter-change paths.

### Integration audit (Build 003.2)

End-to-end audit of camera → `PixelFrame` → perception → tracking →
transformation → compositing → GPU rendering → visible preview, performed on
the integrated `main` (commit after PR #4):

- **Backpressure**: `STRATEGY_KEEP_ONLY_LATEST` + `AdaptiveFrameGate` — correct;
  gated frames counted as dropped.
- **Frame ownership**: planes copied before `ImageProxy.close()`; bitmap and
  arrays confined to the analyzer thread; `PixelFrame.invalidate()` in a
  `finally`; all stages check `isUsable()`.
- **Thread safety**: perception `latestResult`, warp `latestPlan`, compositor
  output and renderer slot are all produced and consumed within one
  synchronous analyzer dispatch (pipeline stages run in order on one thread);
  the only cross-thread boundary is the renderer submission pool, which is
  atomic and copy-based (see above).
- **Face loss**: null plan → renderer deactivated → original preview; temporal
  state reset on identity/loss; loss/recovery counters in diagnostics.
- **Renderer lifecycle**: `RENDERMODE_WHEN_DIRTY`, context rebuild in
  `onSurfaceCreated`, counted drop-on-full pool, release teardown, `@Volatile`
  slot cleared on activity destroy.
- **Privacy**: no pixel/landmark logging anywhere in the pipeline; the
  validation report export carries counters and device identifiers only.
- **Placeholder audit**: no placeholder stages in the shipped path; the CPU
  reference compositor is an intentional, selectable correctness layer, and
  diagnostics label the warp mode honestly.

The one verified defect (mesh-array cross-thread reuse) was fixed in this
build; everything else passed the audit unchanged.

## Adaptive FPS

`AdaptiveFrameGate` (camera package) drops analyzer frames when the measured
pipeline average exceeds the 33 ms budget (skip 1-in-2, then 1-in-3), with
hysteresis. Since Build 004 (docs/DECISIONS/0018) a thermal skip bias derived
from `PowerManager` thermal status (API 29+) acts as a floor on that skip
level: thermal state can tighten gating, never loosen it. Gating decisions and
drops are visible in diagnostics. Real on-device FPS behavior is pending the
physical test matrix (`docs/PERFORMANCE_REPORT.md`).

## Dependencies

Managed in `gradle/libs.versions.toml`:

| Dependency | Why |
|---|---|
| androidx.core-ktx, appcompat, activity-ktx, lifecycle-runtime-ktx | AndroidX baseline |
| material, constraintlayout | UI only |
| camera-core / camera-camera2 / camera-lifecycle / camera-view 1.4.1 | Camera pipeline |
| org.tensorflow:tensorflow-lite 2.16.1 | On-device inference runtime (Apache-2.0) — see docs/DECISIONS/0008 |
| junit, robolectric, androidx.test (test only) | JVM + Robolectric tests |

No networking, DI, Rx/Coroutines, or image-processing libraries are included.
Model binaries are vendored in `app/src/main/assets/models/` and registered in
`docs/MODEL_LICENSE_REGISTER.md`.
