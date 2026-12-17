package com.callmelive.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YuvToRgbConverterTest {

    private fun planes(
        y: Int,
        u: Int,
        v: Int,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): Triple<YuvPlane, YuvPlane, YuvPlane> {
        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2
        val yData = ByteArray(width * height) { y.toByte() }
        val uData = ByteArray(chromaWidth * chromaHeight) { u.toByte() }
        val vData = ByteArray(chromaWidth * chromaHeight) { v.toByte() }
        return Triple(YuvPlane(yData, width, 1), YuvPlane(uData, chromaWidth, 1), YuvPlane(vData, chromaWidth, 1))
    }

    private fun convert(
        y: Int,
        u: Int,
        v: Int,
        width: Int = 4,
        height: Int = 4,
    ): IntArray {
        val (yPlane, uPlane, vPlane) = planes(y, u, v, width, height, width, 1)
        val out = IntArray(width * height)
        YuvToRgbConverter.yuv420ToArgb(yPlane, uPlane, vPlane, width, height, out)
        return out
    }

    @Test
    fun `gray input converts to equal rgb channels`() {
        val out = convert(y = 128, u = 128, v = 128)
        val pixel = out[0]
        assertEquals(128, pixel shr 16 and 0xFF)
        assertEquals(128, pixel shr 8 and 0xFF)
        assertEquals(128, pixel and 0xFF)
    }

    @Test
    fun `saturated u yields blue tint`() {
        val out = convert(y = 128, u = 255, v = 128)
        val pixel = out[0]
        val r = pixel shr 16 and 0xFF
        val b = pixel and 0xFF
        assertTrue(b > r)
    }

    @Test
    fun `saturated v yields red tint`() {
        val out = convert(y = 128, u = 128, v = 255)
        val pixel = out[0]
        val r = pixel shr 16 and 0xFF
        val b = pixel and 0xFF
        assertTrue(r > b)
    }

    @Test
    fun `copy plane handles row stride padding`() {
        val planeWidth = 4
        val planeHeight = 3
        val rowStride = 8
        val source = ByteArray(rowStride * planeHeight) { index ->
            (if (index % rowStride < planeWidth) (index % rowStride).toByte() else 0xEE.toByte())
        }
        val out = ByteArray(planeWidth * planeHeight)
        YuvToRgbConverter.copyPlane(source, rowStride, 1, planeWidth, planeHeight, out)
        assertEquals(byteArrayOf(0, 1, 2, 3, 0, 1, 2, 3, 0, 1, 2, 3).toList(), out.toList())
    }

    @Test
    fun `copy plane handles semiplanar pixel stride`() {
        val planeWidth = 3
        val planeHeight = 2
        val pixelStride = 2
        val rowStride = planeWidth * pixelStride
        val source = byteArrayOf(
            10.toByte(), 0xEE.toByte(), 20.toByte(), 0xEE.toByte(), 30.toByte(), 0xEE.toByte(),
            40.toByte(), 0xEE.toByte(), 50.toByte(), 0xEE.toByte(), 60.toByte(), 0xEE.toByte(),
        )
        val out = ByteArray(planeWidth * planeHeight)
        YuvToRgbConverter.copyPlane(source, rowStride, pixelStride, planeWidth, planeHeight, out)
        assertEquals(byteArrayOf(10, 20, 30, 40, 50, 60).toList(), out.toList())
    }

    @Test
    fun `alpha channel is fully opaque`() {
        val out = convert(y = 100, u = 100, v = 100)
        assertEquals(0xFF, out[0] ushr 24 and 0xFF)
    }
}
