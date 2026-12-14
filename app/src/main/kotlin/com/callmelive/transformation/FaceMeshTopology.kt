package com.callmelive.transformation

import android.content.res.AssetManager
import java.io.DataInputStream

/**
 * Triangle topology of the 468-point canonical face mesh plus the ordered
 * outer face-contour (oval) loop.
 *
 * PROVENANCE (see docs/DECISIONS/0010 and docs/MODEL_LICENSE_REGISTER.md):
 * the triangle list is extracted from the official MediaPipe
 * `canonical_face_model.obj`
 * (`google-ai-edge/mediapipe`, commit `139237092fedef164a17840aceb4e628244f8173`,
 * the same pinned commit as the vendored tflite models, Apache-2.0).
 * The OBJ contains exactly 468 vertices and 898 triangles, all referencing
 * vertices 0..467; this matches the output indexing of the vendored
 * `face_landmark.tflite` model. The file is stored as little-endian int32:
 * `[triangleCount, i0, j0, k0, i1, j1, k1, ...]` (10,780 bytes).
 *
 * The face-oval loop is NOT hardcoded: it is derived at load time as the
 * single boundary loop of the triangulation (edges belonging to exactly one
 * triangle), then rotated to start at the canonical forehead vertex 10.
 */
class FaceMeshTopology private constructor(
    /** Triangle vertex indices, 3 entries per triangle, values in 0..467. */
    val triangleIndices: IntArray,
    /** Ordered outer contour loop (closed implicitly), starting at vertex 10. */
    val faceOvalLoop: IntArray,
) {
    val triangleCount: Int = triangleIndices.size / 3
    val meshVertexCount: Int = MESH_VERTEX_COUNT

    /** Returns the vertex indices of triangle [index]. */
    fun triangle(index: Int): Triple<Int, Int, Int> {
        val o = index * 3
        return Triple(triangleIndices[o], triangleIndices[o + 1], triangleIndices[o + 2])
    }

    companion object {
        const val ASSET_PATH = "models/face_mesh_topology.bin"
        const val MESH_VERTEX_COUNT = 468

        /** Canonical forehead vertex used as the documented loop start. */
        const val OVAL_START = 10

        /** Canonical face-oval boundary length (verified against the asset). */
        const val OVAL_LENGTH = 36

        /** Parses the topology from its in-memory representation. */
        fun fromTriangles(triangles: IntArray): FaceMeshTopology {
            require(triangles.size >= 3) { "topology must contain at least one triangle" }
            require(triangles.size % 3 == 0) { "triangle indices must be a multiple of 3" }
            for (index in triangles) {
                require(index in 0 until MESH_VERTEX_COUNT) {
                    "triangle vertex index out of mesh range: $index"
                }
            }
            return FaceMeshTopology(triangles.copyOf(), extractBoundaryLoop(triangles))
        }

        /** Loads and validates the vendored topology asset. */
        fun fromAssets(assets: AssetManager, path: String = ASSET_PATH): FaceMeshTopology {
            DataInputStream(assets.open(path).buffered()).use { stream ->
                val count = stream.readIntLe()
                require(count > 0) { "empty topology asset" }
                val triangles = IntArray(count * 3)
                for (i in triangles.indices) {
                    triangles[i] = stream.readIntLe()
                }
                return fromTriangles(triangles)
            }
        }

        /**
         * Reads one little-endian int32; the asset format is little-endian
         * (see the class provenance note) while [DataInputStream.readInt] is
         * big-endian by specification.
         */
        private fun DataInputStream.readIntLe(): Int {
            val b0 = read()
            val b1 = read()
            val b2 = read()
            val b3 = read()
            require(b0 >= 0 && b1 >= 0 && b2 >= 0 && b3 >= 0) { "truncated topology asset" }
            return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }

        /**
         * Derives the outer boundary loop of a triangulated mesh: edges that
         * belong to exactly one triangle. Returns the longest boundary loop,
         * oriented and rotated to start at [OVAL_START]. Pure and
         * deterministic.
         */
        fun extractBoundaryLoop(triangles: IntArray): IntArray {
            val edgeCount = HashMap<Long, Int>()
            val edgeDir = HashMap<Long, Pair<Int, Int>>()
            for (t in triangles.indices step 3) {
                val a = triangles[t]
                val b = triangles[t + 1]
                val c = triangles[t + 2]
                addEdge(edgeCount, edgeDir, a, b)
                addEdge(edgeCount, edgeDir, b, c)
                addEdge(edgeCount, edgeDir, c, a)
            }
            val adjacency = HashMap<Int, MutableList<Int>>()
            for ((key, count) in edgeCount) {
                if (count != 1) continue
                val (a, b) = edgeDir.getValue(key)
                adjacency.getOrPut(a) { ArrayList() }.add(b)
                adjacency.getOrPut(b) { ArrayList() }.add(a)
            }
            require(adjacency.isNotEmpty()) { "mesh has no boundary; it cannot be a face-oval disk" }
            for ((_, neighbors) in adjacency) {
                require(neighbors.size == 2) { "non-manifold boundary at vertex with ${neighbors.size} boundary edges" }
            }
            val visited = HashSet<Int>()
            var best: List<Int> = emptyList()
            for (start in adjacency.keys) {
                if (start in visited) continue
                val loop = ArrayList<Int>()
                var prev = -1
                var current = start
                while (true) {
                    if (current in visited) break
                    loop.add(current)
                    visited.add(current)
                    val neighbors = adjacency.getValue(current)
                    val next = neighbors.firstOrNull { it != prev } ?: break
                    prev = current
                    current = next
                    if (current == start) break
                }
                if (loop.size > best.size) best = loop
            }
            val loop = best.toIntArray()
            val startAt = loop.indexOf(OVAL_START)
            require(startAt >= 0) { "boundary loop does not contain the canonical start vertex $OVAL_START" }
            val rotated = IntArray(loop.size)
            for (i in loop.indices) {
                rotated[i] = loop[(startAt + i) % loop.size]
            }
            require(rotated.size == OVAL_LENGTH) {
                "unexpected face-oval boundary length: ${rotated.size}"
            }
            return rotated
        }

        private fun edgeKey(a: Int, b: Int): Long = (a.toLong() shl 32) or b.toLong()

        private fun addEdge(
            counts: MutableMap<Long, Int>,
            dirs: MutableMap<Long, Pair<Int, Int>>,
            a: Int,
            b: Int,
        ) {
            val key = if (a < b) edgeKey(a, b) else edgeKey(b, a)
            counts[key] = (counts[key] ?: 0) + 1
            dirs[key] = if (a < b) a to b else b to a
        }
    }
}
