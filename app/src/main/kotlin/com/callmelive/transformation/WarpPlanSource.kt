package com.callmelive.transformation

/**
 * Dispatch-scoped source of the transformation output. Implemented by
 * [FaceWarpStage]; a null plan means identity output for the current frame.
 * Read only during the same pipeline dispatch that produced the plan.
 */
interface WarpPlanSource {
    val latestPlan: WarpPlan?
}

/** Inert plan source used when the warp engine cannot be initialized. */
object NoopWarpPlanSource : WarpPlanSource {
    override val latestPlan: WarpPlan? = null
}
