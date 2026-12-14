# 0011 — GPU warp renderer layered over the CameraX preview

Date: 2026-12-14 · Status: Accepted · Build: 003

## Decision

Implement the visible warped preview as a `GLSurfaceView` (`GpuWarpRenderer`)
placed directly on top of the existing `PreviewView` in the activity layout,
instead of replacing `PreviewView` with a full custom camera GL pipeline.

- `PreviewView` keeps rendering the **original** camera frame (unchanged from
  Build 002; docs/DECISIONS/0004 remains in force for the base preview).
- When the warp stage produces a plan (transformation enabled + face present),
  `WarpRenderStage` copies the analysis frame pixels into a small pooled slot
  and submits it (with the warp mesh and mask) to `GpuWarpRenderer`, which
  draws: (1) a full-screen background quad sampled from the frame texture with
  the same fill-center crop, rotation and front-camera mirroring as
  `PreviewView` (pure math in `WarpViewport`, unit-tested), then (2) the
  deformed mesh triangles with per-vertex feather alpha, texturing each
  triangle from its undisplaced source positions in the same texture.
- When no plan is active, the GL view is hidden (`View.GONE`) and the user sees
  the untouched `PreviewView` — this is the "return to original preview" path,
  including zero intensity and face loss.
- Render mode is `RENDERMODE_WHEN_DIRTY`; `preserveEGLContextOnPause` is set;
  context loss is handled by rebuilding all GL resources in
  `onSurfaceCreated`; frame slots form a fixed pool of 3 (full pool → drop,
  counted in `droppedSubmissions`); all GL work happens on the GL thread, the
  main thread only touches view visibility.
- A deterministic CPU reference rasterizer (`FaceCompositor`, pure Kotlin,
  unit-tested) exists as a separate compositing layer for correctness work; it
  is selectable per app run (`FaceCompositorStage.Mode`) but the shipped
  default is the GPU path.

## Rationale

- A custom CameraX → GL camera pipeline (replacing `PreviewView`) would
  re-implement surface lifecycle, crop/scale and rotation logic that CameraX
  already owns, with high regression risk against a green Build 002.
- Overlaying a GL view keeps the verified camera path untouched while the warp
  output still reaches the visible preview (the GL view is opaque and covers
  the preview whenever a warped frame is displayed).
- Analysis-frame resolution (640×480-class) is sufficient for the warp texture;
  the preview keeps CameraX's full-quality stream behind it.

## Limitations (explicit)

- The GL view re-renders the analysis frame rather than the preview stream, so
  the warped preview has the analysis resolution (upscaled by the GPU), not
  the camera's full preview resolution. Visual quality on hardware is **not
  yet validated** (no device testing performed for Build 003).
- GLSurfaceView EGL behavior on real devices (context loss frequency,
  `setZOrderMediaOverlay` interactions) requires the physical test matrix.
- The CPU reference path is not wired to the live preview by default; it is a
  correctness layer and test harness.

## Consequences

- `WarpRenderer` (interface: `submit / setActive / release`) is the seam;
  `GpuWarpRenderer` is one implementation, a future full-frame GL camera
  pipeline can replace it without touching the transformation or compositing
  stages.
- Frame ownership: pixels are **copied** into pooled slots owned by the
  renderer; the analyzer thread never retains a submitted slot, and the
  `PixelFrame` dispatch-scoped validity contract is preserved
  (`WarpLifecycleTest` covers disabled/face-loss/release paths).
