package com.callmelive.performance

/**
 * Maps Android thermal status to a frame-drop bias for
 * [com.callmelive.camera.AdaptiveFrameGate].
 *
 * Policy (docs/DECISIONS/0018-thermal-adaptive-policy.md): the load-based gate
 * remains the primary control; thermal state can only *tighten* the skip
 * level, never loosen it. Visual correctness is never traded for FPS —
 * dropping frames degrades responsiveness, not quality.
 *
 * Pure Kotlin so the mapping is unit-testable without Android.
 */
object ThermalPolicy {

    /** PowerManager.THERMAL_STATUS_* values (API 29). */
    const val STATUS_NONE = 0
    const val STATUS_LIGHT = 1
    const val STATUS_MODERATE = 2
    const val STATUS_SEVERE = 3
    const val STATUS_CRITICAL = 4
    const val STATUS_EMERGENCY = 5
    const val STATUS_SHUTDOWN = 6

    /**
     * Skip bias for the given thermal status, with the same semantics as the
     * gate's skipEvery: process 1 frame out of every (bias + 1).
     */
    fun skipBias(thermalStatus: Int): Int = when {
        thermalStatus >= STATUS_EMERGENCY -> 2
        thermalStatus >= STATUS_SEVERE -> 1
        else -> 0
    }

    /** Human-readable status for diagnostics reports; "unknown" for unset/-1. */
    fun statusName(thermalStatus: Int): String = when (thermalStatus) {
        STATUS_NONE -> "none"
        STATUS_LIGHT -> "light"
        STATUS_MODERATE -> "moderate"
        STATUS_SEVERE -> "severe"
        STATUS_CRITICAL -> "critical"
        STATUS_EMERGENCY -> "emergency"
        STATUS_SHUTDOWN -> "shutdown"
        else -> "unknown"
    }
}
