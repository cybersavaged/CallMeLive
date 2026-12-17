package com.callmelive.perception

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.callmelive.CallMeLiveApplication
import com.callmelive.camera.CameraFrame

/**
 * Verifies the perception fallback behavior on the JVM test environment, where
 * the LiteRT native runtime cannot load: the perceiver must degrade to the
 * UNAVAILABLE state without crashing, must never fabricate face results, and
 * must stay inert on metadata-only frames.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = CallMeLiveApplication::class)
class OnDeviceFacePerceiverFallbackTest {

    private val context = ApplicationProvider.getApplicationContext<CallMeLiveApplication>()

    @Test
    fun `perceiver reports a defined status without crashing`() {
        val perceiver = OnDeviceFacePerceiver(context, context.performanceMonitor)
        assertTrue(
            "unexpected status ${perceiver.status}",
            perceiver.status == PerceptionStatus.ACTIVE || perceiver.status == PerceptionStatus.UNAVAILABLE,
        )
        perceiver.close()
    }

    @Test
    fun `metadata-only frames never produce results`() {
        val perceiver = OnDeviceFacePerceiver(context, context.performanceMonitor)
        val frame = CameraFrame(1L, 90, 640, 480, CameraFrame.FORMAT_YUV_420_888)
        perceiver.onFrame(frame)
        assertNull(perceiver.latestResult)
        perceiver.close()
    }

    @Test
    fun `application exposes the perceiver through the pipeline`() {
        val perceiver = context.facePerceiver
        assertNotNull(perceiver)
        assertEquals("perception", perceiver.name)
        assertTrue(context.framePipeline.stageNames().contains("perception"))
    }
}
