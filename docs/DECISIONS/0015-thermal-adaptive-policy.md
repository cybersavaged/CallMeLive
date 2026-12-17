# 0015 — Thermal-adaptive frame gating

Date: 2026-12-17 · Status: Accepted · Build: 004

## Context

Build 004 requires adaptive processing that responds to device capability,
thermal conditions and pipeline load. The load-based `AdaptiveFrameGate`
(exists since Build 002) already reacts to measured pipeline cost with
hysteresis. Thermal state was unhandled: under sustained load a device can
reach SEVERE/CRITICAL thermal status even when the pipeline budget is met,
and continuing full-rate processing there accelerates throttling and battery
drain.

## Decision

- `ThermalPolicy` maps `PowerManager.THERMAL_STATUS_*` to a skip bias:
  SEVERE → process 1 of 2 frames; EMERGENCY and above → 1 of 3; below
  SEVERE → no bias. Pure Kotlin, unit-tested.
- The bias is applied inside `AdaptiveFrameGate` as a floor on the
  load-driven skip level: thermal state can only tighten, never loosen, a
  load-based decision. Hysteresis semantics are unchanged.
- `CameraEngine` registers a `PowerManager.OnThermalStatusChangedListener`
  on API 29+ when the camera starts and removes it on stop/release; the
  current status is also fed to `PerformanceMonitor` so the device
  validation report records the thermal context of every measurement.
- On API 26–28 the listener is absent and behavior is identical to
  Build 003 (load-based gating only); the snapshot reports `thermalStatus = -1`.

## Consequences

- Frames may be dropped under thermal pressure; this reduces effective FPS
  but never changes per-frame visual quality (correctness before FPS).
- The recorded thermal status alongside latency percentiles makes every
  future device measurement interpretable (a p95 measured at SEVERE thermal
  is not comparable to one measured at NONE).
- No new permissions or dependencies.
