package com.callmelive.performance

/**
 * Bounded latency histogram with median and p95. Ring buffer of the most
 * recent [capacity] samples; percentiles are computed on a sorted copy so the
 * buffer itself is never reordered.
 */
class LatencyHistogram(
    private val capacity: Int = DEFAULT_CAPACITY,
) {
    private val samples = FloatArray(capacity)
    private var size = 0
    private var nextIndex = 0

    fun add(nanos: Long) {
        samples[nextIndex] = nanos / 1_000_000f
        nextIndex = (nextIndex + 1) % capacity
        if (size < capacity) size++
    }

    fun medianMs(): Double = percentile(0.5f)

    fun p95Ms(): Double = percentile(0.95f)

    fun count(): Int = size

    private fun percentile(fraction: Float): Double {
        if (size == 0) return 0.0
        val sorted = samples.copyOf(size)
        sorted.sort()
        val index = ((size - 1) * fraction).toInt().coerceIn(0, size - 1)
        return sorted[index].toDouble()
    }

    companion object {
        const val DEFAULT_CAPACITY = 120
    }
}
