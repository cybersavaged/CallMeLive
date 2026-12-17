package com.callmelive.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import com.callmelive.BuildConfig
import com.callmelive.performance.ThermalPolicy
import com.callmelive.runtime.ModelRuntimeFacts
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Static device facts recorded once per validation report. Everything in here
 * is required by the device compatibility matrix (docs/DEVICE_COMPATIBILITY_MATRIX.md):
 * model, Android version, chipset/GPU identifiers, supported ABIs and the real
 * display geometry of the test device.
 */
data class DeviceFacts(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val hardware: String,
    val socModel: String,
    val abis: List<String>,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val densityDpi: Int,
    val likelyEmulator: Boolean,
    /** Primary display refresh rate in Hz (0 when unavailable). */
    val refreshRateHz: Float,
    /** GLES version reported by the device configuration, e.g. "3.2" ("unknown" fallback). */
    val glEsVersion: String,
    /** Total device RAM in MB (memory the report's memory block also reports per session). */
    val totalRamMb: Long,
    val appVersion: String,
    /** Short commit SHA the installed app was built from ("unknown" outside a git checkout). */
    val gitCommit: String,
)

/**
 * Reads [DeviceFacts] from the test device. Kept separate from
 * [DiagnosticsCollector] so the facts are recorded even when the pipeline has
 * never processed a frame (install/first-launch scenarios).
 */
class DeviceFactsCollector(context: Context) {
    private val appContext = context.applicationContext

    fun facts(): DeviceFacts = DeviceFacts(
        manufacturer = Build.MANUFACTURER,
        model = Build.MODEL,
        androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        sdkInt = Build.VERSION.SDK_INT,
        hardware = Build.HARDWARE,
        socModel = socModel(),
        abis = Build.SUPPORTED_ABIS.toList(),
        displayWidthPx = appContext.resources.displayMetrics.widthPixels,
        displayHeightPx = appContext.resources.displayMetrics.heightPixels,
        densityDpi = appContext.resources.displayMetrics.densityDpi,
        likelyEmulator = isLikelyEmulator(),
        refreshRateHz = refreshRate(),
        glEsVersion = glEsVersion(),
        totalRamMb = totalRamMb(),
        appVersion = BuildConfig.VERSION_NAME,
        gitCommit = BuildConfig.GIT_COMMIT,
    )

    private fun refreshRate(): Float {
        val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display: Display? = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        return display?.refreshRate ?: 0f
    }

    private fun glEsVersion(): String = try {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        activityManager.deviceConfigurationInfo.glEsVersion
    } catch (_: Exception) {
        UNKNOWN_GLES
    }

    private fun totalRamMb(): Long = try {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        memInfo.totalMem / BYTES_PER_MB
    } catch (_: Exception) {
        -1L
    }

    private fun socModel(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL
        } else {
            UNKNOWN_SOC
        }

    private fun isLikelyEmulator(): Boolean {
        val fingerprint = Build.FINGERPRINT.lowercase(Locale.US)
        val model = Build.MODEL.lowercase(Locale.US)
        val hardware = Build.HARDWARE.lowercase(Locale.US)
        val markers = listOf("generic", "emulator", "sdk_gphone", "robolectric", "vbox", "goldfish", "ranchu")
        return markers.any { marker -> fingerprint.contains(marker) || model.contains(marker) || hardware.contains(marker) }
    }

    companion object {
        const val UNKNOWN_SOC = "unknown"
        const val UNKNOWN_GLES = "unknown"
        private const val BYTES_PER_MB = 1024L * 1024L
    }
}

/**
 * Renders a validation session snapshot as JSON, the machine-readable evidence
 * format for the physical-device matrix (docs/DEVICE_VALIDATION_REPORT.md).
 *
 * The writer is hand-rolled and deterministic: no JSON dependency is added, key
 * order is fixed, doubles are US-locale formatted and never NaN/Infinity
 * (in-app latencies are always finite), and every value is escaped. Reports
 * contain performance counters and device identifiers only — never camera
 * frames, landmarks or coordinates (see docs/PRIVACY_AND_SAFETY.md).
 */
object DeviceValidationReport {

