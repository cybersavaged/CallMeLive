package com.callmelive.rendering

import com.callmelive.transformation.MaskMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the renderer's mesh-ownership rule: a submission copies the mask
 * vertex arrays into slot-owned storage, so later mutations of the analyzer
 * thread's reusable [MaskMesh] arrays (the next frame's generation) can never
 * change what the GL thread draws.
 */
class SlotMeshFillTest {

    private fun mesh(vertexCount: Int, positions: FloatArray, alphas: FloatArray): MaskMesh =
        MaskMesh(
            positionsX = positions,
            positionsY = FloatArray(vertexCount),
            textureXs = FloatArray(vertexCount),
            textureYs = FloatArray(vertexCount),
            alphas = alphas,
            triangleIndices = IntArray(3),
            meshVertexCount = vertexCount,
            vertexCount = vertexCount,
        )

    @Test
    fun `fill copies every vertex array and returns the vertex count`() {
        val count = 4
        val mesh = mesh(
            count,
            floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f),
            floatArrayOf(1f, 0.75f, 0.5f, 0f),
        )
        val dstX = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstY = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstU = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstV = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstA = FloatArray(SlotMeshFill.MAX_VERTICES)

        val copied = SlotMeshFill.fill(dstX, dstY, dstU, dstV, dstA, mesh)

        assertEquals(count, copied)
        assertEquals(0.1f, dstX[0], 1e-6f)
        assertEquals(0.4f, dstX[3], 1e-6f)
        assertEquals(0f, dstA[3], 1e-6f)
        assertEquals(1f, dstA[0], 1e-6f)
    }

    @Test
    fun `mutating the source arrays after submission never changes slot data`() {
        val count = 3
        val positions = floatArrayOf(1f, 2f, 3f)
        val alphas = floatArrayOf(1f, 1f, 1f)
        val src = mesh(count, positions, alphas)
        val dstX = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstY = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstU = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstV = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstA = FloatArray(SlotMeshFill.MAX_VERTICES)

        SlotMeshFill.fill(dstX, dstY, dstU, dstV, dstA, src)

        positions[0] = 99f
        src.positionsY[1] = 99f
        src.textureXs[2] = 99f
        src.textureYs[0] = 99f
        src.alphas[2] = 99f

        assertEquals(1f, dstX[0], 1e-6f)
        assertEquals(0f, dstY[1], 1e-6f)
        assertEquals(0f, dstU[2], 1e-6f)
        assertEquals(0f, dstV[0], 1e-6f)
        assertEquals(1f, dstA[2], 1e-6f)
    }

    @Test
    fun `full mask capacity is supported`() {
        val count = SlotMeshFill.MAX_VERTICES
        val src = mesh(count, FloatArray(count) { it.toFloat() }, FloatArray(count))
        val dstX = FloatArray(SlotMeshFill.MAX_VERTICES)
        val copied = SlotMeshFill.fill(
            dstX,
            FloatArray(SlotMeshFill.MAX_VERTICES),
            FloatArray(SlotMeshFill.MAX_VERTICES),
            FloatArray(SlotMeshFill.MAX_VERTICES),
            FloatArray(SlotMeshFill.MAX_VERTICES),
            src,
        )
        assertEquals(count, copied)
        assertEquals((count - 1).toFloat(), dstX[count - 1], 1e-6f)
    }

    @Test
    fun `refill for the next frame fully overwrites the previously drawn range`() {
        val first = mesh(4, floatArrayOf(1f, 2f, 3f, 4f), floatArrayOf(1f, 1f, 1f, 1f))
        val dstX = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstY = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstU = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstV = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstA = FloatArray(SlotMeshFill.MAX_VERTICES)
        SlotMeshFill.fill(dstX, dstY, dstU, dstV, dstA, first)

        val second = mesh(2, floatArrayOf(9f, 9f), floatArrayOf(0.5f, 0.25f))
        val copied = SlotMeshFill.fill(dstX, dstY, dstU, dstV, dstA, second)

        assertEquals(2, copied)
        assertEquals(9f, dstX[0], 1e-6f)
        assertEquals(9f, dstX[1], 1e-6f)
        assertEquals(0.5f, dstA[0], 1e-6f)
        assertEquals(0.25f, dstA[1], 1e-6f)
    }

    @Test
    fun `mesh-copy smoke benchmark stays far below the frame budget`() {
        val count = SlotMeshFill.MAX_VERTICES
        val src = mesh(count, FloatArray(count) { it.toFloat() }, FloatArray(count))
        val dstX = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstY = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstU = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstV = FloatArray(SlotMeshFill.MAX_VERTICES)
        val dstA = FloatArray(SlotMeshFill.MAX_VERTICES)

        val samples = LongArray(200)
        for (i in samples.indices) {
            val start = System.nanoTime()
            SlotMeshFill.fill(dstX, dstY, dstU, dstV, dstA, src)
            samples[i] = System.nanoTime() - start
        }
        samples.sort()
        val medianNanos = samples[samples.size / 2]

        assertTrue(
            "median fill took ${medianNanos}ns — a 504-vertex copy must stay in the " +
                "microsecond range (regression bound, not a hardware measurement)",
            medianNanos < 1_000_000L,
        )
    }

    @Test
    fun `oversized mesh is rejected instead of silently truncated`() {
        val oversized = SlotMeshFill.MAX_VERTICES + 1
        val src = mesh(oversized, FloatArray(oversized), FloatArray(oversized))
        val dst = FloatArray(SlotMeshFill.MAX_VERTICES)
        assertThrows(ArrayIndexOutOfBoundsException::class.java) {
            SlotMeshFill.fill(dst, dst, dst, dst, dst, src)
        }
        assertTrue(dst[0] == 0f)
    }
}
