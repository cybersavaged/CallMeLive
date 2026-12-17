# CallMeLive — Product Spec

## Product

CallMeLive is a mobile app that transforms the user's face live during camera use,
with all AI inference on the device. Phones only. Android first; iOS follows after
Android reaches parity on the core engine.

## BUILD 002 scope

**On-device face perception.** Real camera pixels reach an on-device perception
engine that detects the user's face, produces 468 mesh landmarks in a documented
coordinate system, aligns the face across movement and rotation, and tracks it
stably over time — entirely offline, entirely on-device.

### In scope (BUILD 002)

- Safe pixel acquisition from CameraX (YUV_420_888 → ARGB) with explicit buffer
  ownership, bounded queues, and adaptive frame gating
- On-device face detection (BlazeFace short-range) with confidence scores
- 468-point facial landmarks (eyes, eyebrows, nose, mouth, contour, alignment
  reference points) in a documented coordinate system
- Face alignment (rotation from eye line, scale, square ROI) across head
  movement and camera orientation
- Temporal tracking: stable identity, smoothing, jump protection, loss
  detection, recovery after occlusion
- Perception diagnostics: stage latencies (median/p95), confidence, face
  loss/recovery events, dropped frames
- Model + runtime licensing diligence (docs/MODEL_LICENSE_REGISTER.md)

### Out of scope (BUILD 002)

- Any AI face transformation (Build 003 — see docs/DECISIONS/0005)
- Rendering of transformed frames; recording and streaming
- iOS
- GPU/NPU delegate enablement (interfaces ready; requires device validation)

## Coordinate system contract (perception)

- Perception operates in **upright frame space**: the analyzer frame is rotated
  by the CameraX `rotationDegrees` into display orientation. All normalized
  coordinates are [0,1] in that upright space, with origin at top-left and
  y pointing down (standard Android image space).
- Landmarks are frame-normalized x/y; the model-space z coordinate is passed
  through unscaled and documented as relative (negative toward camera).
- The alignment crop is a `RotatedRect` in frame pixel coordinates; landmark
  back-projection is the exact inverse of the crop transform (unit tested).

## Open product decisions (pending approval)

These are proposals, not approved decisions — the governing Source of Truth leaves
them open:

1. **Minimum OS**: minSdk 26 (Android 8.0). Consequence: excludes a small share of
   very old devices; buys Camera2 maturity, better camera HAL behavior, and a
   cleaner OpenGL ES baseline. Pending approval (docs/DECISIONS/0002).
2. **One-face MVP**: the first AI build targets a single dominant face per frame.
   Multi-face support is a later, explicitly-scoped feature. (Build 002 tracker
   follows the highest-scoring detection; multi-face remains out of scope.)
3. **Transformation model selection**: still open (Build 003). Candidates require
   the same license/provenance diligence as docs/DECISIONS/0008.
4. **Recording/streaming codecs and transports**: unstarted; will be specified in a
   dedicated build after transformation quality is proven.
5. **GPU/NPU acceleration**: LiteRT GPU delegate interfaces are in place but
   disabled pending on-device validation (no device was available for this build).
