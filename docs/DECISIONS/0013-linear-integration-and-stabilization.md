# 0013 — Linear PR integration order and Build 003.2 stabilization

Date: 2026-12-17 · Status: Accepted · Build: 003.2

## Context

Builds 001–003.1 were delivered as a stacked draft-PR chain:

```
main
└─ PR #2  feature/android-camera-foundation → main            (Build 001)
   └─ PR #1 vibe/build002-face-perception-…  → foundation     (Build 002)
      └─ PR #3 feature/build003-face-transf.   → build002     (Build 003)
         └─ PR #4 vibe/build0031-device-qual.  → build002     (Build 003.1)
```

PR #1 was CONFLICTING with its base; PR #3/#4 targeted the Build 002 branch,
so `main` held none of the work.

## Decision

Integrate strictly in dependency order with merge commits (no force-push, no
history rewrite):

1. **PR #1**: resolve the single conflict (`docs/PERFORMANCE_REPORT.md`,
   add/add — both branches authored the report independently; kept the Build
   002 evolution, carried over Build 001's two still-true measurement
   caveats, preserved Build 001's report as `docs/BUILD_001_REPORT.md`),
   push, verify CI (66 tests green, run 50111755304), merge.
2. **PR #2** (foundation → main, now carrying Build 002): verify CI
   (run 50112767571), merge.
3. **PR #3**: retarget base to `main`, merge `main` into the branch so CI
   tests the exact merge result (125 tests green, run 50114078555), merge.
4. **PR #4**: retarget base to `main`, same procedure (131 tests green,
   run 50114591780), merge.

Result: `main` contains Builds 001 + 002 + 003 + 003.1; all four PRs MERGED
in order; no branch rewritten or force-pushed.

## Build 003.2 stabilization

The post-merge integration audit (docs/ARCHITECTURE.md "Integration audit")
found one verified defect, fixed in this build:

- **Cross-thread mask-array race (fixed).** `GpuWarpRenderer` retained a
  reference to the analyzer thread's reusable `MaskMesh` vertex arrays in its
  submission slot. The GL thread could therefore draw geometry that the next
  frame's mask generation had already overwritten — one-frame-lagged warp
  geometry (visible as rubber-banding/tearing under load). Submissions now
  copy the vertex arrays into slot-owned storage at submit time
  (`SlotMeshFill`, pre-allocated per pooled slot — no per-frame allocation;
  triangle indices are immutable and shared by reference). Regression-tested
  by `SlotMeshFillTest`; hardware verification of the visual fix belongs to
  the device matrix (DV-06/DV-07/VQ-06).

## Consequences

- Future builds branch from integrated `main`; the stacked-PR chain pattern is
  retired unless a build explicitly stacks again.
- `feature/android-camera-foundation` and the two `vibe/` branches are merged
  history — kept, never deleted.
- No performance numbers are attached to the fix beyond its O(mesh) copy cost
  (~10 KB/frame); the warp-stage latency instrumentation will capture the real
  cost during device qualification.
