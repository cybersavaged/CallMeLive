package com.callmelive.performance

class FpsMeter(
    private val windowNanos: Long = DEFAULT_WINDOW_NANOS,
    private val clock: () -> Long = System::nanoTime,
) {
    private val timestamps = ArrayDeque<Long>()

    fun onFrame(nowNanos: Long = clock()) {
        timestamps.addLast(nowNanos)
        trim(nowNanos)
    }

    fun fps(nowNanos: Long = clock()): Double {
        trim(nowNanos)
        if (timestamps.size < 2) return 0.0
        val span = timestamps.last() - timestamps.first()
        if (span <= 0) return 0.0
        return (timestamps.size - 1) * 1_000_000_000.0 / span
    }

    fun reset() {
        timestamps.clear()
    }

    private fun trim(nowNanos: Long) {
        while (timestamps.isNotEmpty() && nowNanos - timestamps.first() > windowNanos) {
            timestamps.removeFirst()
        }
    }

    companion object {
        const val DEFAULT_WINDOW_NANOS: Long = 2_000_000_000L
    }
}
