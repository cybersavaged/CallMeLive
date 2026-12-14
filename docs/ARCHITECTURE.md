# CallMeLive — Architecture (BUILD 001)

## Goals for this build

A reproducible native Android foundation with a working live camera preview and clean
boundaries where on-device AI will later attach — without prematurely building any of it.

## Module layout

BUILD 001 is a single Gradle module (`:app`) with strict package boundaries. The package
structure is the module map; splitting into Gradle modules happens when a boundary earns
its own build cache and API surface (see docs/DECISIONS/0003).

```
com.callmelive
├── ui             MainActivity, permission flow, diagnostics overlay   (present)
├── camera         CameraEngine (CameraX), CameraFrame, engine states   (present)
├── pipeline       FramePipeline + PipelineStage contract               (present)
├── perception     FacePerceiver interface + no-op stub                 (interface only)
├── transformation FaceTransformer interface + disabled stub            (interface only)
├── compositor     FrameCompositor interface + pass-through stub        (interface only)
├── rendering      FrameRenderer interface (OpenGL ES later)            (interface only)
├── recording      reserved — no code yet
├── streaming      reserved — no code yet
├── performance    FpsMeter, PerformanceMonitor (real measurements)     (present)
├── privacy        CameraPrivacyPolicy runtime guard                    (present)
└── diagnostics    DiagnosticsCollector + snapshot formatting           (present)
```

## Data flow

```
Camera (CameraX)
  → Frame acquisition (ImageAnalysis, KEEP_ONLY_LATEST, YUV_420_888)
    → Face perception   (BUILD 002 — interface exists)
      → AI inference    (on-device only — interface exists)
        → Compositor    (blend transformed face into frame)
          → Preview renderer (PreviewView today; OpenGL ES renderer later)
```

Today the pipeline carries **frame metadata only** (timestamp, rotation, size, format).
The `MetadataAnalyzer` closes every `ImageProxy` in a `finally` block; no pixel buffers
are copied, retained, or logged. When perception lands in BUILD 002, the analyzer will
hand the frame to `FacePerceiver` under the same backpressure contract.

## Camera engine (docs/DECISIONS/0001)

CameraX was selected over raw Camera2 for BUILD 001:

- Lifecycle-aware binding (`bindToLifecycle`) removes an entire class of resource leaks.
- `PreviewView` handles surface management, scaling/cropping, and rotation correctly.
- `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST` gives the frame stream the AI
  pipeline will consume, with system-managed backpressure.
- Raw Camera2 remains reachable later via `camera-camera2` interop for per-frame
  control (exposure, OIS readout) if quality work requires it.

Engine behavior:

- Front camera is the default (product: face transformation).
- `start/stop/switchCamera` rebind use cases explicitly; `unbindAll()` releases
  camera resources even on error paths.
- State machine: `Idle → Starting → Running | Error`, delivered on the main thread.
- On lifecycle STOP the activity stops the engine and resumes it on START — the
  camera is never held in the background.
- Initialization duration is measured from `getInstance` to completed `bindToLifecycle`.

## Rendering (docs/DECISIONS/0004)

BUILD 001 renders with `PreviewView` (GPU-composited by the system). Building an
OpenGL ES/Vulkan renderer now would add risk with zero visual benefit because the
preview never touches our code yet. The `FrameRenderer` interface marks where a
GL ES renderer (preferred over Vulkan for this use case: broad EGL interop with
CameraX surfaces, mature YUV shader ecosystem) will be inserted once the compositor
produces frames.

## Adaptive FPS

BUILD 001 does not throttle; the camera runs at its natural range. The measurements
collected by `PerformanceMonitor` (FPS, per-frame processing time) are the input the
future adaptive controller will use. No adaptive logic is claimed in this build.

## Dependencies

Managed in `gradle/libs.versions.toml`. Deliberately minimal:

| Dependency | Why |
|---|---|
| androidx.core-ktx, appcompat, activity-ktx, lifecycle-runtime-ktx | AndroidX baseline |
| material, constraintlayout | UI only |
| camera-core / camera-camera2 / camera-lifecycle / camera-view 1.4.1 | Camera pipeline |
| junit, robolectric, androidx.test (test only) | JVM + Robolectric tests |

No networking, DI, Rx/Coroutines, ML, or image-processing libraries are included.
