# 0008 — Perception runtime: LiteRT (TensorFlow Lite)

Date: 2026-12-14 · Status: Accepted · Build: 002

## Assessment

| Criterion | LiteRT 2.16.1 | ONNX Runtime Mobile | ExecuTorch | MediaPipe Tasks |
|---|---|---|---|---|
| License | Apache-2.0 | MIT | Apache-2.0 | Apache-2.0 |
| Android maturity | Very high | High | Early | High |
| Offline | Yes | Yes | Yes | Yes (models separate) |
| CPU/GPU/NPU | XNNPACK CPU, GPU delegate, NNAPI | CPU/GPU/NNAPI | Early delegates | Delegates via TFLite |
| Model availability for our graphs | Native (tflite) | Conversion needed | Conversion needed | Bundled, but binaries only on web CDN |
| Provenance for pinned binaries | Official Google Maven + google/mediapipe git history | - | - | Not pin-able from a license-transparent source |

## Decision

Use `org.tensorflow:tensorflow-lite:2.16.1` behind a narrow wrapper
(`runtime/LiteRtModelRunner`) exposing only: model load, input/output shapes,
multi-output run, close. GPU/NPU delegates are interface-ready but disabled
pending on-device validation. No telemetry or network capability is used.
