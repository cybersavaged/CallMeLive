package com.callmelive.transformation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FaceMeshTopologyTest {

    @Test
    fun `vendored topology asset loads with the verified canonical shape`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val topology = FaceMeshTopology.fromAssets(context.assets)
        assertEquals(898, topology.triangleCount)
        assertEquals(468, topology.meshVertexCount)
        assertEquals(36, topology.faceOvalLoop.size)
    }

    @Test
    fun `triangle indices stay within the mesh vertex range`() {
        val topology = TestTopology.topology
        for (index in topology.triangleIndices) {
            assertTrue(index in 0 until topology.meshVertexCount)
        }
    }

    @Test
    fun `every mesh vertex is referenced by the triangulation`() {
        val topology = TestTopology.topology
        val used = HashSet<Int>()
        for (index in topology.triangleIndices) {
            used.add(index)
        }
        assertEquals(topology.meshVertexCount, used.size)
    }

    @Test
    fun `face oval loop starts at the canonical forehead vertex`() {
        assertEquals(FaceMeshTopology.OVAL_START, TestTopology.topology.faceOvalLoop.first())
    }

    @Test
    fun `face oval loop is a closed walk over shared boundary edges`() {
        val topology = TestTopology.topology
        val loop = topology.faceOvalLoop
        for (i in loop.indices) {
            val a = loop[i]
            val b = loop[(i + 1) % loop.size]
            assertTrue(
                "consecutive oval vertices $a,$b must share a triangle",
                sharesTriangle(topology, a, b),
            )
        }
    }

    @Test
    fun `boundary extraction is deterministic and rotation-invariant to input order`() {
        val triangles = TestTopology.topology.triangleIndices
        val reversed = IntArray(triangles.size) { i -> triangles[triangles.size - 1 - i] }
        val loopA = FaceMeshTopology.extractBoundaryLoop(triangles)
        val loopB = FaceMeshTopology.extractBoundaryLoop(reversed)
        assertEquals(loopA.toSet(), loopB.toSet())
        assertEquals(FaceMeshTopology.OVAL_START, loopB.first())
    }

    private fun sharesTriangle(topology: FaceMeshTopology, a: Int, b: Int): Boolean {
        for (t in 0 until topology.triangleCount) {
            val (i, j, k) = topology.triangle(t)
            val vertices = setOf(i, j, k)
            if (a in vertices && b in vertices) return true
        }
        return false
    }
}
