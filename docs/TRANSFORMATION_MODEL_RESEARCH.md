# Transformation Model Research — Advanced Face Transformation Readiness (Build 004)

**Status:** Research record. **No candidate from this document has been integrated.** The
currently integrated transformation capability remains **Face Width Warp** (Build 003), which is
verified operational.

This document records the Build 004 Phase 5 assessment of candidate approaches for
identity-preserving transformation, expression transfer, reenactment, and photorealistic
appearance transformation. It exists so that future integration decisions start from verified
licensing facts rather than from "the repository is public, therefore we can use it."

---

## 1. Current state (audited, not replaced)

### 1.1 Face Width Warp — operational ✅

Audited in Build 004 Phase 5, end to end through the wiring in `CallMeLiveApplication`:

```
OnDeviceFacePerceiver
  → FaceWarpStage(FaceWarpEngine(topology, [FaceWidthWarp()]), FaceMaskGenerator(topology))
  → FaceCompositorStage (GPU mode)
  → WarpRenderStage → GpuWarpRenderer
```

Verified properties (with the tests that cover them):

| Property | Evidence |
|---|---|
| Landmark-to-warp mapping | `FaceWarpEngine` drives `FaceWidthWarp` from `FaceMeshTopology` landmarks; unit-tested |
| Facial geometry preservation | Triangle-orientation bisection validation (no triangle folding/inversion across the warp parameter range) |
| Mesh stability | Temporal EMA smoothing of warp geometry; `SlotMeshFillTest` regression after the Build 003.2 mesh-ownership fix (renderer slots own copies of vertex arrays — no analyzer-thread mutation visible to the GL thread) |
| Mask boundaries / feathering | `FaceMaskGenerator` + Build 003 invariant tests |
| GPU compositing / rendering quality | `FaceCompositorStage` GPU mode; `GpuWarpRenderer` |
| Renderer lifecycle | `WarpLifecycleTest` |

**Conclusion: Face Width Warp remains fully operational after Build 004 changes. No code changes
were required or made to the warp stack in this build.**

### 1.2 Transformation seam — replaceable by design

`DisabledFaceTransformer` / `FaceTransformer` interface (Build 002/003 architecture) remains the
integration point. Any advanced method must plug in behind this seam: receive `PixelFrame` +
perception result, produce transformed pixels or warp geometry, own no I/O, allocate nothing
per-frame that is not reused, and degrade to pass-through when inactive.

---

## 2. Candidate assessment

Assessment criteria per the Build 004 directive: mobile compatibility, on-device feasibility,
model size, inference latency, memory, visual quality, training-data provenance, code/weight/
dataset licenses, commercial restrictions, identity and consent implications.

### 2.1 Face Width Warp — ✅ integrated (Build 003)

- **Approach:** Landmark-driven geometric warp (geometry-based, no learned model).
- **Licenses:** None beyond the project's own code (Mesh model `face_landmark.tflite` is
  Apache-2.0 from MediaPipe; topology asset from the same source).
- **Mobile feasibility:** Proven on-device in this repo's architecture; negligible inference
  cost (pure geometry).
- **Limitation:** Geometric distortion only — no identity transfer, no expression transfer, no
  photorealism beyond the warp itself.

### 2.2 LivePortrait (KlingAIResearch / KwaiVGI) — ⚠️ conditionally viable, NOT integrated

**What it is:** Portrait animation — a still source image is driven by the expressions and head
pose of a driving video. This is the closest open candidate for "expression transfer from the
user's live face onto a user-selected template identity."

**License facts (verified December 2026 against the repository LICENSE and issues):**

- Repository LICENSE is **MIT**, "Copyright (c) 2024 Kuaishou Visual Generation and Interaction
  Center".
- The **same LICENSE file states**: "The models of InsightFace are for non-commercial research
  purposes only." The standard weight-download command pulls InsightFace `buffalo_l` (detection +
  alignment) together with the LivePortrait weights.
- Upstream's own LICENSE text tells commercial users to **remove and replace InsightFace's
  detection models** to comply.
