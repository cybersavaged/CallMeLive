# ADR 0001 — CameraX over raw Camera2 for the camera engine

- Status: Accepted (BUILD 001)
- Context: BUILD 001 needs live front/rear preview, correct orientation, frame
  timestamps, lifecycle safety, and a frame stream a future AI pipeline can consume.

## Decision

Use CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`)
with `PreviewView` for rendering and `ImageAnalysis` for frame acquisition.

## Rationale

- `bindToLifecycle` eliminates the largest class of Camera2 bugs: leaks and
  use-case/surface lifetime mismatches across configuration changes.
- `PreviewView` solves display scaling/cropping and rotation correctly on all
  supported devices, which is exactly the acceptance criteria of this build.
- `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST` provides managed backpressure — the
  behavior the AI pipeline needs (always process the newest frame, drop stale).
- Raw Camera2 would grant finer control (per-frame ISO/exposure, OIS metadata,
  manual sensor timing) at a large implementation cost with no payoff before
  quality tuning begins.

## Consequences

- Positive: faster correct implementation, fewer device-specific bugs, built-in
  lifecycle safety.
- Negative: abstraction over Camera2 hides some device-specific controls.
- Escape hatch: CameraX ships `camera-camera2` interop (`Camera2Interop`) to set
  Camera2 capture-request keys when quality tuning requires it, without replacing
  the engine.

## Alternatives considered

- Raw Camera2: rejected for BUILD 001 (complexity, leak risk, slower path to a
  working preview). Re-evaluate for capture-level control in a quality build.
- Libstreaming/ffmpeg-based pipelines: rejected — wrong abstraction for preview
  and would add heavyweight unvetted dependencies.
