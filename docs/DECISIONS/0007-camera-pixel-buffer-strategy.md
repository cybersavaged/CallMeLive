# 0007 — Camera pixel-buffer strategy

Date: 2026-12-14 · Status: Accepted · Build: 002

## Context

BUILD 001's pipeline carried metadata only. Perception needs pixels without
sacrificing lifecycle safety, backpressure, or privacy.

## Decision

- Keep `ImageAnalysis` with `OUTPUT_IMAGE_FORMAT_YUV_420_888` and
  `STRATEGY_KEEP_ONLY_LATEST` (queue depth 1; stale frames dropped by CameraX).
- Run the analyzer on a dedicated `HandlerThread` (`callmelive-analysis`), never
  the main thread.
- Inside `analyze()`: copy each YUV plane into reusable thread-owned byte arrays
  (handling `rowStride`/`pixelStride`), convert YUV_420_888 → ARGB (BT.601) into
  a reusable `IntArray` and a reused `Bitmap`, wrap in `PixelFrame`, dispatch
  synchronously through the pipeline, then close the `ImageProxy` in `finally`.
- `PixelFrame` ownership contract: valid only during the synchronous dispatch;
  the bitmap is reused for the next frame; consumers must not retain it.
  Invalidation is enforced by the engine after dispatch.
- An `AdaptiveFrameGate` skips frames when the measured pipeline average exceeds
  the 33 ms budget (hysteresis at 0.6x/1x/2x); gated frames count as dropped.

## Alternatives rejected

- `OUTPUT_IMAGE_FORMAT_RGBA_8888` (CameraX converts): simpler, but ties us to
  CameraX's conversion path and hides YUV handling we need for later zero-copy
  GPU work; explicit conversion is testable and replaceable.
- Zero-copy `ImageProxy` retention into the pipeline: violates lifetime safety
  (CameraX reuses buffers) and risks use-after-close.
