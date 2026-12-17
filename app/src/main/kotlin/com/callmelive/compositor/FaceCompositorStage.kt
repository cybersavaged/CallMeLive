package com.callmelive.compositor

import com.callmelive.camera.CameraFrame
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.performance.WarpStage
import com.callmelive.transformation.FaceWarpStage

/**
 * Compositing pipeline stage.
 *
 * In [Mode.GPU] (production default) the compositor is a pass-through: the
 * GPU warp renderer composites the mesh over the frame texture in shaders.
 *
 * In [Mode.CPU_REFERENCE] the stage rasterizes the warped mesh over the
 * frame with the deterministic [FaceCompositor] and publishes the composited
 * pixel array, which the renderer then presents as-is. This path shares the
 * exact same mesh/mask data as the GPU path and exists as the tested
 * correctness reference and software fallback.
 *
 * The published output is valid only during the current dispatch (the
 * buffers are reused); it is consumed by the rendering stage on the same
 * analyzer thread.
 */
class FaceCompositorStage(
    private val warpStage: FaceWarpStage,
    private val compositor: FaceCompositor,
    private val mode: Mode = Mode.GPU,
    private val monitor: PerformanceMonitor,
    override val name: String = "compositing",
) : FrameCompositor {

    enum class Mode { GPU, CPU_REFERENCE }

    @Volatile
    var latestComposited: CompositedPixels? = null
        private set

    class CompositedPixels internal constructor(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
    )

    private var output = IntArray(0)
    private var source = IntArray(0)

    override fun onFrame(frame: CameraFrame) {
        latestComposited = null
        if (mode != Mode.CPU_REFERENCE) return
        val plan = warpStage.latestPlan ?: return
        val pixels = frame.pixels
        if (pixels == null || !pixels.isUsable()) return
        val width = pixels.width
        val height = pixels.height
        if (output.size != width * height) {
            output = IntArray(width * height)
        }
        if (source.size != width * height) {
            source = IntArray(width * height)
        }
        pixels.bitmap.getPixels(source, 0, width, 0, 0, width, height)
        val start = monitor.clockNanos()
        compositor.composite(source, width, height, plan.mesh, output)
        monitor.onWarpStage(WarpStage.COMPOSITE, monitor.clockNanos() - start)
        latestComposited = CompositedPixels(output, width, height)
    }
}
