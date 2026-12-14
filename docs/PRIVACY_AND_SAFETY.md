# CallMeLive — Privacy & Safety

## Principles

1. All face processing happens on the device. No camera frames are ever uploaded.
2. The app cannot upload anything: the manifest declares **no INTERNET permission**.
   Even a compromised dependency cannot open a socket at the OS level.
3. No raw camera frames are persisted, logged, or retained. BUILD 001's analyzer
   extracts metadata only and closes the `ImageProxy` immediately.
4. Camera access is explicit, visible, and revocable.

## Enforced guarantees (BUILD 001)

| Guarantee | Mechanism |
|---|---|
| No network egress | No `INTERNET` permission in `AndroidManifest.xml`; asserted at runtime by `CameraPrivacyPolicy.hasNoInternetPermission()` and by a Robolectric test |
| Explicit permission | Runtime `CAMERA` permission request; UI blocked until granted |
| Camera activity visible | `● CAMERA ACTIVE` badge shown whenever the engine is bound |
| No frames on disk | `allowBackup=false`; no storage code exists; frames never touch disk |
| No frames in logs | Analyzer passes metadata only; no `ImageProxy`, buffer, or bitmap is ever logged |
| Resources released | `unbindAll()` on stop/error; engine stopped on activity `onStop` |
| Debug/release separation | `debug` build uses `.debug` applicationId suffix and no minification; `release` uses R8 resource shrinking and has no signing config committed |

## Biometric data

BUILD 001 collects none. BUILD 002 (perception) will compute face landmarks in
memory for alignment; these are ephemeral by design and will never be persisted,
logged, or transmitted. Any future change to that stance requires a documented
decision in `docs/DECISIONS/` and a user-facing disclosure.

## Consent

The permission dialog is the only gate to camera access, and the app explains
on-device processing in its rationale text. Future builds that record or stream
will add explicit, separate consent flows.

## Third-party components

Dependencies are limited to AndroidX, Material, and CameraX (Apache 2.0). No
analytics, crash-reporting, or advertising SDKs — those would require network
egress the app does not have.

## Safety

- Face-transformation features (later builds) will ship with clear visual
  indication that a transformation is active, and an always-available
  "original view" toggle.
- Distribution of transformed imagery of other people without consent is a
  product-level risk; later builds must include watermarking and consent UX
  before any sharing feature ships. Tracked as an open product decision.
