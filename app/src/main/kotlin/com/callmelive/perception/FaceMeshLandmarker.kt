package com.callmelive.perception

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.callmelive.runtime.LiteRtModelRunner
import kotlin.math.exp

/**
 * 468-point face mesh landmark model over LiteRT.
 *
 * Input : 1x192x192x3 float, axis-aligned crop of the rotated face rect,
 *         range [0, 1].
 * Output: tensor 0 = landmarks [1,1404] (468 x (x, y, z), normalized to the
 *         crop), tensor 1 = face presence flag [1,1] (raw logit).
 *
 * Landmarks are mapped back to upright frame-normalized coordinates via the
 * exact inverse of the crop transform in [FrameGeometry].
 */
class FaceMeshLandmarker private constructor(
    private val runner: LiteRtModelRunner,
) : AutoCloseable {

    private val landmarkTensorIndex = landmarkTensorIndex(runner)
    private val flagTensorIndex = if (landmarkTensorIndex == 0) 1 else 0
    private val inputBuffer = runner.allocateFloatBuffer(INPUT_SIZE * INPUT_SIZE * 3)
    private val landmarkOutput = Array(1) { FloatArray(468 * 3) }
    private val flagOutput = Array(1) { FloatArray(runner.outputShape(flagTensorIndex).last()) }
    private val cropBitmap = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(cropBitmap)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val cropMatrix = Matrix()

    data class MeshResult(
        val landmarks: FaceLandmarks,
        val presenceScore: Float,
    )

    fun landmarks(frame: Bitmap, roi: RotatedRect, frameWidth: Int, frameHeight: Int): MeshResult? {
        drawCrop(frame, roi)
        fillInputTensor()
        runner.run(
            inputBuffer,
            mapOf(landmarkTensorIndex to landmarkOutput, flagTensorIndex to flagOutput),
        )
        val presence = sigmoid(flagOutput[0][0])
        if (presence < PRESENCE_THRESHOLD) return null

        val xs = FloatArray(468)
        val ys = FloatArray(468)
        val zs = FloatArray(468)
        val raw = landmarkOutput[0]
        for (i in 0 until 468) {
            val cropX = raw[i * 3]
            val cropY = raw[i * 3 + 1]
            zs[i] = raw[i * 3 + 2]
            val (fx, fy) = FrameGeometry.cropNormalizedToFrame(cropX, cropY, roi, frameWidth, frameHeight)
            xs[i] = fx
            ys[i] = fy
        }
        return MeshResult(FaceLandmarks(xs, ys, zs, 468, presence), presence)
    }

    private fun drawCrop(frame: Bitmap, roi: RotatedRect) {
        cropMatrix.reset()
        cropMatrix.postTranslate(-roi.centerX, -roi.centerY)
        cropMatrix.postRotate(-Math.toDegrees(roi.rotationRadians.toDouble()).toFloat())
        cropMatrix.postScale(INPUT_SIZE / roi.width, INPUT_SIZE / roi.height)
        cropMatrix.postTranslate(INPUT_SIZE / 2f, INPUT_SIZE / 2f)
        canvas.drawBitmap(frame, cropMatrix, paint)
    }

    private fun fillInputTensor() {
        inputBuffer.rewind()
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        cropBitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        for (pixel in pixels) {
            inputBuffer.putFloat((pixel shr 16 and 0xFF) / 255f)
            inputBuffer.putFloat((pixel shr 8 and 0xFF) / 255f)
            inputBuffer.putFloat((pixel and 0xFF) / 255f)
        }
        inputBuffer.rewind()
    }

    private fun sigmoid(value: Float): Float = 1f / (1f + exp(-value))

    override fun close() {
        runner.close()
        cropBitmap.recycle()
    }

    companion object {
        const val INPUT_SIZE = 192
        const val MODEL_ASSET_PATH = "models/face_landmark.tflite"
        const val PRESENCE_THRESHOLD = 0.5f

        private fun landmarkTensorIndex(runner: LiteRtModelRunner): Int {
            for (i in 0 until runner.outputCount) {
                if (runner.outputShape(i).last() == 468 * 3) return i
            }
            return 0
        }

        fun create(context: Context, numThreads: Int = 4): FaceMeshLandmarker? {
            val mapped = LiteRtModelRunner.loadMappedAsset(MODEL_ASSET_PATH, context) ?: return null
            return try {
                val runner = LiteRtModelRunner(mapped, numThreads)
                FaceMeshLandmarker(runner)
            } catch (t: Throwable) {
                null
            }
        }
    }
}
