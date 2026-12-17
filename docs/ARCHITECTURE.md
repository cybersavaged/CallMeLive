# CallMeLive — Architecture (BUILD 002)

## Goals for this build

A reproducible native Android foundation with a working live camera preview, and
a fully on-device face perception engine (detection, landmarks, alignment,
temporal tracking) fed by real camera pixels — with clean boundaries where the
Build 003 transformation stage will attach, without prematurely building it.

## Module layout

BUILD 002 remains a single Gradle module (`:app`) with strict package boundaries.
The package structure is the module map; splitting into Gradle modules happens
when a boundary earns its own build cache and API surface (see docs/DECISIONS/0003).

```
com.callmelive
├── ui             MainActivity, permission flow, diagnostics overlay   (present)
├── camera         CameraEngine (CameraX), pixel acquisition, YUV       (extended)
├── pipeline       FramePipeline + PipelineStage contract               (present)
├── perception     FacePerceiver, detector, mesh, aligner, tracker      (real)
├── runtime        LiteRtModelRunner (inference runtime wrapper)        (present)
├── transformation FaceTransformer interface + disabled stub            (interface only)
├── compositor     FrameCompositor interface + pass-through stub        (interface only)
├── rendering      FrameRenderer interface (OpenGL ES later)            (interface only)
├── recording      reserved — no code yet
├── streaming      reserved — no code yet
├── performance    FpsMeter, PerformanceMonitor, LatencyHistogram       (extended)
├── privacy        CameraPrivacyPolicy runtime guard                    (present)
└── diagnostics    DiagnosticsCollector + snapshot formatting           (extended)
```

## Data flow (BUILD 002)

```
Camera (CameraX, Preview + ImageAnalysis)
  → Frame acquisition (ImageAnalysis, KEEP_ONLY_LATEST, YUV_420_888,
    dedicated HandlerThread, adaptive frame gate)
    → Pixel acquisition: copy YUV planes → ARGB bitmap (reused, thread-confined)
    → Face perception (on-device, synchronous on the analyzer thread):
        BlazeFace detection → alignment ROI → 468-point mesh → temporal tracking
      → Transformation  (interface exists — BUILD 003)
        → Compositor    (interface exists)
          → Preview renderer (PreviewView today; OpenGL ES renderer later)
```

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
| Hardware acceleration | interpreter options inside the runner | delegate change only |
| Tracking | `FaceTracker` (pure Kotlin) | replaceable without touching models |

Build 003 will consume `FacePerceiver.latestResult` (an immutable snapshot) from
the transformation stage; no camera or analyzer changes are required.

## Diagnostics

`PerformanceMonitor` records: camera FPS, frames delivered/dropped, avg/max
pipeline time, camera init time, and perception stage latencies (detection,
landmarks, tracking, total) as median/p95 over a 120-frame ring buffer,
perception status, smoothed confidence, and face loss/recovery counts.
Diagnostics contain **no** image data, coordinates, or biometric information.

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

## Rendering (docs/DECISIONS/0004)

The preview is still rendered by `PreviewView` (GPU-composited by the system);
the perception engine does not render. The `FrameRenderer` interface marks where
a GL ES renderer will be inserted once the compositor produces frames (Build 003+).

## Adaptive FPS

`AdaptiveFrameGate` (camera package) drops analyzer frames when the measured
pipeline average exceeds the 33 ms budget (skip 1-in-2, then 1-in-3), with
hysteresis. Gating decisions and drops are visible in diagnostics. Real
on-device FPS behavior is pending the physical test matrix
(`docs/PERFORMANCE_REPORT.md`).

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
