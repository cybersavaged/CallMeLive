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
            val count = data.readIntLe()
            val out = IntArray(count * 3)
            for (i in out.indices) {
                out[i] = data.readIntLe()
            }
            out
        }
    }

    /** The asset is little-endian; DataInputStream.readInt is big-endian. */
    private fun java.io.DataInputStream.readIntLe(): Int {
        val b0 = read()
        val b1 = read()
        val b2 = read()
        val b3 = read()
        require(b0 >= 0 && b1 >= 0 && b2 >= 0 && b3 >= 0) { "truncated topology asset" }
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }
}