- Weight-license ambiguity is **unresolved**: community issues #548 and #579 ask the maintainers
  to explicitly confirm that the remaining LivePortrait weights (gen/motion/warping/spade) are
  MIT without additional restrictions once InsightFace components are excluded. No authoritative
  maintainer confirmation of unrestricted commercial use of the weights was found at research
  time.
- **Feasibility evidence for on-device:** third-party MNN conversions of the LivePortrait
  networks for phone execution exist (e.g. the `latentdivergence/liveportrait-gpu` Hugging Face
  repository), which explicitly excludes the InsightFace MNN files from use and relies on a
  substitute face detector. This demonstrates the networks can be converted for mobile
  execution, but is **third-party** evidence, not a licensed model distribution we can vendor.

**Assessment:**

- Mobile compatibility: plausible (MNN conversions exist; a TFLite/ONNX-Mobile path is plausible
  but unverified by us). Model size is in the hundreds-of-MB class for the full network stack —
  a major APK/memory constraint requiring a download-on-first-use design, which conflicts with
  the current all-vendored-assets model unless deliberately redesigned.
- Latency: unmeasured by us. The published demos run far above real-time budgets on desktop
  GPUs; real-time phone inference is claimed by third parties but **not verified**.
- License: code MIT; weights MIT-**claimed but unconfirmed** for commercial use; the default
  pipeline is contaminated by non-commercial InsightFace models which must be replaced by our
  own MediaPipe-based detection/alignment (we already have exactly that stack).
- Consent: driving a user-selected template with the user's own live expression is the
  consent-compatible configuration (both identities must be user-provided and consented).

