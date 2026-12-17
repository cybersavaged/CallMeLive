package com.callmelive

import android.app.Application
import com.callmelive.camera.CameraFrame
import com.callmelive.compositor.FaceCompositor
import com.callmelive.compositor.FaceCompositorStage
import com.callmelive.compositor.FrameCompositor
import com.callmelive.compositor.PassThroughCompositor
import com.callmelive.diagnostics.DiagnosticsCollector
import com.callmelive.perception.FacePerceiver
import com.callmelive.perception.NoopFacePerceiver
import com.callmelive.perception.OnDeviceFacePerceiver
import com.callmelive.perception.PerceptionStatus
import com.callmelive.pipeline.FramePipeline
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.rendering.FrameRenderer
import com.callmelive.rendering.WarpRenderStage
import com.callmelive.rendering.WarpRendererSlot
import com.callmelive.transformation.DisabledFaceTransformer
import com.callmelive.transformation.FaceMaskGenerator
import com.callmelive.transformation.FaceTransformer
import com.callmelive.transformation.FaceWarpEngine
import com.callmelive.transformation.FaceWarpStage
import com.callmelive.transformation.FaceWidthWarp
import com.callmelive.transformation.NoopWarpPlanSource
import com.callmelive.transformation.WarpParametersProvider
import com.callmelive.transformation.WarpPlanSource
import com.callmelive.transformation.WarpController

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

    /**
     * UI-facing transformation controls (BUILD 003). Immutable parameter
     * snapshots make the UI -> pipeline exchange lock-free.
     */
    val warpController: WarpController by lazy { WarpController() }

    private val warpParametersProvider = WarpParametersProvider { warpController.parameters() }

    /**
     * On-device face transformation (BUILD 003). Degrades to the inert stub
     * when the mesh topology asset cannot be loaded; never fakes output.
     */
    val warpPlanSource: WarpPlanSource by lazy {
        val topology = try {
            com.callmelive.transformation.FaceMeshTopology.fromAssets(assets)
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "Face mesh topology unavailable: ${t.message}")
            null
        }
        if (topology == null) {
            NoopWarpPlanSource
        } else {
            FaceWarpStage(
                perceiver = facePerceiver,
                engine = FaceWarpEngine(topology, listOf(FaceWidthWarp())),
                maskGenerator = FaceMaskGenerator(topology),
                parameters = warpParametersProvider,
                monitor = performanceMonitor,
            )
        }
    }

    val warpRendererSlot = WarpRendererSlot()

    val framePipeline: FramePipeline by lazy {
        val planSource = warpPlanSource
        val transformer: FaceTransformer = planSource as? FaceTransformer
            ?: DisabledFaceTransformer()
        val compositor: FrameCompositor = if (planSource is FaceWarpStage) {
            FaceCompositorStage(
                warpStage = planSource,
                compositor = FaceCompositor(),
                mode = FaceCompositorStage.Mode.GPU,
                monitor = performanceMonitor,
            )
        } else {
            PassThroughCompositor()
        }
        val renderer: FrameRenderer = if (planSource is FaceWarpStage) {
            WarpRenderStage(
                warpStage = planSource,
                compositorStage = compositor as FaceCompositorStage,
                rendererSlot = warpRendererSlot,
                monitor = performanceMonitor,
            )
        } else {
            IdleFrameRenderer()
        }
        FramePipeline(
            stages = listOf(
                facePerceiver,
                transformer,
                compositor,
                renderer,
            ),
            monitor = performanceMonitor,
        )
    }

    val diagnosticsCollector: DiagnosticsCollector by lazy {
        DiagnosticsCollector(this, performanceMonitor, modelFactsProvider = {
            (facePerceiver as? OnDeviceFacePerceiver)?.modelFacts
        })
    }

    companion object {
        private const val TAG = "CallMeLiveApp"
    }
}

/** Rendering stage used when transformation is unavailable. */
private class IdleFrameRenderer(
    override val name: String = "rendering",
) : FrameRenderer {
    override fun onFrame(frame: CameraFrame) = Unit
}
