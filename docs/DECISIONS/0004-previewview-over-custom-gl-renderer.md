# ADR 0004 — PreviewView rendering now; OpenGL ES renderer later

- Status: Accepted (BUILD 001)
- Context: BUILD 001 must maximize visual quality of the preview without building
  a GPU engine the current pipeline cannot feed.

## Decision

Render with `PreviewView` (CameraX). Defer a custom renderer until the compositor
produces frames. When it does, prefer OpenGL ES (with EGL consumer surfaces) over
Vulkan for the first custom renderer.

## Rationale

- Today no code transforms pixels, so a custom GL/Vulkan renderer would only
  re-implement what the system compositor already does — risk without benefit.
- `PreviewView` uses a `SurfaceView` when possible (best performance/latency and
  power) and falls back to `TextureView`.
- For the future renderer: OpenGL ES has the shortest path to CameraX interop
  (`Preview.SurfaceProvider` + `SurfaceTexture`/`ImageReader` EGL consumers),
  broad shader-based YUV handling, and wide device support. Vulkan is a candidate
  for a later high-performance compositor but its tooling/validation burden on a
  fragmented device base is not justified first.

## Consequences

- Positive: correct, high-quality preview in BUILD 001 with near-zero rendering
  code; clear insertion point (`rendering.FrameRenderer`) for the AI pipeline.
- Negative: rendering stack will change once compositing lands; rotation and
  scaling logic must then be handled in our renderer.
