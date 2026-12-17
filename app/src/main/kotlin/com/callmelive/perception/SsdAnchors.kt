package com.callmelive.perception

import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * SSD anchor generation for the BlazeFace short-range detector, replicating
 * MediaPipe's SsdAnchorsCalculator (mediapipe/calculators/tflite/
 * ssd_anchors_calculator.cc) with the face_detection_short_range graph
 * configuration:
 *
 *   num_layers: 4, strides [8, 16, 16, 16], min_scale 0.1484375,
 *   max_scale 0.75, aspect_ratios [1.0], interpolated_scale_aspect_ratio 1.0,
 *   anchor_offset 0.5, fixed_anchor_size true, input 128x128 -> 896 anchors.
 */
object SsdAnchors {

    const val INPUT_SIZE = 128
    const val NUM_BOXES = 896

    data class Anchor(
        val xCenter: Float,
        val yCenter: Float,
        val width: Float,
        val height: Float,
    )

    fun generate(
        inputSize: Int = INPUT_SIZE,
        strides: IntArray = intArrayOf(8, 16, 16, 16),
        minScale: Float = 0.1484375f,
        maxScale: Float = 0.75f,
    ): List<Anchor> {
        val anchors = ArrayList<Anchor>(NUM_BOXES)
        val numStrides = strides.size
        var layerId = 0
        while (layerId < numStrides) {
            val scales = ArrayList<Float>(2)
            var lastSameStrideLayer = layerId
            while (lastSameStrideLayer < numStrides && strides[lastSameStrideLayer] == strides[layerId]) {
                val scale = calculateScale(minScale, maxScale, lastSameStrideLayer, numStrides)
                scales.add(scale)
                val nextIndex = lastSameStrideLayer + 1
                val nextScale = if (nextIndex >= numStrides) {
                    1.0f
                } else {
                    calculateScale(minScale, maxScale, nextIndex, numStrides)
                }
                scales.add(sqrt(scale * nextScale))
                lastSameStrideLayer++
            }
            val stride = strides[layerId]
            val featureMapHeight = ceil(inputSize * 1.0 / stride).toInt()
            val featureMapWidth = featureMapHeight
            for (y in 0 until featureMapHeight) {
                for (x in 0 until featureMapWidth) {
                    for (scaleIndex in scales.indices) {
                        anchors.add(
                            Anchor(
                                xCenter = (x + 0.5f) / featureMapWidth,
                                yCenter = (y + 0.5f) / featureMapHeight,
                                // fixed_anchor_size: true in the face graph.
                                width = 1.0f,
                                height = 1.0f,
                            ),
                        )
                    }
                }
            }
            layerId = lastSameStrideLayer
        }
        return anchors
    }

    private fun calculateScale(minScale: Float, maxScale: Float, strideIndex: Int, numStrides: Int): Float {
        if (numStrides == 1) {
            return (minScale + maxScale) * 0.5f
        }
        return minScale + (maxScale - minScale) * 1.0f * strideIndex / (numStrides - 1.0f)
    }
}
