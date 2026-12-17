package com.callmelive.runtime

/**
 * Build 004 device-qualification evidence: what the perception runtime
 * actually initialized with on this device, recorded into the
 * device-validation report (docs/DEVICE_VALIDATION_REPORT.md).
 *
 * This block is produced only from verified facts:
 * - [ModelRuntimeFact.contractVerified] is true by construction — a model
 *   wrapper instance cannot exist unless its binary digest and tensor
 *   contract passed [ModelContract.violation] at creation time.
 * - [ModelRuntimeFact.effectiveAcceleration] reports the acceleration the
 *   interpreter is genuinely using after creation-time fallback
 *   (see docs/DECISIONS/0013-acceleration-policy.md).
 *
 * Facts are descriptive identifiers only (asset paths, digest hex,
 * enum names) — never biometric data (docs/PRIVACY_AND_SAFETY.md).
 */
data class ModelRuntimeFacts(
    val requestedAcceleration: AccelerationMode,
    val models: List<ModelRuntimeFact>,
)

data class ModelRuntimeFact(
    val name: String,
    val assetPath: String,
    val sha256: String,
    val contractVerified: Boolean,
    val effectiveAcceleration: AccelerationMode,
)
