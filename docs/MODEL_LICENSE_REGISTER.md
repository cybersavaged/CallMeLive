# CallMeLive — Model & Runtime License Register

Every AI model, geometry asset, and inference runtime integrated into the
repository is recorded here with provenance, license, and redistribution
status. Nothing may be added to `app/src/main/assets/models/` without an entry
in this register.

## Inference runtime

| Artifact | Version | License | Source | Notes |
|---|---|---|---|---|
| `org.tensorflow:tensorflow-lite` | 2.16.1 | Apache-2.0 | Maven Central (official Google release of the LiteRT runtime) | CPU inference; offline; no telemetry. GPU delegate intentionally not enabled in Build 002 (untestable here); the runtime wrapper is backend-replaceable. |

## Models

Both models are the official MediaPipe face detection / face landmark models,
distributed in the `google/mediapipe` repository, which is licensed
**Apache-2.0** (repo `LICENSE`). Google removed model binaries from the current
tree; the binaries used here are pinned to an immutable upstream commit and are
vendored into this repository with recorded hashes. (Build 003 note: the
MediaPipe source tree now lives in `google-ai-edge/mediapipe`; the geometry
asset below is sourced from that same history at the same pinned commit.)

| Model | File | Size | Upstream path | Upstream commit (pinned) | SHA-256 |
|---|---|---|---|---|---|
| BlazeFace short-range face detector | `app/src/main/assets/models/face_detection_short_range.tflite` | 229,032 B | `mediapipe/modules/face_detection/face_detection_short_range.tflite` | `139237092fedef164a17840aceb4e628244f8173` | `3bc182eb9f33925d9e58b5c8d59308a760f4adea8f282370e428c51212c26633` |
| Face mesh landmark model (468 points) | `app/src/main/assets/models/face_landmark.tflite` | 2,439,276 B | `mediapipe/modules/face_landmark/face_landmark.tflite` | `139237092fedef164a17840aceb4e628244f8173` | `bf9da5a4b78c47d3a92112269a36cb93332d9622f3f1de1eec1b77309284d02f` |

## Geometry assets (Build 003)

| Asset | File | Size | Upstream path | Upstream commit (pinned) | SHA-256 |
|---|---|---|---|---|---|
| Canonical face mesh triangulation (468 vertices / 898 triangles + derived 36-vertex face-oval loop) | `app/src/main/assets/models/face_mesh_topology.bin` | 10,780 B | `mediapipe/modules/face_geometry/data/canonical_face_model.obj` (triangle list extracted; see docs/DECISIONS/0010) | `139237092fedef164a17840aceb4e628244f8173` (`google-ai-edge/mediapipe`) | `058e539fe86778a112bc79aeef3c227a68c4c3f860398f8c3eaae247c79e96a6` |

- The asset contains **only triangle connectivity** (little-endian int32,
  `[triangleCount, i,j,k, ...]`), not the OBJ's vertex positions. The face-oval
  loop is derived from the triangulation at load time, not stored.
- Same Apache-2.0 source repository and pinned commit as the tflite models;
  fetched through the GitHub REST API from the official repository history.
- Structure is verified by `FaceMeshTopologyTest` (counts, index range, vertex
  coverage, boundary loop) on every CI run.

License and redistribution analysis (models and geometry assets):

- The `google/mediapipe` repository license is Apache-2.0, which permits
  commercial use, modification, redistribution, and private use.
- Both files were verified as valid `TFL3` flatbuffers after download.
- Provenance: fetched through the GitHub REST API from `google/mediapipe` at the
  pinned commit above (official Google repository history), not from any
  third-party mirror.
- Model training datasets are not redistributed with the models and are not used
  by this project; inference-only use under Apache-2.0 carries no dataset
  license obligations.
- Face mesh model note: the 468-point mesh produces dense face geometry. It is
  used for alignment reference and (later) transformation geometry only. No
  identity embeddings are computed or stored (see `docs/PRIVACY_AND_SAFETY.md`).

## Candidates assessed and not selected

| Option | Reason not selected for Build 002 |
|---|---|
| MediaPipe Tasks Vision (`com.google.mediapipe:tasks-vision`) + `face_landmarker.task` | Highest integration convenience (built-in tracking + transform matrices), but the `.task` bundle is only distributed via Google's web CDN/Kaggle, not from a license-transparent source we can pin; it would also duplicate inference stacks. Our LiteRT-based implementation replicates its graph (verified against MediaPipe calculator sources) with a fully attributable model chain. |
| ONNX Runtime Mobile | MIT license, viable; but the models we vetted (Apache-2.0 MediaPipe family) are TFLite; adding a second inference stack for the same models is unjustified weight. Replaceable later behind `LiteRtModelRunner`. |
| ExecuTorch | Apache-2.0, promising for future PyTorch-based transformation models, but premature for detection/landmarks; the mature CPU/GPU path for these exact graphs is LiteRT. |
| ML Kit Face Detection | Requires Google Play services at runtime — conflicts with the guaranteed-offline, no-network product stance. |
| android.media.FaceDetector | No landmarks, RGB-only, legacy — insufficient for the landmark and alignment requirements. |

## Transformation models evaluated and NOT integrated (Build 004)

Full assessment in [TRANSFORMATION_MODEL_RESEARCH.md](TRANSFORMATION_MODEL_RESEARCH.md).
None of the following may be vendored or fetched without revisiting this register.

| Candidate | License finding (verified December 2026) | Decision |
|---|---|---|
| LivePortrait (KlingAIResearch/KwaiVGI, Kuaishou) | Code + weights MIT per repository LICENSE, but the same LICENSE states InsightFace models are non-commercial-research-only and are pulled by the standard download; commercial weight use not explicitly confirmed by maintainers (unresolved issues #548/#579). Third-party MNN mobile conversions exist (feasibility evidence only, not a licensed distribution). | Monitor; prototype only after weight-license confirmation and InsightFace replacement by our own Apache-2.0 perception stack |
| InsightFace `inswapper_128.onnx` (and buffalo_l detection models) | Pretrained weights non-commercial academic research only; MIT covers code, not weights. Maintainer statement (insightface#2469): commercial authorization only via their paid service. Training-data lineage (MS1MV/Glint360K/WebFace42M) research-restricted. | **Excluded** — no integration, no research vendoring |
| DeepFaceLab | Desktop-GPU training toolchain; released models/datasets unclear-to-restrictive terms; consent posture incompatible. | **Excluded** |
| FOMM / TPSM reenactment | Code permissive; canonical weights trained on VoxCeleb (academic-research restriction); community re-trains have unverifiable provenance. | Not integrable as published |
| 3DMM / Gaussian-splatting avatars | Per-identity desktop optimization; real-time on-device constraints unmet by public implementations; consent issues for third-party identity capture. | Monitor only |
| Blendshape/rig expression transfer | No third-party model required; derives entirely from the already-registered Apache-2.0 mesh model. | **Recommended Build 005 path** (not yet implemented) |

## Update protocol

1. Verify license of the exact artifact (not just the project).
2. Record pinned provenance + SHA-256 here.
3. Add/extend automated verification where possible (file magic, size).
4. Update `docs/DECISIONS/` with the rationale.
