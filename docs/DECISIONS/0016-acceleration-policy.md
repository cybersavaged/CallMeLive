# 0016 — Acceleration policy: opt-in delegates with guaranteed CPU fallback

Date: 2026-12-17 · Status: Accepted · Build: 004

## Context

Build 004 requires hardware acceleration to be evaluated, but implemented only
when compatibility, correctness, and measured performance gains are all
verified. No physical device was attached to the CI/build environment during
this build, so no GPU/NPU numbers exist. Two failure classes must be designed
for:

- **Init-time failure**: a delegate may be unavailable (old API level, missing
  vendor driver, unsupported ops in the model graph).
- **Run-time failure**: a delegate may initialize but fail during inference
  (driver bugs, memory pressure), and a failing delegate must not be retried
  because it can leave the interpreter in an unusable state.

## Decision

- `LiteRtModelRunner` accepts an `AccelerationMode` (`CPU` default, `NNAPI`).
- NNAPI is chosen as the first hardware option because it ships inside the
  existing `org.tensorflow:tensorflow-lite` artifact (no new dependency, no
  extra license surface) and degrades per-device. The GPU delegate
  (`org.tensorflow:tensorflow-lite-gpu`) is deliberately NOT added until it
  can be measured on devices: it is a new binary dependency whose
  initialization cost, memory footprint, operator coverage and stability on
  the target models are unknown.
- Any inference exception while a delegate is active permanently downgrades
  the runner to CPU for the remainder of its lifetime and rethrows, so the
  perceiver's per-frame error handling (and the existing `UNAVAILABLE`
  fallback) applies unchanged.
- The CPU path keeps its current behavior (XNNPACK multi-thread) and remains
  the only mode exercised by CI.

## Consequences

- CPU fallback is structural, not best-effort: it cannot regress because it is
  the default path.
- Enabling NNAPI on a device is an explicit opt-in for the device validation
  matrix; the effective mode is observable (`effectiveMode`) and will be
  recorded in the device validation report.
- If NNAPI shows no measured benefit (or any correctness drift) on devices,
  the mode stays disabled in production with no code path change.
- A future GPU delegate addition must follow the same contract:
  opt-in, contract-verified, run-time-downgrade to CPU.