    fun toJson(
        facts: DeviceFacts,
        snapshot: DiagnosticsSnapshot,
        capturedAtUtc: String,
        modelFacts: ModelRuntimeFacts? = null,
    ): String = buildString {
        append("{\n")
        append("  \"schema\": ").append(quote(SCHEMA)).append(",\n")
        append("  \"capturedAtUtc\": ").append(quote(capturedAtUtc)).append(",\n")
        append("  \"device\": {\n")
        append("    \"manufacturer\": ").append(quote(facts.manufacturer)).append(",\n")
        append("    \"model\": ").append(quote(facts.model)).append(",\n")
        append("    \"androidVersion\": ").append(quote(facts.androidVersion)).append(",\n")
        append("    \"sdkInt\": ").append(facts.sdkInt).append(",\n")
        append("    \"hardware\": ").append(quote(facts.hardware)).append(",\n")
        append("    \"socModel\": ").append(quote(facts.socModel)).append(",\n")
        append("    \"abis\": [").append(facts.abis.joinToString(", ") { quote(it) }).append("],\n")
        append("    \"displayWidthPx\": ").append(facts.displayWidthPx).append(",\n")
        append("    \"displayHeightPx\": ").append(facts.displayHeightPx).append(",\n")
        append("    \"densityDpi\": ").append(facts.densityDpi).append(",\n")
        append("    \"likelyEmulator\": ").append(facts.likelyEmulator).append(",\n")
        append("    \"refreshRateHz\": ").append(number3(facts.refreshRateHz)).append(",\n")
        append("    \"glEsVersion\": ").append(quote(facts.glEsVersion)).append(",\n")
        append("    \"totalRamMb\": ").append(facts.totalRamMb).append(",\n")
        append("    \"appVersion\": ").append(quote(facts.appVersion)).append(",\n")
        append("    \"gitCommit\": ").append(quote(facts.gitCommit)).append("\n")
        append("  },\n")
        append("  \"model\": ").append(modelBlock(modelFacts)).append(",\n")
        append("  \"memory\": {\n")
        append("    \"totalMb\": ").append(snapshot.memory.totalMb).append(",\n")
        append("    \"availableMb\": ").append(snapshot.memory.availableMb).append(",\n")
        append("    \"lowMemory\": ").append(snapshot.memory.lowMemory).append("\n")
        append("  },\n")
        append("  \"performance\": {\n")
        val p = snapshot.performance
        append("    \"cameraFps\": ").append(number(p.cameraFps)).append(",\n")
        append("    \"framesDelivered\": ").append(p.framesDelivered).append(",\n")
        append("    \"framesDropped\": ").append(p.framesDropped).append(",\n")
        append("    \"averageProcessingMs\": ").append(number(p.averageProcessingMs)).append(",\n")
        append("    \"maxProcessingMs\": ").append(number(p.maxProcessingMs)).append(",\n")
        append("    \"cameraInitMs\": ").append(p.cameraInitMs).append(",\n")
        append("    \"pipelineMedianMs\": ").append(number(p.pipelineMedianMs)).append(",\n")
        append("    \"pipelineP95Ms\": ").append(number(p.pipelineP95Ms)).append(",\n")
        append("    \"pipelineSampleCount\": ").append(p.pipelineSampleCount).append(",\n")
        append("    \"sessionSeconds\": ").append(number(p.sessionSeconds)).append(",\n")
        append("    \"gateSkipLevel\": ").append(p.gateSkipLevel).append(",\n")
        append("    \"thermalStatus\": ").append(p.thermalStatus).append(",\n")
        append("    \"thermalStatusName\": ")
            .append(quote(ThermalPolicy.statusName(p.thermalStatus))).append(",\n")
        append("    \"perception\": {\n")
        val perception = p.perception
        append("      \"status\": ").append(quote(perception.status)).append(",\n")
        append("      \"detectionMedianMs\": ").append(number(perception.detectionMedianMs)).append(",\n")
        append("      \"detectionP95Ms\": ").append(number(perception.detectionP95Ms)).append(",\n")
        append("      \"landmarkMedianMs\": ").append(number(perception.landmarkMedianMs)).append(",\n")
        append("      \"landmarkP95Ms\": ").append(number(perception.landmarkP95Ms)).append(",\n")
        append("      \"trackingMedianMs\": ").append(number(perception.trackingMedianMs)).append(",\n")
        append("      \"trackingP95Ms\": ").append(number(perception.trackingP95Ms)).append(",\n")
        append("      \"totalMedianMs\": ").append(number(perception.perceptionTotalMedianMs)).append(",\n")
        append("      \"totalP95Ms\": ").append(number(perception.perceptionTotalP95Ms)).append(",\n")
        append("      \"confidence\": ").append(number3(perception.confidence)).append(",\n")
        append("      \"faceLosses\": ").append(perception.faceLosses).append(",\n")
        append("      \"faceRecoveries\": ").append(perception.faceRecoveries).append("\n")
        append("    },\n")
        append("    \"warp\": {\n")
        val w = p.warp
        append("      \"geometryMedianMs\": ").append(number(w.geometryMedianMs)).append(",\n")
        append("      \"geometryP95Ms\": ").append(number(w.geometryP95Ms)).append(",\n")
        append("      \"maskMedianMs\": ").append(number(w.maskMedianMs)).append(",\n")
        append("      \"maskP95Ms\": ").append(number(w.maskP95Ms)).append(",\n")
        append("      \"compositeMedianMs\": ").append(number(w.compositeMedianMs)).append(",\n")
        append("      \"compositeP95Ms\": ").append(number(w.compositeP95Ms)).append(",\n")
        append("      \"copyMedianMs\": ").append(number(w.copyMedianMs)).append(",\n")
        append("      \"copyP95Ms\": ").append(number(w.copyP95Ms)).append(",\n")
        append("      \"meshCopyMedianMs\": ").append(number(w.meshCopyMedianMs)).append(",\n")
        append("      \"meshCopyP95Ms\": ").append(number(w.meshCopyP95Ms)).append("\n")
        append("    }\n")
        append("  }\n")
        append("}\n")
    }

