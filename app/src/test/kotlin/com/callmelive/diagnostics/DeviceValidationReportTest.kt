package com.callmelive.diagnostics

import android.app.ActivityManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.callmelive.BuildConfig
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.performance.WarpStage
import com.callmelive.runtime.AccelerationMode
import com.callmelive.runtime.ModelRuntimeFact
import com.callmelive.runtime.ModelRuntimeFacts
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
        monitor.onWarpStage(WarpStage.MESH_COPY, 180_000L)
        monitor.onGateSkipLevel(1)
        monitor.onPerceptionStatus("active")
        monitor.onPerceptionConfidence(0.92f)
        monitor.onFaceLost()
        monitor.onFaceRecovered()
        return monitor
    }

    /** Stand-in model evidence as a real perceiver would report it. */
    private fun modelFacts() = ModelRuntimeFacts(
        requestedAcceleration = AccelerationMode.NNAPI,
        models = listOf(
            ModelRuntimeFact(
                name = "face_detection_short_range",
                assetPath = "models/face_detection_short_range.tflite",
                sha256 = "3bc182eb9f33925d9e58b5c8d59308a760f4adea8f282370e428c51212c26633",
                contractVerified = true,
                effectiveAcceleration = AccelerationMode.CPU,
            ),
            ModelRuntimeFact(
                name = "face_landmark",
                assetPath = "models/face_landmark.tflite",
                sha256 = "bf9da5a4b78c47d3a92112269a36cb93332d9622f3f1de1eec1b77309284d02f",
                contractVerified = true,
                effectiveAcceleration = AccelerationMode.NNAPI,
            ),
        ),
    )

    private fun reportJson(): String {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(activityManager).setMemoryInfo(
            ActivityManager.MemoryInfo().apply {
                totalMem = 6L * 1024L * 1024L * 1024L
                availMem = 2L * 1024L * 1024L * 1024L
            },
        )
        val collector = DiagnosticsCollector(context, exercisedMonitor(), modelFactsProvider = { modelFacts() })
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

        // BUILD 004 qualification metadata.
        assertTrue(device.getDouble("refreshRateHz") >= 0.0)
        assertTrue(device.getString("glEsVersion").isNotEmpty())
        assertEquals(6144L, device.getLong("totalRamMb"))
        assertEquals(BuildConfig.VERSION_NAME, device.getString("appVersion"))
        assertEquals(BuildConfig.GIT_COMMIT, device.getString("gitCommit"))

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

        // BUILD 004: full-pipeline percentiles and thermal status.
        assertEquals(
            snapshot.performance.pipelineMedianMs,
            performance.getDouble("pipelineMedianMs"),
            0.005,
        )
        assertEquals(
            snapshot.performance.pipelineP95Ms,
            performance.getDouble("pipelineP95Ms"),
            0.005,
        )
        assertEquals(snapshot.performance.thermalStatus, performance.getInt("thermalStatus"))
        assertEquals("unknown", performance.getString("thermalStatusName"))

        // BUILD 004: session, sample count, gate backpressure, mesh-copy timing.
        assertEquals(
            snapshot.performance.pipelineSampleCount,
            performance.getInt("pipelineSampleCount"),
        )
        assertEquals(
            snapshot.performance.sessionSeconds,
            performance.getDouble("sessionSeconds"),
            0.005,
        )
        assertEquals(1, performance.getInt("gateSkipLevel"))
        assertEquals(
            snapshot.performance.warp.meshCopyMedianMs,
            performance.getJSONObject("warp").getDouble("meshCopyMedianMs"),
            0.005,
        )
    }

    @Test
    fun `model block carries verified runtime facts`() {
        val model = JSONObject(reportJson()).getJSONObject("model")

        assertTrue(model.getBoolean("available"))
        assertEquals("NNAPI", model.getString("requestedAcceleration"))

        val models = model.getJSONArray("models")
        assertEquals(2, models.length())

        val detection = models.getJSONObject(0)
        assertEquals("face_detection_short_range", detection.getString("name"))
        assertEquals(
            "3bc182eb9f33925d9e58b5c8d59308a760f4adea8f282370e428c51212c26633",
            detection.getString("sha256"),
        )
        assertTrue(detection.getBoolean("contractVerified"))
        assertEquals("CPU", detection.getString("effectiveAcceleration"))

        val mesh = models.getJSONObject(1)
        assertEquals("face_landmark", mesh.getString("name"))
        assertTrue(mesh.getBoolean("contractVerified"))
        assertEquals("NNAPI", mesh.getString("effectiveAcceleration"))
    }

    @Test
    fun `model block reports unavailable when the runtime never initialized`() {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(activityManager).setMemoryInfo(ActivityManager.MemoryInfo())
        val collector = DiagnosticsCollector(context, exercisedMonitor())
        val model = JSONObject(collector.validationReportJson(1_700_000_000_000L)).getJSONObject("model")

        assertFalse(model.getBoolean("available"))
        assertEquals(0, model.getJSONArray("models").length())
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
