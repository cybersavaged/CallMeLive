package com.callmelive.rendering

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.callmelive.camera.CameraFrame
import com.callmelive.camera.PixelFrame
import com.callmelive.compositor.FaceCompositor
import com.callmelive.compositor.FaceCompositorStage
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.perception.FaceFrame
import com.callmelive.perception.FaceLandmarks
import com.callmelive.perception.FacePerceiver
import com.callmelive.perception.PerceptionStatus
import com.callmelive.transformation.CanonicalFace
import com.callmelive.transformation.FaceMaskGenerator
import com.callmelive.transformation.FaceWarpEngine
import com.callmelive.transformation.FaceWarpStage
import com.callmelive.transformation.FaceWidthWarp
import com.callmelive.transformation.TestTopology
import com.callmelive.transformation.WarpController
import com.callmelive.transformation.WarpParametersProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Records every renderer interaction for lifecycle assertions. */
private class RecordingWarpRenderer : WarpRenderer {
    val submissions = mutableListOf<Submission>()
    val activeStates = mutableListOf<Boolean>()
    var released = false

    data class Submission(
        val width: Int,
        val height: Int,
        val hasMesh: Boolean,
        val meshApplied: Boolean,
        val mirrored: Boolean,
    )

    override fun submit(
        pixels: IntArray,
        frameWidth: Int,
        frameHeight: Int,
        rotationDegrees: Int,
        mirrored: Boolean,
        mesh: com.callmelive.transformation.MaskMesh?,
        meshApplied: Boolean,
    ) {
        if (released) return
        submissions.add(Submission(frameWidth, frameHeight, mesh != null, meshApplied, mirrored))
    }

    override fun setActive(active: Boolean) {
        if (released) return
        if (activeStates.isEmpty() || activeStates.last() != active) {
            activeStates.add(active)
        }
    }

    override fun release() {
        released = true
    }
}

/** Perceiver stub whose latest result the test controls directly. */
private class StubPerceiver : FacePerceiver {
    override val name: String = "perception"
    override var latestResult: FaceFrame? = null
    override fun onFrame(frame: CameraFrame) = Unit

    fun publish(frame: FaceFrame) {
        latestResult = frame
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WarpLifecycleTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val topology = TestTopology.topology
    private val frameWidth = 480
    private val frameHeight = 480

    private fun trackedFace(timestamp: Long = 100L) = FaceFrame(
        timestampNanos = timestamp,
        status = PerceptionStatus.ACTIVE,
        faceTracked = true,
        faceId = 7L,
        detection = null,
        landmarks = FaceLandmarks(
            CanonicalFace.xs.copyOf(),
            CanonicalFace.ys.copyOf(),
            FloatArray(CanonicalFace.COUNT),
            CanonicalFace.COUNT,
            1f,
        ),
        alignmentRect = null,
        confidence = 0.9f,
    )

    private fun lostFace(timestamp: Long = 101L) = FaceFrame(
        timestampNanos = timestamp,
        status = PerceptionStatus.ACTIVE,
        faceTracked = false,
        faceId = -1L,
        detection = null,
        landmarks = null,
        alignmentRect = null,
        confidence = 0f,
    )

    private fun cameraFrame(withPixels: Boolean = true, timestamp: Long = 42L): CameraFrame {
        val pixels = if (withPixels) {
            PixelFrame(testBitmap(), frameWidth, frameHeight)
        } else {
            null
        }
        return CameraFrame(
            timestampNanos = timestamp,
            rotationDegrees = 90,
            width = frameWidth,
            height = frameHeight,
            format = CameraFrame.FORMAT_YUV_420_888,
            pixels = pixels,
            lensFacing = 0,
        )
    }

    private fun testBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(frameWidth * frameHeight) { 0xFF808080.toInt() }
        bitmap.setPixels(pixels, 0, frameWidth, 0, 0, frameWidth, frameHeight)
        return bitmap
    }

    private fun buildStage(
        perceiver: StubPerceiver,
        controller: WarpController,
    ): FaceWarpStage {
        val monitor = PerformanceMonitor()
        return FaceWarpStage(
            perceiver = perceiver,
            engine = FaceWarpEngine(topology, listOf(FaceWidthWarp())),
            maskGenerator = FaceMaskGenerator(topology),
            parameters = WarpParametersProvider { controller.parameters() },
            monitor = monitor,
        )
    }