    /**
     * Captures the current session as a complete report: device facts plus the
     * live performance snapshot, timestamped in UTC.
     */
    fun capture(
        facts: DeviceFacts,
        snapshot: DiagnosticsSnapshot,
        nowUtcMillis: Long,
        modelFacts: ModelRuntimeFacts? = null,
    ): String = toJson(facts, snapshot, utcTimestamp(nowUtcMillis), modelFacts)

    /**
     * The Build 004 evidence block: which vendored models passed their binary
     * contract on this device and which acceleration the interpreters are
     * actually using after fallback. `available: false` when the perception
     * runtime never initialized (nothing honest to report beyond that).
     */
    private fun modelBlock(modelFacts: ModelRuntimeFacts?): String = buildString {
        append("{\n")
        if (modelFacts == null) {
            append("    \"available\": false,\n")
            append("    \"models\": []\n")
            append("  }")
            return@buildString
        }
        append("    \"available\": true,\n")
        append("    \"requestedAcceleration\": ")
            .append(quote(modelFacts.requestedAcceleration.name)).append(",\n")
        append("    \"models\": [\n")
        modelFacts.models.forEachIndexed { index, model ->
            append("      {\n")
            append("        \"name\": ").append(quote(model.name)).append(",\n")
            append("        \"assetPath\": ").append(quote(model.assetPath)).append(",\n")
            append("        \"sha256\": ").append(quote(model.sha256)).append(",\n")
            append("        \"contractVerified\": ").append(model.contractVerified).append(",\n")
            append("        \"effectiveAcceleration\": ")
                .append(quote(model.effectiveAcceleration.name)).append("\n")
            append("      }")
            if (index != modelFacts.models.lastIndex) append(",")
            append("\n")
        }
        append("    ]\n")
        append("  }")
    }

    /** Escapes a string for inclusion as a JSON string value. */
    fun escape(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> {
                    if (ch < ' ') {
                        append("\\u")
                        append(String.format(Locale.US, "%04x", ch.code))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }

    fun utcTimestamp(epochMillis: Long): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(epochMillis))
    }

    /**
     * Writes a report to the app-private external files directory
     * (`Android/data/<pkg>/files/validation/`), retrievable with
     * `adb pull`. No storage permission is required (app-specific directory).
     */
    fun save(context: Context, json: String, epochMillis: Long): File? {
        val dir = context.getExternalFilesDir(DIR_NAME) ?: return null
        val file = File(dir, "report-${fileTimestamp(epochMillis)}.json")
        return try {
            file.writeText(json, Charsets.UTF_8)
            file
        } catch (_: Exception) {
            null
        }
    }

    private fun number(value: Double): String {
        val finite = if (value.isNaN() || value.isInfinite()) 0.0 else value
        return String.format(Locale.US, "%.2f", finite)
    }

    private fun number3(value: Float): String {
        val finite = if (value.isNaN() || value.isInfinite()) 0f else value
        return String.format(Locale.US, "%.3f", finite)
    }

    private fun quote(value: String): String = escape(value)

    private fun fileTimestamp(epochMillis: Long): String {
        val format = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(epochMillis))
    }

    const val SCHEMA = "callmelive-device-report/2"
    private const val DIR_NAME = "validation"
}
