# ADR 0005 — No AI model integrated in BUILD 001

- Status: Accepted (BUILD 001)
- Context: The product requires on-device face transformation, but no model has
  been assessed for licensing, compatibility, or quality.

## Decision

BUILD 001 contains no AI model, no model download, and no inference runtime.
Only replaceable interfaces exist (`perception.FacePerceiver`,
`transformation.FaceTransformer`).

## Rationale

- Integrating an unverified model would risk license violations (many public
  face-swap models are non-commercial or research-only) and unmeasured quality.
- Model selection requires a documented assessment: license terms, on-device
  runtime compatibility (TFLite / NNAPI / GPU delegate / ONNX Runtime Mobile),
  input/output contract, latency and memory on target hardware.
- Downloading weights without that assessment is explicitly prohibited by the
  governing specification.

## Consequences

- BUILD 001 makes no transformation claims anywhere in UI or docs.
- BUILD 002 (perception: detection, landmarks, alignment, tracking) proceeds
  independently of model selection and unblocks the transformation decision.
- The transformation stage will remain disabled until a model passes the
  assessment; the UI keeps a persistent "AI transformation: not enabled" notice.
