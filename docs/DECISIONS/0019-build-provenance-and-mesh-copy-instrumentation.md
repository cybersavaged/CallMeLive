# 0019 — Build provenance in validation reports and mesh-copy qualification instrumentation

Date: 2026-12-17 · Status: Accepted · Build: 004 (qualification addendum)

## Decision

Three additions to the Build 004 qualification tooling (extending ADR-0012's
report methodology and ADR-0016/0017/0018's evidence axes):

1. **Build provenance is compiled into the app.** `BuildConfig` is enabled and
   carries `GIT_COMMIT` (short SHA resolved from the checkout at Gradle
   configuration time; `"unknown"` outside a git checkout) and the version
   name. `DeviceFacts` records `appVersion` and `gitCommit` in every
   validation report, making each report attributable to an exact build
   without trusting the tester's notes. The app version was bumped to
   `0.4.0-build004` accordingly.

2. **The Build 003.2 mesh-ownership fix is measurable on-device.**
   `GpuWarpRenderer` gained an optional `onMeshCopied` callback, invoked on
   the submitting (analyzer) thread with the duration of the slot-owned mesh
   copy (monotonic `System.nanoTime`, zero allocation). `MainActivity` wires
   it to the existing `PerformanceMonitor.onWarpStage(WarpStage.MESH_COPY, …)`
   path, so the report's warp block gains `meshCopyMedianMs`/`meshCopyP95Ms`
   and the diagnostics overlay shows "MeshCopy". The renderer's
   zero-per-frame-allocation guarantee is unchanged: the copy targets
   pre-allocated slot arrays.

3. **Evidence completeness fields.** `PerformanceMonitor` now records the
   session start on its monotonic clock (`sessionSeconds`), exposes the
   pipeline percentile sample count (`pipelineSampleCount`, bounded by the
   120-sample ring), and the adaptive gate publishes its effective skip level
   per frame (`gateSkipLevel`, 0 = full rate) — a backpressure indicator that
   distinguishes deliberate load shedding from camera-side drops. `DeviceFacts`
   gains `refreshRateHz`, `glEsVersion` and `totalRamMb`. These extend the
   still-unpublished `callmelive-device-report/2` schema in place (Build 004
   is one delivery; no intermediate schema version is released).

## Rationale

- **Attribution**: without an embedded commit, a pulled report cannot prove
  which build produced it — a direct threat to the reproducibility rule.
- **Mesh-copy cost must be observable, not assumed**: the Build 003.2 fix
  added an O(mesh) copy per active frame; the only honest way to qualify its
  on-device cost is to measure it where it happens, on the same monotonic
  clock as the other warp stages. A JVM smoke benchmark
  (`SlotMeshFillTest`, median far below 1 ms) guards against gross
  regressions in CI but is explicitly labeled as not a hardware measurement.
- **GPU rendering duration is reported as unavailable in-app.** GLES 2.0 draw
  timing is not accurately measurable from the CPU, no timer-query extension
  is implemented, and substituting an estimate would violate the reporting
  rules. Hardware GPU cost is qualified via `adb shell dumpsys gfxinfo` and
  recorded as captured evidence, never as an in-app number.
- **Session duration and sample counts** make every percentile interpretable
  (how long did the session run; how many samples back the number) — a direct
  Phase-2 requirement of the qualification procedure.

## Consequences

- `app/build.gradle.kts` reads the git SHA at configuration time; builds from
  tarballs record `gitCommit: "unknown"` instead of failing.
- The renderer's constructor signature gained a defaulted parameter; existing
  call sites and tests are unaffected.
- DV-06/DV-14/DV-17 evidence now includes mesh-copy medians; the T0–T4
  thermal/battery procedure in docs/DEVICE_VALIDATION_REPORT.md references
  them.
