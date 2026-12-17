package com.callmelive.perception

import kotlin.math.atan2
import kotlin.math.max

/**
 * Builds the rotated face crop rectangle for the landmark model, replicating
 * MediaPipe's detection-to-ROI behavior for the face mesh pipeline:
 *
 *  - rotation aligns the eye line with the X axis,
 *  - the detection box is expanded by 1.5x in both axes,
 *  - the expanded rect is made square along its long side.
 */
object FaceAligner {

    const val ROI_SCALE = 1.5f

    fun roiFromDetection(
        face: DetectedFace,
        frameWidth: Int,
        frameHeight: Int,
    ): RotatedRect {
        val leftEyeX = face.keypoints[0]
        val leftEyeY = face.keypoints[1]
        val rightEyeX = face.keypoints[2]
        val rightEyeY = face.keypoints[3]

        val rotation = atan2(
            (rightEyeY - leftEyeY) * frameHeight,
            (rightEyeX - leftEyeX) * frameWidth,
        )

        val centerX = (face.boxXMin + face.boxXMax) / 2f * frameWidth
        val centerY = (face.boxYMin + face.boxYMax) / 2f * frameHeight
        val width = (face.boxXMax - face.boxXMin) * frameWidth * ROI_SCALE
        val height = (face.boxYMax - face.boxYMin) * frameHeight * ROI_SCALE
        val side = max(width, height)

        return RotatedRect(
            centerX = centerX,
            centerY = centerY,
            width = side,
            height = side,
            rotationRadians = rotation,
        )
    }
}
