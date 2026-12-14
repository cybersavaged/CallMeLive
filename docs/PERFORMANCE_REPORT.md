# CallMeLive — Performance Report (BUILD 001)

## Principle

Only real measurements are reported. Nothing on this page is estimated,
simulated, or copied from another project.

## What is measured, and how

| Metric | Source | Method |
|---|---|---|
| Camera FPS | `PerformanceMonitor` via `FpsMeter` | Sliding 2 s window over camera frame timestamps delivered to the analyzer |
| Frame processing time | `PerformanceMonitor` | Wall-clock duration around the pipeline call per frame (avg + max) |
| Dropped frames | `PerformanceMonitor.onFrameDropped()` | Counter of frames our pipeline marks dropped; CameraX `KEEP_ONLY_LATEST` does not expose system-level drops, so this stays 0 in BUILD 001 and is documented as a known limitation |
| Camera initialization time | `CameraEngine` | `System.nanoTime()` from `ProcessCameraProvider.getInstance` to completed `bindToLifecycle`, in ms |
| Device model / Android version | `Build.*` via `DiagnosticsCollector` | Read directly from the OS |
| Memory | `ActivityManager.MemoryInfo` | Total/available MB, low-memory flag |

The live overlay refreshes every 500 ms from these sources. All of these paths are
covered by unit tests (`FpsMeterTest`, `PerformanceMonitorTest`,
`FramePipelineTest`, `CallMeLiveApplicationTest`).

## CI build performance (measured, GitHub Actions `ubuntu-latest`, run 49195316732)

| Step | Duration |
|---|---|
| `:app:assembleDebug` + `:app:assembleRelease` | 2 m 16 s |
| `:app:testDebugUnitTest` (23 tests) | 34 s |
| `:app:lintDebug` | 24 s |

## On-device performance

**No on-device performance figures are reported in BUILD 001.** No physical device
was attached to the build environment that produced this report, so no FPS,
processing-time, or battery numbers from hardware can be truthfully claimed. The
in-app diagnostics overlay is the collection point; the first hardware session
should record its overlay values here.

## Known measurement limitations

1. The FPS figure measures the analysis stream (camera timestamps as delivered to
   `ImageAnalysis`), not display refresh — the two track each other closely at
   steady state but can diverge during surface transitions.
2. Processing time in BUILD 001 measures metadata extraction only (sub-millisecond);
   it becomes meaningful when perception lands in BUILD 002.
3. System-level dropped frames inside CameraX are not observable via public API;
   only pipeline-owned drops are counted.
4. Battery/thermal data is not collected in this build.
