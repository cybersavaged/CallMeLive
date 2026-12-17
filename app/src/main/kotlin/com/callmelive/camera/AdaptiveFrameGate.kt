package com.callmelive.camera

import com.callmelive.performance.PerformanceMonitor
import com.callmelive.performance.ThermalPolicy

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
 *
 * Thermal bias (docs/DECISIONS/0018-thermal-adaptive-policy.md): the device
 * thermal state can only *tighten* the effective skip level; it never loosens
 * a load-driven decision.
 */
class AdaptiveFrameGate(
    private val monitor: PerformanceMonitor,
    private val frameBudgetMs: Double = 33.0,
    private val evaluationInterval: Int = 30,
) {
    private var framesSinceEvaluation = 0
    private var skipEvery = 0
    private var skipCounter = 0

    @Volatile
    private var thermalBias = 0

    /** Called on thermal status changes (API 29+); other threads are fine. */
    fun onThermalStatus(status: Int) {
        thermalBias = ThermalPolicy.skipBias(status)
        monitor.onThermalStatus(status)
    }

    private fun effectiveSkip(): Int = maxOf(skipEvery, thermalBias)

    /**
     * Publishes the effective skip level so diagnostics can show real
     * backpressure (0 = full rate). Called from the analyzer thread.
     */
    private fun publishSkipLevel() {
        monitor.onGateSkipLevel(effectiveSkip())
    }

    /**
     * Returns true when the frame should be processed. Called once per
     * delivered camera frame from the analyzer thread.
     */
    fun shouldProcess(): Boolean {
        framesSinceEvaluation++
        publishSkipLevel()
        val effective = effectiveSkip()
        if (effective > 0) {
            skipCounter++
            if (skipCounter > effective) {
                skipCounter = 0
            }
        }
        if (framesSinceEvaluation < evaluationInterval) {
            return effective == 0 || skipCounter == 1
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
        publishSkipLevel()
        val afterEvaluation = effectiveSkip()
        return afterEvaluation == 0 || skipCounter == 1
    }
}
