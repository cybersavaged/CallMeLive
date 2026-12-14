# CallMeLive — Product Spec (BUILD 001 scope)

## Product

CallMeLive is a mobile app that transforms the user's face live during camera use,
with all AI inference on the device. Phones only. Android first; iOS follows after
Android reaches parity on the core engine.

## BUILD 001 milestone

**Live camera preview foundation.** Ship the native Android app skeleton with a
working, high-quality, front-first camera preview and the architectural seams
(perception → transformation → compositor → renderer) for the AI milestones.

### In scope

- Native Android app, Kotlin, CameraX preview, front + rear cameras
- Explicit camera permission with rationale and denial recovery
- Start/stop controls; camera stops when the app leaves the foreground
- Performance diagnostics overlay with real measurements
- CI producing installable debug APKs
- Privacy-by-design: no INTERNET permission, no frame retention, camera-active indicator

### Out of scope (this build)

- Any AI model or face transformation (see docs/DECISIONS/0005)
- Recording and streaming (reserved packages only)
- iOS
- Adaptive FPS control (measurement infrastructure only)

## Open product decisions (pending approval)

These are proposals, not approved decisions — the governing Source of Truth leaves
them open:

1. **Minimum OS**: minSdk 26 (Android 8.0). Consequence: excludes a small share of
   very old devices; buys Camera2 maturity, better camera HAL behavior, and a
   cleaner OpenGL ES baseline. Pending approval (docs/DECISIONS/0002).
2. **One-face MVP**: the first AI build targets a single dominant face per frame.
   Multi-face support is a later, explicitly-scoped feature.
3. **Model selection**: no model chosen. Any candidate requires a documented license
   and on-device compatibility assessment before integration (docs/DECISIONS/0005).
4. **Recording/streaming codecs and transports**: unstarted; will be specified in a
   dedicated build after transformation quality is proven.
