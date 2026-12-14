package com.callmelive.compositor

import com.callmelive.transformation.MaskMesh

/**
 * CPU reference compositor: rasterizes the warped face mesh with its feather
 * mask over the ORIGINAL camera frame.
 *
 * This is the correctness reference for the GPU warp renderer (same mesh,
 * same alpha semantics, same texture mapping) and the software fallback when
 * GPU rendering cannot be used. It is deterministic: identical inputs always
 * produce identical output arrays.
 *
 * Rasterization rules:
 *  - Output pixels are sampled at pixel centers.
 *  - A triangle covers a pixel when the pixel center passes the standard
 *    top-left-inside barycentric test (conservative inside test for all
 *    windings, so mesh and ring triangles with mixed winding both render).
 *  - The warped triangle is sampled INVERSELY: the barycentric coordinates
 *    of the output point inside the displaced triangle are applied to the
 *    source triangle to find the source sample point (nearest-neighbor).
 *  - Alpha is interpolated with the same barycentric coordinates and blended
 *    over the untouched background pixel: out = src*(1-a) + warped*a.
 *  - Pixels outside every triangle keep the original frame exactly.
 *
 * No allocation beyond the caller's buffers; single-threaded contract.
 */
class FaceCompositor {

    fun composite(
        source: IntArray,
        width: Int,
        height: Int,
        mesh: MaskMesh,
        out: IntArray,
    ) {
        require(source.size == width * height) { "source size mismatch" }
        require(out.size == source.size) { "output size mismatch" }
        System.arraycopy(source, 0, out, 0, source.size)
        val triangles = mesh.triangleIndices
        for (t in triangles.indices step 3) {
            rasterizeTriangle(source, width, height, mesh, triangles[t], triangles[t + 1], triangles[t + 2], out)
        }
    }

    private fun rasterizeTriangle(
        source: IntArray,
        width: Int,
        height: Int,
        mesh: MaskMesh,
        a: Int,
        b: Int,
        c: Int,
        out: IntArray,
    ) {
        val ax = mesh.positionsX[a] * width
        val ay = mesh.positionsY[a] * height
        val bx = mesh.positionsX[b] * width
        val by = mesh.positionsY[b] * height
        val cx = mesh.positionsX[c] * width
        val cy = mesh.positionsY[c] * height
        val area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay)
        if (area == 0f) return
        val invArea = 1f / area

        val minX = maxOf(0, minOf(ax, bx, cx).toInt())
        val maxX = minOf(width - 1, ceilOf(maxOf(ax, bx, cx)))
        val minY = maxOf(0, minOf(ay, by, cy).toInt())
        val maxY = minOf(height - 1, ceilOf(maxOf(ay, by, cy)))
        if (minX > maxX || minY > maxY) return

        for (py in minY..maxY) {
            val pyf = py + 0.5f
            for (px in minX..maxX) {
                val pxf = px + 0.5f
                val wA = ((bx - pxf) * (cy - pyf) - (cx - pxf) * (by - pyf)) * invArea
                val wB = ((cx - pxf) * (ay - pyf) - (ax - pxf) * (cy - pyf)) * invArea
                val wC = 1f - wA - wB
                if (wA < -EPSILON || wB < -EPSILON || wC < -EPSILON) continue
                val sx = wA * mesh.textureXs[a] + wB * mesh.textureXs[b] + wC * mesh.textureXs[c]
                val sy = wA * mesh.textureYs[a] + wB * mesh.textureYs[b] + wC * mesh.textureYs[c]
                val sampleX = (sx * width).toInt().coerceIn(0, width - 1)
                val sampleY = (sy * height).toInt().coerceIn(0, height - 1)
                val warped = source[sampleY * width + sampleX]
                val alpha = (wA * mesh.alphas[a] + wB * mesh.alphas[b] + wC * mesh.alphas[c])
                    .coerceIn(0f, 1f)
                if (alpha <= 0f) continue
                val background = out[py * width + px]
                out[py * width + px] = blend(background, warped, alpha)
            }
        }
    }

    /** ARGB blend, channel-exact, no rounding drift for alpha 0/1. */
    internal fun blend(background: Int, warped: Int, alpha: Float): Int {
        if (alpha >= 1f) return warped
        if (alpha <= 0f) return background
        val a = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        val invA = 255 - a
        val r = (warmed(warped, 16) * a + warmed(background, 16) * invA + 127) / 255
        val g = (warmed(warped, 8) * a + warmed(background, 8) * invA + 127) / 255
        val b = (warmed(warped, 0) * a + warmed(background, 0) * invA + 127) / 255
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun warmed(pixel: Int, shift: Int): Int = (pixel shr shift) and 0xFF

    private fun ceilOf(value: Float): Int {
        val i = value.toInt()
        return if (value > i) i + 1 else i
    }

    companion object {
        /** Barycentric tolerance for pixel-center inside tests. */
        const val EPSILON = 1e-4f
    }
}