    @Test
    fun `disabled transformation produces no plan and keeps the renderer inactive`() {
        val perceiver = StubPerceiver()
        perceiver.publish(trackedFace())
        val controller = WarpController()
        val stage = buildStage(perceiver, controller)
        val renderer = RecordingWarpRenderer()
        val renderStage = renderStage(stage, renderer)
        val compositorStage = compositorStage(stage, controller)

        val frame = cameraFrame()
        stage.onFrame(frame)
        compositorStage.onFrame(frame)
        renderStage.onFrame(frame)

        assertNull(stage.latestPlan)
        assertEquals(listOf(false), renderer.activeStates)
        assertEquals(0, renderer.submissions.size)
    }

    @Test
    fun `enabled transformation with a tracked face submits a mesh`() {
        val perceiver = StubPerceiver()
        perceiver.publish(trackedFace())
        val controller = WarpController()
        controller.setEnabled(true)
        controller.setIntensity(0.5f)
        val stage = buildStage(perceiver, controller)
        val renderer = RecordingWarpRenderer()
        val compositorStage = compositorStage(stage, controller)
        val renderStage = renderStage(stage, renderer)

        val frame = cameraFrame()
        stage.onFrame(frame)
        compositorStage.onFrame(frame)
        renderStage.onFrame(frame)

        val plan = stage.latestPlan
        assertNotNull(plan)
        assertEquals(frameWidth, plan!!.frameWidth)
        assertTrue(plan.mirrored)
        assertEquals(1, renderer.submissions.size)
        val submission = renderer.submissions.single()
        assertTrue(submission.hasMesh)
        assertTrue(!submission.meshApplied)
        assertEquals(frameWidth, submission.width)
    }

    @Test
    fun `face loss returns to the original preview without submissions`() {
        val perceiver = StubPerceiver()
        val controller = WarpController()
        controller.setEnabled(true)
        controller.setIntensity(0.5f)
        val stage = buildStage(perceiver, controller)
        val renderer = RecordingWarpRenderer()
        val compositorStage = compositorStage(stage, controller)
        val renderStage = renderStage(stage, renderer)

        perceiver.publish(trackedFace())
        val tracked = cameraFrame(timestamp = 1L)
        stage.onFrame(tracked)
        compositorStage.onFrame(tracked)
        renderStage.onFrame(tracked)
        assertTrue(renderer.submissions.isNotEmpty())

        perceiver.publish(lostFace())
        val lost = cameraFrame(timestamp = 2L)
        stage.onFrame(lost)
        compositorStage.onFrame(lost)
        renderStage.onFrame(lost)

        assertNull(stage.latestPlan)
        assertEquals(false, renderer.activeStates.last())
        assertEquals(1, renderer.submissions.size)
    }

    @Test
    fun `invalid or missing pixels never reach the renderer`() {
        val perceiver = StubPerceiver()
        perceiver.publish(trackedFace())
        val controller = WarpController()
        controller.setEnabled(true)
        controller.setIntensity(0.5f)
        val stage = buildStage(perceiver, controller)
        val renderer = RecordingWarpRenderer()
        val compositorStage = compositorStage(stage, controller)
        val renderStage = renderStage(stage, renderer)

        val invalidPixels = PixelFrame(testBitmap(), frameWidth, frameHeight)
        invalidPixels.invalidate()
        val frame = CameraFrame(
            timestampNanos = 42L,
            rotationDegrees = 90,
            width = frameWidth,
            height = frameHeight,
            format = CameraFrame.FORMAT_YUV_420_888,
            pixels = invalidPixels,
            lensFacing = 0,
        )
        stage.onFrame(frame)
        compositorStage.onFrame(frame)
        renderStage.onFrame(frame)

        assertNull(stage.latestPlan)
        assertEquals(0, renderer.submissions.size)
    }

