# ADR 0002 — Minimum SDK 26 (Android 8.0) — PROPOSAL, PENDING APPROVAL

- Status: Proposed (not approved; the governing Source of Truth leaves min OS open)
- Context: CameraX supports API 21+. AI face work later needs strong on-device
  compute and camera capabilities.

## Proposal

`minSdk = 26`, `targetSdk = compileSdk = 35`.

## Rationale

- API 26+ gives Camera2/HWL maturity: CameraX avoids its legacy Camera1 fallback
  path entirely below API 26, which removes a class of device quirks.
- API 26 guarantees OpenGL ES 3.0-era GPUs and modern MediaCodec behavior needed
  later by recording/streaming and GPU compositing.
- Devices below Android 8 are a small and shrinking share of the Android base;
  face-transformation users skew newer.

## Consequences

- Devices running Android 7.x or older cannot install the app.
- Raising to 28/29 later (for better Neural Networks API / GPU delegate support)
  remains possible; lowering after release is a breaking change — hence deciding
  deliberately now.
- If product requires wider reach, minSdk 24 is the fallback; cost is re-enabling
  CameraX legacy paths and losing the guarantees above.

## Requires

Product owner approval before this becomes final. Until then, `minSdk 26` is the
implementation default and this document is the record of the proposal.
