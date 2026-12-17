# CallMeLive — Device Compatibility Matrix

Status: **framework defined, no device rows executed yet.** Every row below is
**PENDING** until a physical-device session records evidence for it. Emulator
runs must never be recorded in the *Result* column of this matrix; if an
emulator is used for smoke-testing, note it in the validation report as an
emulator observation (docs/DEVICE_VALIDATION_REPORT.md explains the
automated / emulator / physical-device separation).

## How to fill a row

Each executed scenario produces a JSON evidence file (`Save report` button →
`adb pull /sdcard/Android/data/com.callmelive.debug/files/validation/`),
which contains everything this matrix asks for: model, Android version,
SDK, hardware/SOC identifiers, ABIs, display geometry, **display refresh rate,
GLES version, total RAM, app version, and the git commit the build came
from**, the full performance snapshot (including full-pipeline p50/p95 with
sample count, mesh-copy median/p95, session duration, gate skip level, and
thermal status) at capture time, and the verified model-evidence block
(digests, contract flags, requested vs effective acceleration per model).
GPU model is recorded manually when
`Build.SOC_MODEL`/`Build.HARDWARE` does not identify it (e.g. via
`adb shell dumpsys SurfaceFlinger | grep GLES`).

## Minimum supported profile

| Property | Floor | Source |
|---|---|---|
| Android version | API 26 (Android 8.0) | `minSdk` in `app/build.gradle.kts` |
| Camera | any rear- or front-facing camera (`android.hardware.camera.any`) | manifest |
| GPU | OpenGL ES 2.0 | `GpuWarpRenderer` (GL ES 2.0 shaders) |
| Inference | CPU (LiteRT/XNNPACK) default; NNAPI opt-in on API 27+ with guaranteed CPU fallback | docs/DECISIONS/0008, docs/DECISIONS/0016 |
| RAM | 2 GB practical floor (graceful-degradation path untested below 3 GB) | pending DV rows |

## Test matrix (to be executed on hardware)

| Tier | Candidate devices | Expected characteristics | Android | SoC / GPU | RAM | Display | Scenarios run | Result | Evidence | Status |
|---|---|---|---|---|---|---|---|---|---|---|
| Low | Moto G24 (Helio G85, Mali-G57), Galaxy A05 (Helio G85), Redmi 12C | 15–24 FPS with adaptive frame gating active; graceful degradation; thermal throttling visible | — | — | — | — | full DV-01…DV-16 + VQ set | — | — | **PENDING** |
| Mid | Pixel 6a (Tensor G1, Mali-G78), Galaxy A54 (Exynos 1380), Pixel 7a | ~30 FPS sustained perception; warp+composite within 10 ms target | — | — | — | — | full DV-01…DV-16 + VQ set | — | — | **PENDING** |
| High | Pixel 8 Pro (Tensor G3), Galaxy S24 (SD 8 Gen 3), Pixel 9 Pro | 30 FPS with headroom; GPU-delegate evaluation possible | — | — | — | — | full DV-01…DV-16 + VQ set | — | — | **PENDING** |

### Why these candidates

- **Low tier** exercises the adaptive frame gate (`AdaptiveFrameGate`,
  docs/ARCHITECTURE.md "Adaptive FPS") and validates the documented levers
  (detector stride skipping, lower analysis resolution) that have never been
  exercised on hardware (docs/PERFORMANCE_REPORT.md).
- **Mid tier** is the acceptance-gate reference class: median perception total
  ≤ 33 ms and warp+composite ≤ 10 ms (docs/TEST_PLAN.md).
- **High tier** measures headroom and decides whether a GPU delegate for the
  detector is worth the added complexity.
- **Build 004 note:** NNAPI acceleration is implemented behind an opt-in
  `AccelerationMode` with a permanent fallback to CPU on any init- or run-time
  failure (docs/DECISIONS/0016). No NNAPI-vs-CPU performance claim exists yet;
  each executed row must record `effectiveAcceleration` from the report, and
  the CPU/NNAPI comparison is one of the first measurements to take on the
  mid/high tiers.

### Device-specific risks to check during execution

1. **GLSurfaceView overlay compositing** on vendor-custom compositors
   (MediaTek displays, Samsung One UI): layer blending of
   `GLSurfaceView` over `PreviewView` is the least standardized path in the
   app (docs/DECISIONS/0011).
2. **Front-camera mirroring conventions** vary across OEM camera HALs; DV-10
   must confirm the warp overlay mirror axis matches the preview on each
   vendor.
3. **Thermal throttling behavior** (DV-14) differs by vendor governor; record
   sustained FPS at 1/3/5-minute marks per device.
4. **`Build.SOC_MODEL` is API 31+**; on API 26–30 devices the report records
   `socModel: "unknown"` and `hardware` becomes the primary chipset
   identifier — record the commercial chipset name manually in that case.
