# 0010 — Face mesh topology: vendored canonical model triangulation

Date: 2026-12-14 · Status: Accepted · Build: 003

## Decision

Vendor the triangle connectivity of the 468-point canonical face mesh as a
compact binary asset, `app/src/main/assets/models/face_mesh_topology.bin`
(10,780 bytes), extracted from the official MediaPipe
`canonical_face_model.obj` at
`google-ai-edge/mediapipe`, commit
`139237092fedef164a17840aceb4e628244f8173` — the same pinned commit as the
vendored `face_landmark.tflite` / `face_detection_short_range.tflite` binaries
(docs/DECISIONS/0009). License: Apache-2.0; provenance and SHA-256 recorded in
`docs/MODEL_LICENSE_REGISTER.md`.

Asset format: little-endian int32
`[triangleCount, i0, j0, k0, i1, j1, k1, ...]`.

Verified facts about the upstream OBJ (checked programmatically during Build
003, not assumed):

- exactly **468 vertices** and **898 triangles**;
- every triangle index is in `0..467`, and every vertex is referenced by at
  least one triangle;
- the triangulation has exactly **one boundary loop** (edges belonging to
  exactly one triangle) of **36 vertices** — the face oval — which
  `FaceMeshTopology.extractBoundaryLoop` derives at load time (never
  hardcoded) and rotates to start at the canonical forehead vertex **10**:
  `10, 109, 67, 103, 54, 21, 162, 127, 234, 93, 132, 58, 172, 136, 150, 149,
  176, 148, 152, 377, 400, 378, 379, 365, 397, 288, 361, 323, 454, 356, 389,
  251, 284, 332, 297, 338`.

This matches the vertex indexing of the vendored `face_landmark.tflite` model
(the MediaPipe 468-point face mesh), so no index remapping is needed between
model output and topology.

## Rationale

- The warp stage needs triangle connectivity (for triangle-based deformation)
  and the outer contour (for masking). Inventing landmark groups or indices
  was explicitly prohibited; deriving them from the authoritative model file
  removes guesswork and makes both machine-verifiable.
- The OBJ itself is large and contains 3D positions we do not need (landmarks
  come from the tflite model at runtime); only connectivity is vendored.
- Extraction is deterministic and covered by tests (`FaceMeshTopologyTest`
  asserts counts, index range, full vertex coverage, loop start, closed walk).

## Alternatives considered

- **Hardcoding the oval indices** in source: rejected — unverifiable constants
  and duplicating upstream data without provenance.
- **Parsing the OBJ at runtime**: rejected — larger asset, slower startup, and
  the OBJ also carries geometry/UV data we never use.
- **MediaPipe Tasks `face_landmarker.task` bundle**: rejected again (same
  reasons as docs/DECISIONS/0009 — non-pinnable distribution channel).

## Consequences

- A new bundled asset must stay registered in `docs/MODEL_LICENSE_REGISTER.md`
  and be re-verified (hash) on any update.
- Triangle winding in the OBJ's 2D projection is **mixed** (both orientations
  occur); the warp engine therefore validates degeneracy per triangle by
  comparing the *sign* of the signed area (not a fixed orientation).
