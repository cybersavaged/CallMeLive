package com.callmelive.rendering

import com.callmelive.camera.CameraFrame
import com.callmelive.compositor.FaceCompositorStage
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.performance.WarpStage
import com.callmelive.transformation.FaceWarpStage
import com.callmelive.transformation.WarpPlan

/**
 * Rendering pipeline stage: the bridge between the analyzer thread and the
 * [WarpRenderer].
 *
 * Frame-ownership rules honored here:
 *  - [CameraFrame.pixels] are read ONLY inside this synchronous dispatch and
 *    copied into the renderer's pooled buffers; nothing is retained.
 *  - The [WarpPlan] from the transformation stage is also dispatch-scoped;
 *    it is passed to the renderer by reference for the duration of the draw
 *    submission only, and the renderer consumes it before the next dispatch
 *    (triple-buffered drop-on-full submission).
 *
 * When no warp plan exists (transformation disabled, intensity 0, or no
 * face) the renderer is deactivated, which returns the UI to the original
 * camera preview without any per-frame work.
 */
class WarpRenderStage(
    private val warpStage: FaceWarpStage,
    private val compositorStage: FaceCompositorStage,
    private val rendererSlot: WarpRendererSlot,
    private val monitor: PerformanceMonitor,
    override val name: String = "rendering",
) : FrameRenderer {

    override fun onFrame(frame: CameraFrame) {
        val renderer = rendererSlot.renderer ?: return
        val pixels = frame.pixels
        if (pixels == null || !pixels.isUsable()) return
        val plan: WarpPlan? = warpStage.latestPlan
        renderer.setActive(plan != null)
        if (plan == null) return

        val copyStart = monitor.clockNanos()
        val composited = compositorStage.latestComposited
        if (composited != null) {
            renderer.submit(
                pixels = composited.pixels,
                frameWidth = composited.width,
                frameHeight = composited.height,
                rotationDegrees = plan.rotationDegrees,
                mirrored = plan.mirrored,
                mesh = null,
                meshApplied = true,
            )
        } else {
            val width = pixels.width
            val height = pixels.height
            if (copyBuffer.size != width * height) {
                copyBuffer = IntArray(width * height)
            }
            pixels.bitmap.getPixels(copyBuffer, 0, width, 0, 0, width, height)
            renderer.submit(
                pixels = copyBuffer,
                frameWidth = width,
                frameHeight = height,
                rotationDegrees = plan.rotationDegrees,
                mirrored = plan.mirrored,
                mesh = plan.mesh,
                meshApplied = false,
            )
        }
        monitor.onWarpStage(WarpStage.COPY, monitor.clockNanos() - copyStart)
    }

    private var copyBuffer = IntArray(0)
}
