package com.callmelive.perception

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.callmelive.runtime.AccelerationMode
import com.callmelive.runtime.LiteRtModelRunner
import com.callmelive.runtime.ModelContract

/**
 * BlazeFace short-range face detector over LiteRT.
 *
 * Input : 1x128x128x3 float, letterboxed frame scaled to fit, range [-1, 1]
 *         (background padding maps to 0.0), frame uprighted by rotationDegrees.
 * Output: regressors [1,896,16] and classificators [1,896,1] (raw logits).
 *         Tensor roles are identified by shape, not index, for robustness.
 *
 * All returned coordinates are normalized to the upright frame (0..1). The
 * detector is stateless between frames; temporal stability is the tracker's
 * responsibility.
 */
class BlazeFaceDetector private constructor(
    private val runner: LiteRtModelRunner,
    private val anchors: List<SsdAnchors.Anchor>,
) : AutoCloseable {

    /** Acceleration genuinely in use after creation-time fallback (ADR 0016). */
    val effectiveAcceleration: AccelerationMode
        get() = runner.effectiveMode

    /** Provenance digest of the vendored model this instance was created from. */
    val modelSha256: String = MODEL_SHA256

    /**
     * True by construction: [create] refuses to return an instance whose model
     * binary or tensor contract failed [ModelContract.violation].
     */
    val contractVerified: Boolean = true

    private val boxTensorIndex = boxTensorIndex(runner)
    private val scoreTensorIndex = if (boxTensorIndex == 0) 1 else 0
    private val inputBuffer = runner.allocateFloatBuffer(SsdAnchors.INPUT_SIZE * SsdAnchors.INPUT_SIZE * 3)
    private val boxOutput = Array(1) { Array(SsdAnchors.NUM_BOXES) { FloatArray(DetectionDecoder.NUM_COORDS) } }
    private val scoreInnerSize = runner.outputShape(scoreTensorIndex).last()
    private val scoreOutput = Array(1) { Array(SsdAnchors.NUM_BOXES) { FloatArray(scoreInnerSize) } }
    private val inputBitmap = Bitmap.createBitmap(
        SsdAnchors.INPUT_SIZE,
        SsdAnchors.INPUT_SIZE,
        Bitmap.Config.ARGB_8888,
    )
    private val canvas = Canvas(inputBitmap)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val drawMatrix = Matrix()
    private val scratchRect = RectF()

    /**
     * Runs detection on the frame pixels. [rotationDegrees] is the CameraX
     * rotation needed to display the frame upright; results are expressed in
     * that upright frame space (normalized).
     */
    fun detect(frame: Bitmap, rotationDegrees: Int): List<DetectedFace> {
        prepareInput(frame, rotationDegrees)
        fillInputTensor()
        runner.run(
            inputBuffer,
            mapOf(boxTensorIndex to boxOutput, scoreTensorIndex to scoreOutput),
        )
        val flatBoxes = FloatArray(SsdAnchors.NUM_BOXES * DetectionDecoder.NUM_COORDS)
        for (i in 0 until SsdAnchors.NUM_BOXES) {
            System.arraycopy(boxOutput[0][i], 0, flatBoxes, i * DetectionDecoder.NUM_COORDS, DetectionDecoder.NUM_COORDS)
        }
        val flatScores = FloatArray(SsdAnchors.NUM_BOXES)
        for (i in 0 until SsdAnchors.NUM_BOXES) {
            flatScores[i] = scoreOutput[0][i][0]
        }
        val decoded = DetectionDecoder.decode(flatBoxes, flatScores, anchors)
        return decoded.map { face -> projectToFrame(face, frame.width, frame.height) }
    }

    private fun prepareInput(frame: Bitmap, rotationDegrees: Int) {
        inputBitmap.eraseColor(GRAY_BACKGROUND)
        val scale = SsdAnchors.INPUT_SIZE / maxOf(frame.width, frame.height).toFloat()
        drawMatrix.reset()
        drawMatrix.postScale(scale, scale)
        drawMatrix.postRotate(rotationDegrees.toFloat())
        scratchRect.set(0f, 0f, frame.width * scale, frame.height * scale)
        drawMatrix.mapRect(scratchRect)
        val offsetX = (SsdAnchors.INPUT_SIZE - scratchRect.width()) / 2f - scratchRect.left
        val offsetY = (SsdAnchors.INPUT_SIZE - scratchRect.height()) / 2f - scratchRect.top
        drawMatrix.postTranslate(offsetX, offsetY)
        canvas.drawBitmap(frame, drawMatrix, paint)
    }

    private fun fillInputTensor() {
        inputBuffer.rewind()
        val pixels = IntArray(SsdAnchors.INPUT_SIZE * SsdAnchors.INPUT_SIZE)
        inputBitmap.getPixels(pixels, 0, SsdAnchors.INPUT_SIZE, 0, 0, SsdAnchors.INPUT_SIZE, SsdAnchors.INPUT_SIZE)
        for (pixel in pixels) {
            inputBuffer.putFloat(((pixel shr 16 and 0xFF) / 127.5f) - 1f)
            inputBuffer.putFloat(((pixel shr 8 and 0xFF) / 127.5f) - 1f)
            inputBuffer.putFloat(((pixel and 0xFF) / 127.5f) - 1f)
        }
        inputBuffer.rewind()
    }

    /** Projects tensor-normalized detection through the letterbox into upright frame space. */
    private fun projectToFrame(face: DetectionDecoder.DecodedFace, frameWidth: Int, frameHeight: Int): DetectedFace {
        val scale = SsdAnchors.INPUT_SIZE / maxOf(frameWidth, frameHeight).toFloat()
        val (fxMin, fyMin) = FrameGeometry.letterboxToFrame(
            face.boxXMin, face.boxYMin, frameWidth, frameHeight, SsdAnchors.INPUT_SIZE, scale,
        )
        val (fxMax, fyMax) = FrameGeometry.letterboxToFrame(
            face.boxXMax, face.boxYMax, frameWidth, frameHeight, SsdAnchors.INPUT_SIZE, scale,
        )
        val keypoints = FloatArray(face.keypoints.size)
        for (k in face.keypoints.indices step 2) {
            val (kx, ky) = FrameGeometry.letterboxToFrame(
                face.keypoints[k], face.keypoints[k + 1], frameWidth, frameHeight, SsdAnchors.INPUT_SIZE, scale,
            )
            keypoints[k] = kx
            keypoints[k + 1] = ky
        }
        return DetectedFace(fxMin, fyMin, fxMax, fyMax, face.score, keypoints)
    }

    override fun close() {
        runner.close()
        inputBitmap.recycle()
    }

    companion object {
        private const val TAG = "BlazeFaceDetector"

        private const val GRAY_BACKGROUND = -0x7f7f80 // (128,128,128): tensor value 0.0 = padding

        const val MODEL_ASSET_PATH = "models/face_detection_short_range.tflite"

        /**
         * Provenance pin (docs/MODEL_LICENSE_REGISTER.md): vendored from
         * google/mediapipe @ 139237092fedef164a17840aceb4e628244f8173.
         */
        const val MODEL_SHA256 = "3bc182eb9f33925d9e58b5c8d59308a760f4adea8f282370e428c51212c26633"

        /** Model input contract, verified on device at creation time. */
        val EXPECTED_INPUT_SHAPE = intArrayOf(1, 128, 128, 3)

        private fun boxTensorIndex(runner: LiteRtModelRunner): Int {
            for (i in 0 until runner.outputCount) {
                if (runner.outputShape(i).last() == DetectionDecoder.NUM_COORDS) return i
            }
            return 0
        }

        fun create(
            context: Context,
            numThreads: Int = 4,
            acceleration: AccelerationMode = AccelerationMode.CPU,
        ): BlazeFaceDetector? {
            val mapped = LiteRtModelRunner.loadMappedAsset(MODEL_ASSET_PATH, context) ?: return null
            return try {
                val runner = LiteRtModelRunner(mapped, numThreads, acceleration)
                val violation = ModelContract.violation(
                    mapped,
                    runner,
                    ModelContract.Expectation(
                        sha256 = MODEL_SHA256,
                        inputShape = EXPECTED_INPUT_SHAPE,
                        requiredOutputShapes = listOf(
                            intArrayOf(1, SsdAnchors.NUM_BOXES, DetectionDecoder.NUM_COORDS),
                            intArrayOf(1, SsdAnchors.NUM_BOXES, 1),
                        ),
                    ),
                )
                if (violation != null) {
                    android.util.Log.w(TAG, "Detector model contract violated: $violation")
                    runner.close()
                    return null
                }
                BlazeFaceDetector(runner, SsdAnchors.generate())
            } catch (t: Throwable) {
                null
            }
        }
    }
}
