# 0009 — Perception models: MediaPipe BlazeFace + face mesh (pinned)

Date: 2026-12-14 · Status: Accepted · Build: 002

## Decision

Vendor two Apache-2.0 models from the official `google/mediapipe` repository
history (commit `139237092fedef164a17840aceb4e628244f8173`), verified `TFL3`
flatbuffers, hashes and provenance recorded in `docs/MODEL_LICENSE_REGISTER.md`:

- `face_detection_short_range.tflite` — 128x128 input, 896 SSD anchors,
  6 keypoints, [-1,1] input range, letterboxed aspect-keeping input.
- `face_landmark.tflite` — 192x192 rotated-ROI crop, [0,1] input, 468 landmarks
  + face-presence logit (sigmoid, 0.5 threshold).

The decode pipeline (SSD anchor generation, anchor-relative box/keypoint
decoding with scale 128, sigmoid with 100.0 clipping, weighted NMS at IoU 0.3,
eye-line ROI with 1.5x square-long expansion) was transcribed from the verified
MediaPipe calculator sources (`ssd_anchors_calculator.cc`,
`tflite_tensors_to_detections_calculator.cc`, `face_detection.pbtxt`,
`face_landmark_cpu.pbtxt`, `face_detection_front_detection_to_roi.pbtxt`) and is
covered by unit tests.

## Consequences

- MediaPipe Tasks was not used: its `.task` bundles are only distributable from
  Google's web CDN/Kaggle, which is not a license-transparent, pinnable source.
- On-device accuracy/latency of these model binaries still requires physical
  validation; the code paths are shape-checked at runtime and degrade to
  UNAVAILABLE rather than fabricating results.
