# CallMeLive — Performance Report (Build 002)

## Reporting rules

No number in this document is invented. Every result cites where it was measured.
Where measurement was impossible, that is stated explicitly.

## What has actually been measured (and where)

### CI-verified automated results (GitHub Actions, ubuntu-latest, JDK 17)

All four checks pass on the delivery branch. Reference run:
[Android CI run 49199941977](https://github.com/cybersavaged/CallMeLive/actions/runs/49199941977)
(head `b3e3a57`, 2026-12-14):

| Check | Result |
|---|---|
| `:app:assembleDebug` | SUCCESS |
| `:app:assembleRelease` | SUCCESS (minify + resource shrink) |
| `:app:testDebugUnitTest` | SUCCESS — 66 tests, 0 failures, 0 skipped |
| `:app:lintDebug` | SUCCESS |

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
  delivery. `docs/TEST_PLAN.md` contains the exact procedure to produce these
  numbers; the diagnostics overlay already prints median/p95 for every stage.
- **Sustained FPS on hardware**: not measured (same reason).
- **Battery, thermal, CPU/GPU/NPU utilization**: not measured.

Any latency/FPS figures for real devices will be appended here with device
model, Android version, build type, and session conditions when the physical
test matrix is executed.

## In-app measurements available today

The diagnostics system (rendered in the debug overlay, usable on any device)
now reports, per session:

- Camera FPS (2 s sliding window), frames delivered/dropped (gated frames count
  as dropped), average/max pipeline processing time, camera init time.
- Perception stage latencies with median and p95 over the last 120 processed
  frames: detection, landmarks (mesh), tracking, perception total.
- Perception status (`active` / `unavailable` / `idle`), smoothed face
  confidence, face-loss and face-recovery event counts.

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

## Device test matrix (to be executed)

| Tier | Example devices | Expectation to validate |
|---|---|---|
| Low (4× A53-class) | e.g. Moto G series | 15–24 FPS with adaptive gating active, graceful degradation |
| Mid (6–7× mid-core) | e.g. Pixel 6a, Galaxy A54 | ~30 FPS sustained perception |
| High (8-gen-class) | e.g. Pixel 8/9 Pro, Galaxy S24 | 30 FPS with headroom; GPU delegate evaluation |

Procedure, conditions, and acceptance gates: `docs/TEST_PLAN.md`.
