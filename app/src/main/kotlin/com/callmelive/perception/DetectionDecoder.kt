package com.callmelive.perception

import kotlin.math.exp

/**
 * Decodes raw BlazeFace short-range outputs into detections, replicating
 * MediaPipe's TfLiteTensorsToDetectionsCalculator configuration for the
 * face_detection_short_range graph:
 *
 *   num_classes 1, num_coords 16, keypoint_coord_offset 4, num_keypoints 6,
 *   sigmoid_score true, score_clipping_thresh 100, reverse_output_order true,
 *   x/y/h/w scale 128, min_score_thresh 0.5. No exponential on box size.
 *
 * All decoded coordinates are normalized to the letterboxed 128x128 tensor
 * space; use [FrameGeometry.letterboxToFrame] to project into frame space.
 */
object DetectionDecoder {

    const val NUM_COORDS = 16
    const val KEYPOINT_OFFSET = 4
    const val NUM_KEYPOINTS = 6
    const val DEFAULT_SCORE_THRESHOLD = 0.5f
    const val DEFAULT_NMS_THRESHOLD = 0.3f
    private const val SCALE = 128f

    data class DecodedFace(
        /** Normalized [0,1] in tensor space. */
        val boxXMin: Float,
        val boxYMin: Float,
        val boxXMax: Float,
        val boxYMax: Float,
        val score: Float,
        /** 6 keypoints, normalized tensor space: left eye, right eye, nose tip, mouth, left tragion, right tragion. */
        val keypoints: FloatArray,
    )

    fun decode(
        rawBoxes: FloatArray,
        rawScores: FloatArray,
        anchors: List<SsdAnchors.Anchor>,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
    ): List<DecodedFace> {
        val result = ArrayList<DecodedFace>()
        for (i in anchors.indices) {
            val score = sigmoid(rawScores[i].coerceIn(-100f, 100f))
            if (score < scoreThreshold) continue
            val anchor = anchors[i]
            val boxOffset = i * NUM_COORDS

            val rawX = rawBoxes[boxOffset]
            val rawY = rawBoxes[boxOffset + 1]
            val rawW = rawBoxes[boxOffset + 2]
            val rawH = rawBoxes[boxOffset + 3]

            val xCenter = rawX / SCALE * anchor.width + anchor.xCenter
            val yCenter = rawY / SCALE * anchor.height + anchor.yCenter
            val w = rawW / SCALE * anchor.width
            val h = rawH / SCALE * anchor.height

            val keypoints = FloatArray(NUM_KEYPOINTS * 2)
            for (k in 0 until NUM_KEYPOINTS) {
                val kpOffset = boxOffset + KEYPOINT_OFFSET + k * 2
                keypoints[k * 2] = rawBoxes[kpOffset] / SCALE * anchor.width + anchor.xCenter
                keypoints[k * 2 + 1] = rawBoxes[kpOffset + 1] / SCALE * anchor.height + anchor.yCenter
            }

            result.add(
                DecodedFace(
                    boxXMin = xCenter - w / 2f,
                    boxYMin = yCenter - h / 2f,
                    boxXMax = xCenter + w / 2f,
                    boxYMax = yCenter + h / 2f,
                    score = score,
                    keypoints = keypoints,
                ),
            )
        }
        return nonMaxSuppression(result, DEFAULT_NMS_THRESHOLD)
    }

    fun nonMaxSuppression(
        faces: List<DecodedFace>,
        iouThreshold: Float,
    ): List<DecodedFace> {
        val sorted = faces.sortedByDescending { it.score }.toMutableList()
        val kept = ArrayList<DecodedFace>()
        while (sorted.isNotEmpty()) {
            val best = sorted.removeAt(0)
            kept.add(best)
            val iterator = sorted.iterator()
            var weightedSumXMin = best.boxXMin * best.score
            var weightedSumYMin = best.boxYMin * best.score
            var weightedSumXMax = best.boxXMax * best.score
            var weightedSumYMax = best.boxYMax * best.score
            var weightTotal = best.score
            while (iterator.hasNext()) {
                val other = iterator.next()
                if (intersectionOverUnion(best, other) > iouThreshold) {
                    iterator.remove()
                    weightedSumXMin += other.boxXMin * other.score
                    weightedSumYMin += other.boxYMin * other.score
                    weightedSumXMax += other.boxXMax * other.score
                    weightedSumYMax += other.boxYMax * other.score
                    weightTotal += other.score
                }
            }
            if (weightTotal > best.score) {
                kept[kept.size - 1] = DecodedFace(
                    boxXMin = weightedSumXMin / weightTotal,
                    boxYMin = weightedSumYMin / weightTotal,
                    boxXMax = weightedSumXMax / weightTotal,
                    boxYMax = weightedSumYMax / weightTotal,
                    score = best.score,
                    keypoints = best.keypoints,
                )
            }
        }
        return kept
    }

    private fun intersectionOverUnion(a: DecodedFace, b: DecodedFace): Float {
        val xMin = maxOf(a.boxXMin, b.boxXMin)
        val yMin = maxOf(a.boxYMin, b.boxYMin)
        val xMax = minOf(a.boxXMax, b.boxXMax)
        val yMax = minOf(a.boxYMax, b.boxYMax)
        val intersection = maxOf(0f, xMax - xMin) * maxOf(0f, yMax - yMin)
        if (intersection <= 0f) return 0f
        val areaA = (a.boxXMax - a.boxXMin) * (a.boxYMax - a.boxYMin)
        val areaB = (b.boxXMax - b.boxXMin) * (b.boxYMax - b.boxYMin)
        return intersection / (areaA + areaB - intersection)
    }

    private fun sigmoid(value: Float): Float = 1f / (1f + exp(-value))
}
