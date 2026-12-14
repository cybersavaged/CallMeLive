package com.callmelive

import android.app.ActivityManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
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
        val activityManager =
            app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo().apply {
            totalMem = 8L * 1024L * 1024L * 1024L
            availMem = 4L * 1024L * 1024L * 1024L
        }
        Shadows.shadowOf(activityManager).setMemoryInfo(memInfo)

        val snapshot = app.diagnosticsCollector.snapshot()
        assertNotNull(snapshot.deviceModel)
        assertNotNull(snapshot.androidVersion)
        assertEquals(8192L, snapshot.memory.totalMb)
        assertEquals(4096L, snapshot.memory.availableMb)
    }
}
