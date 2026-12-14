package com.callmelive

import android.app.Application
import com.callmelive.compositor.PassThroughCompositor
import com.callmelive.diagnostics.DiagnosticsCollector
import com.callmelive.perception.NoopFacePerceiver
import com.callmelive.pipeline.FramePipeline
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.transformation.DisabledFaceTransformer

class CallMeLiveApplication : Application() {

    val performanceMonitor: PerformanceMonitor by lazy { PerformanceMonitor() }

    val framePipeline: FramePipeline by lazy {
        FramePipeline(
            stages = listOf(
                NoopFacePerceiver(),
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
