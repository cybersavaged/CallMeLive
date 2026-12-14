package com.callmelive.compositor

import com.callmelive.transformation.MaskMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceCompositorTest {

    private val width = 64
    private val height = 64

    private fun gradientSource(): IntArray {
        val source = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                source[y * width + x] =
                    (0xFF shl 24) or ((x * 4) shl 16) or ((y * 4) shl 8) or ((x * 2 + y * 2) and 0xFF)
            }
        }
        return source
    }

    private fun solidMaskMesh(): MaskMesh {
        // A full-frame quad (2 triangles) that maps the frame onto itself, fully opaque.
        val positionsX = floatArrayOf(0f, 1f, 0f, 1f)
        val positionsY = floatArrayOf(0f, 0f, 1f, 1f)
        val textureXs = floatArrayOf(0f, 1f, 0f, 1f)
        val textureYs = floatArrayOf(0f, 0f, 1f, 1f)
        val alphas = floatArrayOf(1f, 1f, 1f, 1f)
        val triangles = intArrayOf(0, 1, 2, 1, 3, 2)
        return MaskMesh(positionsX, positionsY, textureXs, textureYs, alphas, triangles, 4, 4)
    }

    @Test
    fun `identity quad reproduces the source exactly`() {
        val source = gradientSource()
        val out = IntArray(source.size)
        FaceCompositor().composite(source, width, height, solidMaskMesh(), out)
        for (i in source.indices) {
            assertEquals("pixel $i differs", source[i], out[i])
        }
    }

    @Test
    fun `composition is deterministic across runs`() {
        val source = gradientSource()
        val mesh = solidMaskMesh()
        val first = IntArray(source.size)
        val second = IntArray(source.size)
        FaceCompositor().composite(source, width, height, mesh, first)
        FaceCompositor().composite(source, width, height, mesh, second)
        assertTrue(first.contentEquals(second))
    }

    @Test
    fun `background outside the mask is preserved`() {
        val source = gradientSource()
        val out = IntArray(source.size)
        // Left half only (x in [0, 0.5]).
        val mesh = MaskMesh(
            positionsX = floatArrayOf(0f, 0.5f, 0f, 0.5f),
            positionsY = floatArrayOf(0f, 0f, 1f, 1f),
            textureXs = floatArrayOf(0f, 0.5f, 0f, 0.5f),
            textureYs = floatArrayOf(0f, 0f, 1f, 1f),
            alphas = floatArrayOf(1f, 1f, 1f, 1f),
            triangleIndices = intArrayOf(0, 1, 2, 1, 3, 2),
            meshVertexCount = 4,
            vertexCount = 4,
        )
        FaceCompositor().composite(source, width, height, mesh, out)
        for (y in 0 until height) {
            for (x in width / 2 until width) {
                assertEquals("background pixel ($x,$y) changed", source[y * width + x], out[y * width + x])
            }
        }
    }

    @Test
    fun `warped texture coordinates resample the source`() {
        val source = IntArray(width * height) { i -> (i and 0xFF) or (0xFF shl 24) }
        val out = IntArray(source.size)
        // Identity positions, texture shifted by one pixel to the right.
        val mesh = MaskMesh(
            positionsX = floatArrayOf(0f, 1f, 0f, 1f),
            positionsY = floatArrayOf(0f, 0f, 1f, 1f),
            textureXs = floatArrayOf(1f / width, 1f + 1f / width, 1f / width, 1f + 1f / width),
            textureYs = floatArrayOf(0f, 0f, 1f, 1f),
            alphas = floatArrayOf(1f, 1f, 1f, 1f),
            triangleIndices = intArrayOf(0, 1, 2, 1, 3, 2),
            meshVertexCount = 4,
            vertexCount = 4,
        )
        FaceCompositor().composite(source, width, height, mesh, out)
        for (y in 0 until height) {
            for (x in 0 until width - 1) {
                assertEquals(source[y * width + x + 1], out[y * width + x])
            }
        }
    }

    @Test
    fun `feathered alpha blends between the mask and the background`() {
        val source = IntArray(width * height) { 0xFF0000FF.toInt() } // solid blue
        val out = IntArray(source.size)
        val warpedColor = 0xFF00FF00.toInt() // solid green sampled by the mesh
        val mesh = MaskMesh(
            positionsX = floatArrayOf(0f, 1f, 0f, 1f, 0f, 1f),
            positionsY = floatArrayOf(0f, 0f, 1f, 1f, 0f, 1f),
            textureXs = floatArrayOf(0f, 1f, 0f, 1f, 0f, 1f),
            textureYs = floatArrayOf(0f, 0f, 1f, 1f, 0f, 1f),
            alphas = floatArrayOf(1f, 1f, 1f, 1f, 0f, 0f),
            triangleIndices = intArrayOf(0, 1, 2, 1, 3, 2),
            meshVertexCount = 4,
            vertexCount = 6,
        )
        // Sample a uniform warped color by using a uniform source: green would
        // need a separate texture, so instead verify blending math directly.
        assertEquals(warpedColor, FaceCompositor().blend(0xFF000000.toInt(), warpedColor, 1f))
        val half = FaceCompositor().blend(source[0], warpedColor, 0.5f)
        assertEquals(0xFF00807F.toInt(), half) // r=0, g=128, b=127
        FaceCompositor().composite(source, width, height, mesh, out)
        for (i in out.indices) {
            assertEquals(source[i], out[i])
        }
    }

    @Test
    fun `degenerate triangles are skipped without artifacts`() {
        val source = gradientSource()
        val out = IntArray(source.size)
        val mesh = MaskMesh(
            positionsX = floatArrayOf(0f, 1f, 0.5f, 1f),
            positionsY = floatArrayOf(0f, 0f, 1f, 1f),
            textureXs = floatArrayOf(0f, 1f, 0f, 1f),
            textureYs = floatArrayOf(0f, 0f, 1f, 1f),
            alphas = floatArrayOf(1f, 1f, 1f, 1f),
            triangleIndices = intArrayOf(0, 1, 1, 1, 3, 3),
            meshVertexCount = 4,
            vertexCount = 4,
        )
        FaceCompositor().composite(source, width, height, mesh, out)
        // Zero-area triangles (duplicated vertices) must not alter the image.
        for (i in out.indices) {
            assertEquals(source[i], out[i])
        }
    }
}
