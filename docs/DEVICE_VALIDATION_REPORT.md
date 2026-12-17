# CallMeLive — Device Validation Report (Build 003.1, evidence schema 004)

Status: **no physical-device scenario has been executed.** Every scenario below
is **PENDING**. A scenario may only be moved out of PENDING when its evidence
(JSON report, screen capture, or adb output) exists and is referenced in the
*evidence* column. Design targets are never recorded as results.

Build 004 extended the evidence format and added two verification axes to the
scenarios, both still PENDING hardware:

- **Model evidence (DV-01, DV-05)** — the report's `model` block must show
  `available: true`, both models with `contractVerified: true` and their pinned
  SHA-256 digests; any on-device contract failure is a fail condition for the
  scenario.
- **Acceleration + thermal evidence (DV-03, DV-05, DV-14)** — record
  `model.models[*].effectiveAcceleration` (NNAPI may fall back to CPU per
  device) and `thermalStatus`/`thermalStatusName`; correlate thermal status
  with FPS in DV-14 (docs/DECISIONS/0018).

## Evidence separation

| Kind | Tooling | Trust level | Where recorded |
|---|---|---|---|
| Automated tests | JUnit 4 + Robolectric in CI | Verified per commit (CI green) | `docs/TEST_PLAN.md` |
| Emulator tests | adb + emulator (no real camera HAL; emulated or virtual scene camera) | Smoke value only; **never** counts as a device result | Notes section below, labeled "emulator" |
| Physical-device tests | Manual procedure + in-app report export + adb | The only basis for pass/fail device claims | This file |

The in-app validation report (`Save report` button, `schema:
callmelive-device-report/2`) records device facts (model, Android/SDK,
hardware, SOC, ABIs, display geometry, **refresh rate, GLES version, total
RAM, app version, and the git commit the installed build was made from**), the
full performance snapshot (FPS, frame drops, perception and warp-stage
median/p95 latencies, full-pipeline p50/p95 **with sample count**, mesh-copy
median/p95, session duration, adaptive-gate skip level, thermal status,
memory, face loss/recovery counts), and the verified model-evidence block
(per-model digest, contract status, requested vs effective acceleration) at
capture time. Retrieve with:

```
adb pull /sdcard/Android/data/com.callmelive.debug/files/validation/ ./evidence/<device>/
```

## Preconditions (apply to every scenario)

- Debug build from the commit under test (`:app:assembleDebug`), installed via
  `adb install -r app-debug.apk`.
- Screen brightness fixed at 50%; battery above 50% or on charger for
  thermal-sensitive scenarios (noted per scenario).
- Well-lit, static background; face 0.5–1.5 m from the front camera unless the
  scenario says otherwise.
- `adb logcat -c` before each scenario; logcat captured for the duration.
- Recording rule: one JSON report per scenario (or per checkpoint if the
  scenario defines several), named `report-<scenario-id>.json` after pull.

## Functional scenarios

### DV-01 — Install and first launch — **PENDING**

1. Uninstall any previous build (`adb uninstall com.callmelive.debug`).
2. Install, cold-start from launcher.
3. Observe: no crash; permission overlay shown; controls disabled.
4. Evidence: logcat (no crash/ANR), report JSON, screenshot.

Acceptance: cold start < 3 s to first interactive frame; no crash.

### DV-02 — Camera permission grant / deny — **PENDING**

1. Deny permission at the dialog → overlay stays, controls disabled.
2. Grant from Settings → controls enabled, overlay hidden.
3. Evidence: report JSON, screenshots of both states.

### DV-03 — Front camera preview + FPS — **PENDING**

1. Start camera (front), steady scene with a face.
2. Record diagnostics overlay after 2 min: camera FPS, frames
   delivered/dropped, average/max processing.
3. Capture report JSON.
4. Cross-check with `adb shell dumpsys gfxinfo com.callmelive.debug framestats`.

Acceptance: sustained FPS ≥ 24 (mid/high tier); dropped-frame share < 10% in a
static scene.

### DV-04 — Rear camera preview — **PENDING**

1. Switch to rear camera; point at a person; repeat DV-03 measurements.
2. Confirm preview orientation is upright and not mirrored (rear cameras are
   never mirrored in CallMeLive).

### DV-05 — Face detection and tracking — **PENDING**

1. Face in frame → confidence rises; status `active`.
2. Move across the frame, ±30° head rotation, distance 0.5–1.5 m.
3. Record: confidence, face losses/recoveries from the report JSON.
4. Deliberate jitter test: micro-movements — no landmark-induced preview jumps.

