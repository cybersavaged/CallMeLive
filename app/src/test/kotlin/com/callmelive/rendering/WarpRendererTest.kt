package com.callmelive.rendering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WarpRendererTest {

    @Test
    fun `viewport center maps to surface center for every rotation`() {
        for (rotation in intArrayOf(0, 90, 180, 270)) {
            for (mirrored in booleanArrayOf(false, true)) {
                val transform = WarpViewport.compute(640, 480, rotation, mirrored, 1080, 1920)
                val (x, y) = transform.mapPoint(0.5f, 0.5f)
                assertEquals("rotation $rotation mirrored $mirrored", 540f, x, 0.51f)
                assertEquals("rotation $rotation mirrored $mirrored", 960f, y, 0.51f)
            }
        }
    }

    @Test
    fun `fill-center crop covers the surface`() {
        val transform = WarpViewport.compute(640, 480, 90, false, 1080, 1920)
        // Upright frame is 480x640; scale = max(1080/480, 1920/640) = 3.0.
        assertEquals(3f, transform.scale, 1e-4f)
        val corners = listOf(
            transform.mapPoint(0f, 0f),
            transform.mapPoint(1f, 0f),
            transform.mapPoint(0f, 1f),
            transform.mapPoint(1f, 1f),
        )
        val minX = corners.minOf { it.first }
        val maxX = corners.maxOf { it.first }
        val minY = corners.minOf { it.second }
        val maxY = corners.maxOf { it.second }
        assertTrue("frame must cover the surface horizontally", minX <= 0f && maxX >= 1080f)
        assertTrue("frame must cover the surface vertically", minY <= 0f && maxY >= 1920f)
    }

    @Test
    fun `front lens mirroring flips the horizontal axis`() {
        val plain = WarpViewport.compute(640, 480, 0, false, 100, 100)
        val mirrored = WarpViewport.compute(640, 480, 0, true, 100, 100)
        val (leftX, _) = plain.mapPoint(0.25f, 0.5f)
        val (rightX, _) = mirrored.mapPoint(0.25f, 0.5f)
        assertEquals(100f - leftX, rightX, 1e-3f)
    }

    @Test
    fun `ninety degree rotation maps the frame top to the display right`() {
        val transform = WarpViewport.compute(640, 480, 90, false, 1000, 1000)
        // A 90-degree clockwise rotation sends the sensor's top edge (v = 0)
        // to the right edge of the upright image.
        val (x, _) = transform.mapPoint(0.5f, 0f)
        assertEquals(1000f, x, 0.01f)
        val (leftX, _) = transform.mapPoint(0.5f, 1f)
        assertEquals(0f, leftX, 0.01f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non axis-aligned rotation is rejected`() {
        WarpViewport.compute(640, 480, 45, false, 100, 100)
    }

    @Test
    fun `activation callback fires on the main looper`() {
        val surfaceView = android.opengl.GLSurfaceView(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(),
        )
        val events = mutableListOf<Boolean>()
        val renderer = GpuWarpRenderer(surfaceView) { active -> events.add(active) }
        renderer.setActive(true)
        renderer.setActive(true)
        Shadows.shadowOf(ShadowLooper.getMainLooper()).idle()
        renderer.setActive(false)
        Shadows.shadowOf(ShadowLooper.getMainLooper()).idle()
        renderer.release()
        renderer.setActive(true)
        Shadows.shadowOf(ShadowLooper.getMainLooper()).idle()
        assertEquals(listOf(true, false), events)
    }
}
