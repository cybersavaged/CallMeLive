package com.callmelive

import android.app.Application
import com.callmelive.compositor.PassThroughCompositor
import com.callmelive.diagnostics.DiagnosticsCollector
import com.callmelive.perception.FacePerceiver
import com.callmelive.perception.NoopFacePerceiver
import com.callmelive.perception.OnDeviceFacePerceiver
import com.callmelive.perception.PerceptionStatus
import com.callmelive.pipeline.FramePipeline
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.transformation.DisabledFaceTransformer

class CallMeLiveApplication : Application() {

    val performanceMonitor: PerformanceMonitor by lazy { PerformanceMonitor() }

    /**
     * On-device face perception (BUILD 002). Falls back to the inert no-op
     * perceiver if model assets or the inference runtime cannot initialize;
     * this is reported through diagnostics and never faked as active.
     */
    val facePerceiver: FacePerceiver by lazy {
        val perceiver: FacePerceiver = try {
            OnDeviceFacePerceiver(this, performanceMonitor)
        } catch (t: Throwable) {
            NoopFacePerceiver()
        }
        val status = if (perceiver is OnDeviceFacePerceiver && perceiver.status == PerceptionStatus.ACTIVE) {
            "active"
        } else {
            "unavailable"
        }
        performanceMonitor.onPerceptionStatus(status)
        perceiver
    }

    val framePipeline: FramePipeline by lazy {
        FramePipeline(
            stages = listOf(
                facePerceiver,
                DisabledFaceTransformer(),
                PassThroughCompositor(),
            ),
            monitor = performanceMonitor,
        )
    }

    val diagnosticsCollector: DiagnosticsCollector by lazy {
        DiagnosticsCollector(this, performanceMonitor)
    }
}