Acceptance: ≤ 1 spurious loss per minute in good light (docs/TEST_PLAN.md).

### DV-06 — Face Width Warp intensity sweep — **PENDING**

1. Enable warp effect (Face Width).
2. For intensity 0 / 25 / 50 / 75 / 100%: verify visible widening scales
   monotonically; background, shoulders, and hairline outside the mask remain
   unchanged; no rectangular cutout.
3. At 0%: GL overlay hidden, original preview visible, warp stage counters
   remain at 0 in diagnostics (no work scheduled).
4. Reset button returns to original preview immediately.
5. Capture report JSON at each checkpoint; screenshots for the VQ set.

### DV-07 — Motion, expressions, head angles — **PENDING**

1. With warp at 50%: talk, smile, blink, raise eyebrows, turn head left/right
   up to ±45°, tilt up/down.
2. Verify the mask follows continuously; no tearing, no lagging mask edge, no
   frozen warp when the face re-centers.

### DV-08 — Face loss and reacquisition — **PENDING**

1. With warp at 50%: cover the camera (or leave frame) for 1 s, 3 s, 10 s.
2. Verify: preview reverts to the original image during loss; on
   reacquisition the warp returns without a visible jump (temporal smoothing
   resets on face id change).
3. Record losses/recoveries counts from the report JSON.

### DV-09 — Orientation (portrait + landscape) — **PENDING**

1. With warp at 50%, rotate the device through all four orientations.
2. Verify: preview remains upright; warp mask stays aligned to the face; no
   stretching; no seam appears at the feather ring.
3. Combine with DV-11 (rotation is also a GL context churn event).

### DV-10 — Mirroring and rotation correctness — **PENDING**

1. Front camera: raise your right hand — it must appear on the same screen
   side in both the preview and the warped overlay (mirror axis agreement).
2. Rotate a printed asymmetric pattern in front of a rear camera; confirm
   overlay rotation matches the preview.
3. Reference: `WarpViewport` unit tests cover the math; this scenario
   validates the device camera HAL's sensor orientation metadata.

### DV-11 — GL renderer initialization and recovery — **PENDING**

1. Rotate device 10×, lock/unlock screen 10× with warp at 50%.
2. Verify: no GL errors in logcat (`tag:Adreno|PowerVR|Mali|OpenGLRenderer`
   plus app tags), overlay recovers every time, no memory growth
   (`adb shell dumpsys meminfo com.callmelive.debug` before/after).
3. Context-loss rebuild path of `GpuWarpRenderer` exercised by rotation
   (renderer recreates its program/buffers).

### DV-12 — Background/foreground transitions — **PENDING**

1. With camera running, background the app and return, 10×.
2. Verify: camera released on stop, resumed on return; camera-active badge
   correct; no crash; report JSON before/after.

### DV-13 — Camera switching and repeated start/stop — **PENDING**

1. Switch cameras 10×; start/stop 10×.
2. Verify: no crash, no ANR; `dumpsys meminfo` stable (±10 MB); FPS recovers
   after each cycle.

### DV-14 — Sustained session: battery and thermal — **PENDING**

1. 5-minute continuous front-camera session with warp at 50%, screen at 50%
   brightness, device off charger, starting battery ≥ 80%.
2. Record at 1/3/5-minute marks: FPS (report JSON), battery level
   (`adb shell dumpsys battery`), thermal status
   (`adb shell dumpsys thermalservice | grep -i status`, or
   `/sys/class/thermal` where accessible), and any FPS degradation.
3. Acceptance: no ANR; adaptive gate engaged rather than frame-pipeline
   backlog; battery drain and temperature recorded (no target set until a
   baseline exists on the first device).

### DV-15 — Offline verification — **PENDING**

1. Enable airplane mode; repeat DV-03 and DV-06.
2. Verify: identical behavior. (Structurally guaranteed: the manifest has no
   INTERNET permission — regression-tested by `CameraPrivacyPolicyTest`.)

### DV-16 — Logcat privacy audit — **PENDING**

1. Run a 5-minute session across DV-03…DV-06 with full logcat capture.
2. Verify: no frame data, bitmaps, landmark coordinates, or face geometry in
   the log. The validation report itself must contain counters and device
   identifiers only.

### DV-17 — Extended-session stability — **PENDING**

1. 30-minute continuous front-camera session, warp at 50%, brightness 50%.
2. Record at 0/10/20/30-minute marks (report JSON each): FPS, pipeline
   p50/p95 + sample count, gate skip level, mesh-copy median, thermal status,
   memory available.
3. Acceptance: no crash/ANR; no monotonic memory growth (meminfo at each mark);
   any degradation must be explained by recorded thermal status, not a leak.