**Verdict: the nearest-term genuinely capable candidate, but blocked on (a) maintainer
clarification of weight licensing (issues #548/#579), and (b) our own on-device conversion and
latency measurement. Do not integrate before both are resolved.**

### 2.3 inswapper_128 (InsightFace) — ❌ excluded

- One-shot identity swap model (128² face crop, ArcFace identity conditioning).
- **License:** InsightFace's pretrained weights — including `inswapper_128.onnx` — are
  **non-commercial academic research only**. The MIT license covers the inference *code*, not the
  weights. InsightFace's official position (maintainer response in insightface#2469) is that
  commercial authorization for anything involving `inswapper_128` is available only through their
  commercial service.
- Training data (MS1MV/Glint360K/WebFace42M lineage) is likewise research-restricted.
- **Verdict: excluded from any integration path, including research prototypes inside this
  repository, unless a separate commercial license is obtained in writing.**

### 2.4 DeepFaceLab and derivatives — ❌ excluded

- Face-swap training/inference framework whose released pretrained models and canonical training
  datasets (CelebA/DFL datasets scraped from the web) carry unclear-to-restrictive terms; the
  toolchain is desktop-GPU batch training oriented, not real-time mobile; identity consent
  posture is incompatible with this product's requirements.
- **Verdict: excluded.**

### 2.5 FOMM / TPSM (Thin-Plate Spline motion model) — ⚠️ research-only today

- First-order motion model / TPS motion model: classic driving-video reenactment. Code is
  typically Apache-2.0/MIT per repository, but the canonical weights are trained on **VoxCeleb**,
  whose license restricts use to academic research; community re-trainings have unverifiable
  data provenance.
- Feasibility: the generator stack is comparatively small and has been ported to mobile
  runtimes by third parties; latency on mid-tier hardware is unverified.
- **Verdict: not integrable as published (weights); retraining on consented/licensed data is the
  only clean path. Re-evaluate only if a legitimate retrained checkpoint becomes available.**

### 2.6 3DMM / Gaussian-splatting avatar methods — ❌ not near-term

- 3D morphable model fitting and Gaussian avatar rendering produce photorealistic head
  reenactment, but current pipelines require per-identity optimization (minutes of desktop GPU
  time per subject) or heavy generic networks; real-time on-device constraints are not met by
  public implementations, and identity capture of *other* people raises exactly the consent
  problems this product must avoid.
- **Verdict: monitor only.**

### 2.7 Blendshape / rig-based expression transfer — ✅ recommended nearest-term build path

- **Approach:** drive a parametric face rig (blendshapes) from the live perceiver's 468-point
  mesh, render the rig or apply rig-derived geometry/masks — the same seam Face Width Warp
  already uses.
- **Licenses:** no third-party model required; everything derives from the already-vendored
  Apache-2.0 MediaPipe mesh model. Expression coefficients (jaw, brows, eyes, mouth) are
  computable from existing landmark indices (`LandmarkIndices` already exposes eye/eyebrow/lip
  index sets).
- **Mobile feasibility:** excellent — pure geometry, real-time by construction, memory-free.
- **Quality ceiling:** below photorealistic reenactment, but it is the only candidate that is
  fully license-clean, fully consent-compatible, and immediately implementable on-device.
- **Verdict: recommended as the Build 005 implementation target** (see §4).

### 2.8 Summary matrix

| Candidate | Mobile | License (weights) | Commercial | Consent-compatible | Verdict |
|---|---|---|---|---|---|
| Face Width Warp | ✅ proven | n/a (own code + Apache-2.0 mesh) | ✅ | ✅ | ✅ integrated |
| LivePortrait | ⚠️ plausible, unverified | MIT claimed, unconfirmed (#548/#579); InsightFace deps non-commercial | ⚠️ blocked pending clarification | ✅ if both identities user-provided | ⚠️ monitor, then prototype |
| inswapper_128 | ✅ (ONNX) | ❌ non-commercial research only | ❌ | ❌ | ❌ excluded |
| DeepFaceLab | ❌ | ❌ unclear/restrictive | ❌ | ❌ | ❌ excluded |
| FOMM / TPSM | ⚠️ | ❌ VoxCeleb-trained weights | ❌ | ⚠️ only with clean retrain | ⚠️ not integrable as published |
| 3DMM / Gaussian avatars | ❌ | varies | varies | ❌ per-identity capture | ❌ monitor |
| Blendshape rig | ✅ | ✅ none needed | ✅ | ✅ | ✅ Build 005 target |

---

## 3. Identity and consent safeguards (required for ANY identity transformation feature)

Before any identity-based transformation ships, the following safeguards must be implemented and
tested. They are recorded here as the standing requirement; none are implemented yet, and no
identity-transformation feature is enabled.

1. **Explicit consent gate.** Both the live subject and any template/source identity must be
   confirmed by the user through an explicit, revocable consent flow before transformation
   activates; a visible transformation indicator must be present whenever the preview differs
   from the raw camera image (extends the existing visible-transformation-status guarantee).
2. **User-owned inputs only.** Only images the user provides (camera-captured or chosen from
   their gallery) may be used as source identities. No bundled celebrity/public-figure
   templates, no remote template catalogs.
3. **No identity persistence.** Source-identity embeddings/templates, if any, must live only in
   volatile memory for the session; nothing biometric may be written to disk, logs, telemetry,
   or backups (consistent with PRIVACY_AND_SAFETY.md).
4. **Misuse deterrence.** Transformation output must remain clearly labeled; a documented,
   product-level refusal path for public-figure likeness is required.
5. **Opt-out fidelity.** Disabling the transformation must restore the raw camera preview with
   no residual state, and the consent state must be clearable (data minimization).

## 4. Recommendation for Build 005

1. **Implement blendshape-driven expression transfer** on the existing `FaceTransformer` seam:
   derive expression coefficients from the 468-point mesh, drive warp/mask geometry from them,
   unit-test the coefficient math deterministically. This is license-clean, on-device,
   real-time, and requires no new vendored binaries.
2. **Prototype LivePortrait on-device in a research branch only**, contingent on: (a) a
   maintainer answer to issues #548/#579 confirming MIT coverage of the non-InsightFace weights,
   and (b) a successful conversion of the network stack with the InsightFace components replaced
   by our existing MediaPipe detection/alignment. Measure model size, load time, per-frame
   latency, and memory before any integration decision. Do not merge until all four numbers are
   recorded and the consent flow of §3 is implemented.
3. **Do not pursue** inswapper, DeepFaceLab, or VoxCeleb-lineage reenactment models.

---

*Research sources: LivePortrait repository LICENSE and issues #193/#548/#579
(KlingAIResearch/KlingTeam); InsightFace repository README, license notices, and issue #2469
(maintainer statement on inswapper commercial use); third-party MNN conversion evidence
(latentdivergence/liveportrait-gpu, Hugging Face). All claims re-verified during Build 004.*
