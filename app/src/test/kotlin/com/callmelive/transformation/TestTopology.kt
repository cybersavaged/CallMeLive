package com.callmelive.transformation

/**
 * Shared in-memory topology for JVM tests (no Robolectric needed): derived
 * from the same triangle list the vendored asset contains, reconstructed
 * from the canonical model by the asset generator.
 */
object TestTopology {
    val topology: FaceMeshTopology by lazy {
        FaceMeshTopology.fromTriangles(CanonicalTriangles.INDICES)
    }
}

/** Triangle list mirrored from app/src/main/assets/models/face_mesh_topology.bin. */
object CanonicalTriangles {
    val INDICES: IntArray by lazy {
        val stream = CanonicalTriangles::class.java
            .getResourceAsStream("/face_mesh_topology_test.bin")
            ?: error("face_mesh_topology_test.bin missing from test resources")
        java.io.DataInputStream(stream.buffered()).use { data ->
            val count = data.readInt()
            val out = IntArray(count * 3)
            for (i in out.indices) {
                out[i] = data.readInt()
            }
            out
        }
    }
}
