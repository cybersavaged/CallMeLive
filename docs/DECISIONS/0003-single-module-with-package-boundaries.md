# ADR 0003 — Single Gradle module with strict package boundaries

- Status: Accepted (BUILD 001)
- Context: The spec lists twelve architectural boundaries (app, camera, pipeline,
  perception, transformation, compositor, rendering, recording, streaming,
  performance, privacy, diagnostics) but does not require one Gradle module each.

## Decision

BUILD 001 is a single `:app` module. Boundaries are enforced by package structure
and interface seams, not by Gradle modules.

## Rationale

- At BUILD 001 only three boundaries contain real code (ui, camera, performance/
  diagnostics). Empty modules add build time and ceremony with zero isolation.
- Package boundaries keep the seams explicit: `perception`, `transformation`,
  `compositor`, `rendering` expose interfaces only, with no-op implementations.
- Gradle modules earn their place when a boundary has its own dependencies
  (e.g. an `:ai` module containing TFLite/ONNX runtime) or benefits from build
  caching — expected from BUILD 002/003 onward.

## Consequences

- Positive: minimal build, fastest CI, no premature API surface.
- Negative: no compiler-enforced dependency direction yet; discipline is required.
- Migration path: packages were named so each can be lifted into a module with a
  `build.gradle.kts` and a namespace change, without renaming classes.
