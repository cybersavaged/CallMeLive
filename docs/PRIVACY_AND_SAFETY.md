# CallMeLive — Privacy & Safety

## Principles

1. All face processing happens on the device. No camera frames are ever uploaded.
2. The app cannot upload anything: the manifest declares **no INTERNET permission**.
   Even a compromised dependency cannot open a socket at the OS level.
3. No raw camera frames are persisted, logged, or retained. The analyzer copies
   plane bytes into reusable in-memory buffers, converts them, and closes the
   `ImageProxy` immediately; the reusable bitmap is overwritten by the next frame.
4. Camera access is explicit, visible, and revocable.
5. Face processing status is visible: the header shows whether on-device
   perception is active or unavailable, and the `● CAMERA ACTIVE` badge shows
   when the camera is bound.

## Enforced guarantees (BUILD 002)

| Guarantee | Mechanism |
|---|---|
| No network egress | No `INTERNET` permission in `AndroidManifest.xml`; asserted at runtime by `CameraPrivacyPolicy.hasNoInternetPermission()` and by a Robolectric test |
| Offline inference | Models are bundled assets; LiteRT runs on CPU locally; no runtime model download exists |
| Explicit permission | Runtime `CAMERA` permission request; UI blocked until granted |
| Camera activity visible | `● CAMERA ACTIVE` badge shown whenever the engine is bound; perception status line in the header |
| No frames on disk | `allowBackup=false`; no storage code exists; frames never touch disk |
| No frames in logs | No `ImageProxy`, buffer, bitmap, landmark, or coordinate value is ever logged; only failure messages with exception text |
| Bounded biometric retention | Landmarks, boxes, and confidence exist only in memory for the current/previous frame; nothing is written, keyed, or used to build identity templates |
| Resources released | `unbindAll()` on stop/error; engine + analyzer thread released on activity `onDestroy`; bitmaps owned by the analyzer are reused/recycled there |
| Debug/release separation | `debug` build uses `.debug` applicationId suffix and no minification; `release` uses R8 resource shrinking and has no signing config committed |

## Biometric data

The perception engine computes, per frame, entirely in memory: one bounding box,
six detector keypoints, 468 mesh landmark coordinates, and a presence
confidence. These are ephemeral: never persisted, never logged, never
transmitted, and never combined into an identity template or embedding. No
face-recognition or identification function exists. Any future change to that
stance requires a documented decision in `docs/DECISIONS/` and a user-facing
disclosure.

## Offline guarantee re-verification (BUILD 004)

Re-audited in Build 004 Phase 7 by a full-source scan:

- **Manifest**: the only declared permission remains `CAMERA`. The
  `no INTERNET permission` invariant is unchanged and OS-enforced — no code
  path in the app can open a network socket.
- **Source scan**: no `HttpURLConnection`, `OkHttp`, `Retrofit`, raw
  `Socket`, or any URL-fetch code exists anywhere under `app/src/main/kotlin`.
  Model inference is fed exclusively from bundled assets via
  `AssetManager` (verified digests at creation — see ADR 0014).
- **Disk writes**: exactly one write path exists —
  `DeviceValidationReport.save()`, which writes a JSON report to the
  app-specific external files directory (`Android/data/<pkg>/files/validation/`,
  `adb pull` retrievable, user-triggered). The report contains device
  identifiers, performance counters, model digests, and acceleration/thermal
  status only — never frames, landmarks, coordinates, or embeddings.
- **New Build 004 instrumentation** (`ThermalPolicy`, acceleration mode,
  model contract facts, pipeline percentiles) adds counters and enum names to
  that same JSON schema — all non-biometric descriptive values.

## Identity transformation consent safeguards (standing requirement)

No identity-based transformation is enabled in any build to date. Before one
ships, the five safeguards recorded in
[TRANSFORMATION_MODEL_RESEARCH.md §3](TRANSFORMATION_MODEL_RESEARCH.md) are
mandatory: explicit revocable consent for both the live subject and the
source identity; user-owned inputs only (no bundled public-figure templates);
no identity/template persistence; clearly labeled output with a documented
public-figure refusal path; opt-out fidelity with full state clearing.

## Recording/streaming (future builds)

Recording and streaming will be designed around explicit per-session user
consent, visible recording indicators, and the same on-device-first stance.
Nothing in the current codebase records or streams.
