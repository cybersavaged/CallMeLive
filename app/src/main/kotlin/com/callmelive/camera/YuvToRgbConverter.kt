package com.callmelive.camera

/**
 * Pure-Kotlin YUV_420_888 handling. Operating on copied byte arrays (not a live
 * ImageProxy) keeps the conversion testable in a plain JVM and makes buffer
 * ownership explicit: the analyzer copies plane bytes out of the ImageProxy,
 * converts, and only then closes the ImageProxy.
 */
class YuvPlane(
    val data: ByteArray,
    val rowStride: Int,
    val pixelStride: Int,
)

object YuvToRgbConverter {

    /**
     * Copies one ImageProxy plane (already-read bytes) into a compact
     * [YuvPlane]. Handles rowStride/pixelStride padding present on many
     * devices where rows are aligned to 16/64 bytes or chroma is semiplanar.
     */
    fun copyPlane(
        source: ByteArray,
        rowStride: Int,
        pixelStride: Int,
        planeWidth: Int,
        planeHeight: Int,
        out: ByteArray,
    ) {
        if (pixelStride == 1 && rowStride == planeWidth) {
            System.arraycopy(source, 0, out, 0, planeWidth * planeHeight)
            return
        }
        var outIndex = 0
        for (row in 0 until planeHeight) {
            val rowStart = row * rowStride
            if (pixelStride == 1) {
                System.arraycopy(source, rowStart, out, outIndex, planeWidth)
                outIndex += planeWidth
            } else {
                for (col in 0 until planeWidth) {
                    out[outIndex++] = source[rowStart + col * pixelStride]
                }
            }
        }
    }

    /**
     * Converts compacted YUV_420_888 planes to ARGB integers (BT.601, the
     * color space Android camera HALs produce). Chroma is sampled with the
     * standard 2x2 subsampling of YUV_420_888 and clamped at plane edges.
     */
    fun yuv420ToArgb(
        y: YuvPlane,
        u: YuvPlane,
        v: YuvPlane,
        width: Int,
        height: Int,
        out: IntArray,
    ) {
        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2
        for (row in 0 until height) {
            val chromaRow = row / 2
            for (col in 0 until width) {
                val chromaCol = col / 2
                val yIndex = row * width + col
                val cIndex = chromaRow * chromaWidth + chromaCol

                val yValue = y.data[yIndex].toInt() and 0xFF
                val uValue = sampleChroma(u, chromaRow, chromaCol, chromaWidth, chromaHeight)
                val vValue = sampleChroma(v, chromaRow, chromaCol, chromaWidth, chromaHeight)

                val uOffset = uValue - 128
                val vOffset = vValue - 128

                var r = yValue + (1.402f * vOffset).toInt()
                var g = yValue - ((0.344136f * uOffset + 0.714136f * vOffset).toInt())
                var b = yValue + (1.772f * uOffset).toInt()

                if (r < 0) r = 0 else if (r > 255) r = 255
                if (g < 0) g = 0 else if (g > 255) g = 255
                if (b < 0) b = 0 else if (b > 255) b = 255

                out[yIndex] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun sampleChroma(
        plane: YuvPlane,
        row: Int,
        col: Int,
        chromaWidth: Int,
        chromaHeight: Int,
    ): Int {
        val clampedRow = row.coerceAtMost(chromaHeight - 1)
        val clampedCol = col.coerceAtMost(chromaWidth - 1)
        val index = clampedRow * chromaWidth + clampedCol
        if (index >= plane.data.size) return 128
        return plane.data[index].toInt() and 0xFF
    }
}
