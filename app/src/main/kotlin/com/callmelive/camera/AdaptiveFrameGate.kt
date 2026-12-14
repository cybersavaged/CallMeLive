package com.callmelive.camera

import com.callmelive.performance.PerformanceMonitor

/**
 * Drops analyzer frames when the pipeline cannot sustain the camera rate.
 *
 * The gate keeps a bounded view of recent pipeline cost (from the monitor's
 * own measurement of full dispatch time) and decides whether the next frame
 * should be processed or skipped. Skipped frames are counted as dropped so
 * the diagnostics show real sustained throughput, not an idealized one.
 *
 * Hysteresis: the skip level rises only when the budget is exceeded for a
 * sustained window and falls back only after comfortable headroom, so the
 * behavior is stable instead of oscillating frame to frame.
 */
class AdaptiveFrameGate(
    private val monitor: PerformanceMonitor,
    private val frameBudgetMs: Double = 33.0,
    private val evaluationInterval: Int = 30,
) {
    private var framesSinceEvaluation = 0
    private var skipEvery = 0
    private var skipCounter = 0

    /**
     * Returns true when the frame should be processed. Called once per
     * delivered camera frame from the analyzer thread.
     */
    fun shouldProcess(): Boolean {
        framesSinceEvaluation++
        if (skipEvery > 0) {
            skipCounter++
            if (skipCounter > skipEvery) {
                skipCounter = 0
            }
        }
        if (framesSinceEvaluation < evaluationInterval) {
            return skipEvery == 0 || skipCounter == 1
        }
        framesSinceEvaluation = 0
        val averageMs = monitor.snapshot().averageProcessingMs
        skipEvery = when {
            averageMs > frameBudgetMs * 2.0 -> 2
            averageMs > frameBudgetMs -> 1
            averageMs < frameBudgetMs * 0.6 -> 0
            else -> skipEvery
        }
        skipCounter = 0
        return true
    }
}