    @Test
    fun `cpu reference path submits a composited frame without a mesh`() {
        val perceiver = StubPerceiver()
        perceiver.publish(trackedFace())
        val controller = WarpController()
        controller.setEnabled(true)
        controller.setIntensity(0.5f)
        val stage = buildStage(perceiver, controller)
        val renderer = RecordingWarpRenderer()
        val compositorStage = FaceCompositorStage(
            warpStage = stage,
            compositor = FaceCompositor(),
            mode = FaceCompositorStage.Mode.CPU_REFERENCE,
            monitor = PerformanceMonitor(),
        )
        val renderStage = renderStage(stage, renderer, compositorStage)

        val frame = cameraFrame()
        stage.onFrame(frame)
        compositorStage.onFrame(frame)
        renderStage.onFrame(frame)

        val submission = renderer.submissions.single()
        assertTrue(submission.meshApplied)
        assertTrue(!submission.hasMesh)
    }

    @Test
    fun `cleared renderer slot stops submissions without breaking the pipeline`() {
        val perceiver = StubPerceiver()
        perceiver.publish(trackedFace())
        val controller = WarpController()
        controller.setEnabled(true)
        controller.setIntensity(0.5f)
        val stage = buildStage(perceiver, controller)
        val slot = WarpRendererSlot()
        val compositorStage = compositorStage(stage, controller)
        val renderStage = renderStage(stage, null, compositorStage, slot)

        val frame = cameraFrame()
        stage.onFrame(frame)
        compositorStage.onFrame(frame)
        renderStage.onFrame(frame)

        assertNotNull(stage.latestPlan)
        assertTrue(compositorStage.latestComposited == null)
    }

    @Test
    fun `released renderer ignores further activity and submissions`() {
        val renderer = RecordingWarpRenderer()
        renderer.release()
        renderer.setActive(true)
        renderer.submit(IntArray(16), 4, 4, 0, false, null, false)
        assertEquals(0, renderer.activeStates.size)
        assertEquals(0, renderer.submissions.size)
    }

    @Test
    fun `build 003 introduces no new permissions`() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS,
        )
        val permissions = info.requestedPermissions?.toList().orEmpty()
        assertTrue(
            "camera permission must remain declared",
            "android.permission.CAMERA" in permissions,
        )
        assertTrue(
            "internet access must remain undeclared",
            "android.permission.INTERNET" !in permissions,
        )
        val unexpected = permissions.filterNot {
            it == "android.permission.CAMERA" ||
                // Injected automatically by AGP for targetSdk 34+ dynamic
                // receivers; not a data-access permission.
                it == "com.callmelive.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        }
        assertEquals(emptyList<String>(), unexpected)
    }

    @Test
    fun `parameters changed mid-stream affect the next frame only`() {
        val perceiver = StubPerceiver()
        val controller = WarpController()
        controller.setEnabled(true)
        controller.setIntensity(0f)
        val stage = buildStage(perceiver, controller)
        perceiver.publish(trackedFace())

        stage.onFrame(cameraFrame(timestamp = 1L))
        assertNull(stage.latestPlan)

        controller.setIntensity(0.7f)
        stage.onFrame(cameraFrame(timestamp = 2L))
        assertNotNull(stage.latestPlan)

        controller.setEnabled(false)
        stage.onFrame(cameraFrame(timestamp = 3L))
        assertNull(stage.latestPlan)
    }

    private fun compositorStage(
        stage: FaceWarpStage,
        controller: WarpController,
    ): FaceCompositorStage = FaceCompositorStage(
        warpStage = stage,
        compositor = FaceCompositor(),
        mode = FaceCompositorStage.Mode.GPU,
        monitor = PerformanceMonitor(),
    )

    private fun renderStage(
        stage: FaceWarpStage,
        renderer: RecordingWarpRenderer?,
        compositorStage: FaceCompositorStage,
        slot: WarpRendererSlot = WarpRendererSlot(),
    ): WarpRenderStage {
        slot.renderer = renderer
        return WarpRenderStage(
            warpStage = stage,
            compositorStage = compositorStage,
            rendererSlot = slot,
            monitor = PerformanceMonitor(),
        )
    }

    private fun renderStage(
        stage: FaceWarpStage,
        renderer: RecordingWarpRenderer?,
    ): WarpRenderStage = renderStage(stage, renderer, compositorStage(stage, WarpController()))
}
