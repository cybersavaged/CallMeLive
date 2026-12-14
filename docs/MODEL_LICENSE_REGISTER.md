# CallMeLive — Model & Runtime License Register

Every AI model and inference runtime integrated into the repository is recorded
here with provenance, license, and redistribution status. Nothing may be added
to `app/src/main/assets/models/` without an entry in this register.

## Inference runtime

| Artifact | Version | License | Source | Notes |
|---|---|---|---|---|
| `org.tensorflow:tensorflow-lite` | 2.16.1 | Apache-2.0 | Maven Central (official Google release of the LiteRT runtime) | CPU inference; offline; no telemetry. GPU delegate intentionally not enabled in Build 002 (untestable here); the runtime wrapper is backend-replaceable. |

## Models

Both models are the official MediaPipe face detection / face landmark models,
distributed in the `google/mediapipe` repository, which is licensed
**Apache-2.0** (repo `LICENSE`). Google removed model binaries from the current
tree; the binaries used here are pinned to an immutable upstream commit and are
vendored into this repository with recorded hashes.

| Model | File | Size | Upstream path | Upstream commit (pinned) | SHA-256 |
|---|---|---|---|---|---|
| BlazeFace short-range face detector | `app/src/main/assets/models/face_detection_short_range.tflite` | 229,032 B | `mediapipe/modules/face_detection/face_detection_short_range.tflite` | `139237092fedef164a17840aceb4e628244f8173` | `3bc182eb9f33925d9e58b5c8d59308a760f4adea8f282370e428c51212c26633` |
| Face mesh landmark model (468 points) | `app/src/main/assets/models/face_landmark.tflite` | 2,439,276 B | `mediapipe/modules/face_landmark/face_landmark.tflite` | `139237092fedef164a17840aceb4e628244f8173` | `bf9da5a4b78c47d3a92112269a36cb93332d9622f3f1de1eec1b77309284d02f` |

License and redistribution analysis:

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

## Update protocol

1. Verify license of the exact artifact (not just the project).
2. Record pinned provenance + SHA-256 here.
3. Add/extend automated verification where possible (file magic, size).
4. Update `docs/DECISIONS/` with the rationale.
