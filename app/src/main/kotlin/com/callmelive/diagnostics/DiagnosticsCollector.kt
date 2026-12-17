package com.callmelive.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.performance.PerformanceSnapshot
import com.callmelive.performance.ThermalPolicy
import com.callmelive.runtime.ModelRuntimeFacts
import java.util.Locale

data class MemoryInfo(
    val totalMb: Long,
    val availableMb: Long,
    val lowMemory: Boolean,
)

data class DiagnosticsSnapshot(
    val deviceModel: String,
    val androidVersion: String,
    val memory: MemoryInfo,
    val performance: PerformanceSnapshot,
) {
    fun format(): String = buildString {
        append("Device    : ").appendLine(deviceModel)
        append("OS        : ").appendLine(androidVersion)
        append("Memory MB : ").append(memory.availableMb).append(" free / ").append(memory.totalMb).appendLine(" total")
        append("Camera FPS: ").appendLine(String.format(Locale.US, "%.1f", performance.cameraFps))
        append("Frames    : ").append(performance.framesDelivered)
            .append(" delivered, ").append(performance.framesDropped).appendLine(" dropped")
        append("Proc ms   : avg ").append(String.format(Locale.US, "%.1f", performance.averageProcessingMs))
            .append(", max ").appendLine(String.format(Locale.US, "%.1f", performance.maxProcessingMs))
        append("Init ms   : ").appendLine(if (performance.cameraInitMs >= 0) performance.cameraInitMs.toString() else "n/a")
        val p = performance.perception
        append("Perceive  : ").appendLine(p.status)
        append("Detec ms  : med ").append(String.format(Locale.US, "%.1f", p.detectionMedianMs))
            .append(", p95 ").appendLine(String.format(Locale.US, "%.1f", p.detectionP95Ms))
        append("Mesh ms   : med ").append(String.format(Locale.US, "%.1f", p.landmarkMedianMs))
            .append(", p95 ").appendLine(String.format(Locale.US, "%.1f", p.landmarkP95Ms))
        append("Total ms  : med ").append(String.format(Locale.US, "%.1f", p.perceptionTotalMedianMs))
            .append(", p95 ").appendLine(String.format(Locale.US, "%.1f", p.perceptionTotalP95Ms))
        append("Face      : ").append(String.format(Locale.US, "%.2f", p.confidence))
            .append(" conf, ").append(p.faceLosses).append(" losses, ")
            .append(p.faceRecoveries).appendLine(" recoveries")
        val w = performance.warp
        append("Warp ms   : geom ").append(String.format(Locale.US, "%.1f", w.geometryMedianMs))
            .append(", mask ").append(String.format(Locale.US, "%.1f", w.maskMedianMs))
            .append(", comp ").append(String.format(Locale.US, "%.1f", w.compositeMedianMs))
            .append(", copy ").appendLine(String.format(Locale.US, "%.1f", w.copyMedianMs))
        append("Pipe ms   : med ").append(String.format(Locale.US, "%.1f", performance.pipelineMedianMs))
            .append(", p95 ").append(String.format(Locale.US, "%.1f", performance.pipelineP95Ms))
            .append(" (").append(performance.pipelineSampleCount).appendLine(" samples)")
        append("MeshCopy  : med ").append(String.format(Locale.US, "%.1f", w.meshCopyMedianMs))
            .append(", p95 ").appendLine(String.format(Locale.US, "%.1f", w.meshCopyP95Ms))
        append("Session   : ").append(String.format(Locale.US, "%.0f", performance.sessionSeconds))
            .append("s, gate ").append(performance.gateSkipLevel)
            .append(", thermal ").append(ThermalPolicy.statusName(performance.thermalStatus)).appendLine()
    }
}

class DiagnosticsCollector(
    context: Context,
    private val performanceMonitor: PerformanceMonitor,
    private val modelFactsProvider: (() -> ModelRuntimeFacts?)? = null,
) {
    private val appContext = context.applicationContext

    fun deviceModel(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    fun androidVersion(): String =
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    fun memoryInfo(): MemoryInfo {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        return MemoryInfo(
            totalMb = memInfo.totalMem / BYTES_PER_MB,
            availableMb = memInfo.availMem / BYTES_PER_MB,
            lowMemory = memInfo.lowMemory,
        )
    }

    fun snapshot(): DiagnosticsSnapshot = DiagnosticsSnapshot(
        deviceModel = deviceModel(),
        androidVersion = androidVersion(),
        memory = memoryInfo(),
        performance = performanceMonitor.snapshot(),
    )

    /**
     * Captures a complete device-validation report (BUILD 003.1/004): static
     * device facts, the current performance snapshot (now including full
     * pipeline percentiles and thermal status), and the verified perception
     * model/acceleration evidence block, as JSON for the physical test matrix
     * (docs/DEVICE_VALIDATION_REPORT.md).
     */
    fun validationReportJson(nowUtcMillis: Long): String = DeviceValidationReport.capture(
        facts = DeviceFactsCollector(appContext).facts(),
        snapshot = snapshot(),
        nowUtcMillis = nowUtcMillis,
        modelFacts = modelFactsProvider?.invoke(),
    )

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L
    }
}
