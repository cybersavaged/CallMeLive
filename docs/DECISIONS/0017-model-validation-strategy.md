# 0017 — Model validation strategy: binary contracts now, numeric validation on device

Date: 2026-12-17 · Status: Accepted · Build: 004

## Context

Build 004 requires the perception models to be validated "beyond mocked
tests". The LiteRT interpreter executes through an Android native library;
the JVM unit-test environment (Robolectric or plain JUnit) cannot load it, so
genuine numeric inference against reference outputs cannot run in CI. Three
options existed:

1. Add a JVM TensorFlow runtime (e.g. `tensorflow-core-platform`) and execute
   the TFLite graphs on the host — rejected: a ~100 MB test dependency for
   limited interpreter parity, a new license/dependency surface, and TF-Java
   does not expose the TFLite Interpreter semantics (fixed anchor decode
   behavior, presence sigmoid boundaries) that the pipeline depends on.
2. Keep only mocked-tensor tests — rejected: this is exactly the gap Build 004
   closes.
3. Validate what can be validated deterministically in CI (the actual model
   binaries), and make on-device numeric validation an explicit, instrumented
   procedure.

## Decision

- CI (JVM): `TfLiteModelInspector` parses the real vendored `.tflite`
  flatbuffers and asserts the full structural contract — SHA-256 provenance,
  schema version, input/output tensor shapes and dtypes, absence of
  quantization, and operator-code presence. These tests parse the same bytes
  the device executes.
- Device: `ModelContract` re-verifies binary integrity and the interpreter's
  actual tensor shapes/dtypes at model creation, before any inference. A
  violation degrades the perceiver to `UNAVAILABLE` (never silent garbage).
  On-device numeric validation (reference outputs with tolerances, latency
  percentiles) is defined in `docs/TEST_PLAN.md` and recorded through
  `DeviceValidationReport`.
- Golden reference outputs are deliberately NOT invented in CI. They will be
  captured from a real device session and then back-ported as deterministic
  fixtures (synthetic deterministic input bitmap + recorded decoder input/
  output vectors) once a device is available.

## Consequences

- CI proves the deployed model bytes are exactly the licensed, pinned models
  whose decode math the pipeline implements.
- Numeric correctness on real hardware is a gated, instrumented step of the
  device validation matrix, not an assumption.
- The inspector is pure Kotlin and reusable for future model integrations
  (Build 005+ transformation models) without new dependencies.
