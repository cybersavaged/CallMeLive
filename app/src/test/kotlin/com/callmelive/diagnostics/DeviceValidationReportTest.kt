package com.callmelive.diagnostics

import android.app.ActivityManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.performance.WarpStage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Verifies the device-validation report format (BUILD 003.1): well-formed
 * JSON with the fixed schema sections, counter values carried through from
 * the performance monitor verbatim, US-locale finite numbers, correct string
 * escaping, and the app-private save path used by the physical test matrix.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceValidationReportTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Populates a monitor with known, non-zero counters from every stage. */
    private fun exercisedMonitor(): PerformanceMonitor {
        val monitor = PerformanceMonitor()
        monitor.onFrameDelivered(0L)
        monitor.onFrameDelivered(1_000_000_000L)
        monitor.onFrameDelivered(2_000_000_000L)
        monitor.onFrameDropped()
        monitor.onCameraInitialized(210L)
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_DETECTION, 12_500_000L)
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_LANDMARKS, 9_800_000L)
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_TRACKING, 1_100_000L)
        monitor.onPerceptionTotal(24_100_000L)
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_DETECTION, 30_400_000L)
        monitor.onPerceptionTotal(31_200_000L)
        monitor.onWarpStage(WarpStage.GEOMETRY, 1_750_000L)
        monitor.onWarpStage(WarpStage.MASK, 2_600_000L)
        monitor.onWarpStage(WarpStage.MASK, 4_250_000L)
        monitor.onWarpStage(WarpStage.COPY, 900_000L)
        monitor.onPerceptionStatus("active")
        monitor.onPerceptionConfidence(0.92f)
        monitor.onFaceLost()
        monitor.onFaceRecovered()
        return monitor
    }

    private fun reportJson(): String {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(activityManager).setMemoryInfo(
            ActivityManager.MemoryInfo().apply {
                totalMem = 6L * 1024L * 1024L * 1024L
                availMem = 2L * 1024L * 1024L * 1024L
            },
        )
        val collector = DiagnosticsCollector(context, exercisedMonitor())
        return collector.validationReportJson(1_700_000_000_000L)
    }

    @Test
    fun `report parses as JSON with schema, device, memory and performance sections`() {
        val report = JSONObject(reportJson())

        assertEquals(DeviceValidationReport.SCHEMA, report.getString("schema"))
        assertEquals("2023-11-14T22:13:20Z", report.getString("capturedAtUtc"))

        val device = report.getJSONObject("device")
        assertNotNull(device.getString("manufacturer"))
        assertNotNull(device.getString("model"))
        assertNotNull(device.getString("androidVersion"))
        assertTrue(device.getInt("sdkInt") > 0)
        assertNotNull(device.getString("hardware"))
        assertTrue(device.getJSONArray("abis").length() > 0)
        assertTrue(device.getInt("displayWidthPx") > 0)
        assertTrue(device.getInt("displayHeightPx") > 0)
        assertTrue(device.getInt("densityDpi") > 0)

        val memory = report.getJSONObject("memory")
        assertEquals(6144L, memory.getLong("totalMb"))
        assertEquals(2048L, memory.getLong("availableMb"))
        assertFalse(memory.getBoolean("lowMemory"))
    }

    @Test
    fun `report carries performance counters through verbatim`() {
        val snapshot = DiagnosticsCollector(context, exercisedMonitor()).snapshot()
        val performance = JSONObject(reportJson()).getJSONObject("performance")

        assertEquals(snapshot.performance.cameraFps, performance.getDouble("cameraFps"), 0.005)
        assertEquals(
            snapshot.performance.framesDelivered,
            performance.getLong("framesDelivered"),
        )
        assertEquals(snapshot.performance.framesDropped, performance.getLong("framesDropped"))
        assertEquals(
            snapshot.performance.cameraInitMs,
            performance.getLong("cameraInitMs"),
        )

        val perception = performance.getJSONObject("perception")
        assertEquals("active", perception.getString("status"))
        assertEquals(
            snapshot.performance.perception.detectionMedianMs,
            perception.getDouble("detectionMedianMs"),
            0.005,
        )
        assertEquals(
            snapshot.performance.perception.landmarkMedianMs,
            perception.getDouble("landmarkMedianMs"),
            0.005,
        )
        assertEquals(
            snapshot.performance.perception.perceptionTotalMedianMs,
            perception.getDouble("totalMedianMs"),
            0.005,
        )
        assertEquals(
            snapshot.performance.perception.perceptionTotalP95Ms,
            perception.getDouble("totalP95Ms"),
            0.005,
        )
        assertEquals(0.920, perception.getDouble("confidence"), 0.0005)
        assertEquals(1L, perception.getLong("faceLosses"))
        assertEquals(1L, perception.getLong("faceRecoveries"))

        val warp = performance.getJSONObject("warp")
        assertEquals(
            snapshot.performance.warp.geometryMedianMs,
            warp.getDouble("geometryMedianMs"),
            0.005,
        )
        assertEquals(
            snapshot.performance.warp.maskP95Ms,
            warp.getDouble("maskP95Ms"),
            0.005,
        )
    }

    @Test
    fun `escaping survives quotes, backslashes, newlines, tabs and control characters`() {
        val hostile = "quote\" back\\slash\nnew\ttabend"
        val json = "{\"v\":" + DeviceValidationReport.escape(hostile) + "}"
        assertEquals(hostile, JSONObject(json).getString("v"))
    }

    @Test
    fun `all numbers are finite and US-locale formatted`() {
        val json = reportJson()
        assertFalse("NaN leaked into report", json.contains("NaN"))
        assertFalse("Infinity leaked into report", json.contains("Infinity"))
        assertFalse(
            "comma decimal separator leaked",
            Regex("\\d,\\d\\d").containsMatchIn(json),
        )
        JSONObject(json)
    }

    @Test
    fun `save writes into the app-private validation directory`() {
        val json = reportJson()
        val file = DeviceValidationReport.save(context, json, 1_700_000_000_000L)

        assertNotNull(file)
        assertEquals("validation", file!!.parentFile!!.name)
        assertTrue(file.name.startsWith("report-"))
        assertEquals(json, file.readText())
        file.delete()
    }

    @Test
    fun `emulator markers are detected on the Robolectric test environment`() {
        val facts = DeviceFactsCollector(context).facts()
        assertTrue(
            "Robolectric environment should be flagged as a non-physical device",
            facts.likelyEmulator,
        )
    }
}
