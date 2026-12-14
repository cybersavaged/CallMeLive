package com.callmelive

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = CallMeLiveApplication::class)
class CallMeLiveApplicationTest {

    private val app: CallMeLiveApplication =
        ApplicationProvider.getApplicationContext()

    @Test
    fun `application initializes shared performance monitor`() {
        val snapshot = app.performanceMonitor.snapshot()
        assertNotNull(snapshot)
        assertEquals(-1L, snapshot.cameraInitMs)
    }

    @Test
    fun `application initializes frame pipeline with perception and transformation stages`() {
        val names = app.framePipeline.stageNames()
        assertTrue(names.contains("perception"))
        assertTrue(names.contains("transformation"))
        assertTrue(names.contains("compositing"))
    }

    @Test
    fun `application initializes diagnostics collector`() {
        val snapshot = app.diagnosticsCollector.snapshot()
        assertNotNull(snapshot.deviceModel)
        assertNotNull(snapshot.androidVersion)
        assertTrue(snapshot.memory.totalMb > 0)
    }
}