### Result-record template (every executed scenario uses this)

| Field | Content |
|---|---|
| Test identifier | e.g. `DV-06` |
| Device identifier | `manufacturer model` (+ report `device.gitCommit`) |
| App commit | report `device.gitCommit` / `device.appVersion` |
| Test date | date of the session |
| Procedure | scenario steps as defined here (note any deviation) |
| Expected result | the scenario's acceptance criteria |
| Actual result | what was observed (numbers from the report JSON, verbatim) |
| Evidence reference | pulled report file name(s), screencaps, adb outputs |
| Status | `pass` / `fail` / `blocked` / `pending` |
| Known limitations | e.g. sample counts, unavailable metrics, lighting notes |

A scenario without all ten fields filled is not a completed execution.

## Thermal, battery and sustained-load procedures (DV-14, DV-17)

Run each phase as its own session with a report JSON captured at the end
(and at the intermediate marks below). Record environmental conditions for
every phase: room temperature (approximate), device surface feel is **not** a
measurement — only the device-reported `thermalStatus`/`thermalStatusName`
(API 29+) and, where accessible, `adb shell dumpsys thermalservice` counts as
data. Surface temperature measured with an IR thermometer, if available, is
recorded separately and labeled as such.

| Phase | Setup | Record |
|---|---|---|
| T0 — Idle baseline | App foregrounded, camera stopped, screen on, 5 min | battery level at start/end, thermal status |
| T1 — Camera without warp | Front camera, warp disabled, 5 min | FPS, pipeline p50/p95, gate skip level, battery delta, thermal status |
| T2 — Camera with warp | Same, warp 50%, 5 min | same as T1 + warp-stage and mesh-copy medians |
| T3 — Sustained warp | Same, 15 min continuous | marks at 5/10/15 min: FPS, thermal status, gate skip level, battery delta |
| T4 — Extended session | DV-17 protocol (30 min) | marks at 10-min intervals incl. meminfo |

Battery procedure (unchanged from DV-14): device off charger, start ≥ 80%,
`adb shell dumpsys batterystats --reset` before T1, `--charged` dump after
each phase; the batterystats diff is the battery evidence, the report JSON the
performance evidence. No battery/thermal claim without both.

## Visual quality scenarios (capture-based)

All captures land in `./evidence/<device>/vq/` alongside the report JSONs.
Rule: **no visual-quality claim without the corresponding capture.**

### VQ-01 — Capture set — **PENDING**

1. Fixed scene: same subject, distance, lighting, and background for the whole
   set; device on a tripod or held steady.
2. Capture via `adb exec-out screencap -p > vq/<device>-<state>.png`:
   - warp disabled (reference)
   - warp 25% / 50% / 100% (front camera, neutral expression)
   - warp 50% landscape
   - rear camera at 50%
3. Each capture must be reproducible: record the exact scene setup used.

### VQ-02 — Facial distortion quality — **PENDING**

Compare 25/50/100% captures against the reference: widening must look like a
natural face-width change; no smeared texture, no background warp inside the
face oval beyond the feather band.

### VQ-03 — Mesh stability and edge artefacts — **PENDING**

Inspect the mask boundary at 100% zoom on the captures: no visible polygon
edges, no rectangular cutout, no discontinuity at the feather ring.

### VQ-04 — Mask feathering — **PENDING**

The transition band between warped and original pixels must be smooth; look
for double edges or ghosting at hairline/ears/jaw in the captures.

### VQ-05 — Facial feature preservation — **PENDING**

Eyes, mouth, and nose must remain recognizable and undistorted at every
intensity (center-preservation axis, docs/ARCHITECTURE.md "Face width warp
algorithm").

### VQ-06 — Temporal flicker and warp stability during movement — **PENDING**

Record 30 s of 50% warp with natural motion:
`adb shell screenrecord --time-limit 30 /sdcard/vq-motion.mp4` then `adb pull`.
Review at 0.5× speed: mask must not pulse, flicker, or jitter frame-to-frame;
warp must track head motion without rubber-banding.

### VQ-07 — Preview sharpness and resolution — **PENDING**

From the VQ-01 captures, assess whether the upscaled analysis-resolution frame
(known limitation, docs/DECISIONS/0011) is visibly softer than the native
preview. Record the perceptible difference; this drives the analysis-to-
preview resolution limitation work item.

## Emulator observations

(none — no emulator session has been run)

## Execution log

| Date | Device | Commit | Scenarios | Result | Evidence |
|---|---|---|---|---|---|
| — | — | — | — | — | — |
