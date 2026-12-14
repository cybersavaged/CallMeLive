package com.callmelive.performance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LatencyHistogramTest {

    @Test
    fun `median and p95 of a known sample set`() {
        val histogram = LatencyHistogram()
        for (ms in 1..100) {
            histogram.add(ms * 1_000_000L)
        }
        assertEquals(50.0, histogram.medianMs(), 0.01)
        assertEquals(95.0, histogram.p95Ms(), 0.01)
    }

    @Test
    fun `ring buffer keeps only the most recent samples`() {
        val histogram = LatencyHistogram(capacity = 10)
        for (ms in 1..20) {
            histogram.add(ms * 1_000_000L)
        }
        assertEquals(10, histogram.count())
        assertEquals(15.0, histogram.medianMs(), 0.01)
    }

    @Test
    fun `empty histogram reports zero`() {
        val histogram = LatencyHistogram()
        assertEquals(0.0, histogram.medianMs(), 0.0)
        assertEquals(0.0, histogram.p95Ms(), 0.0)
    }

    @Test
    fun `p95 is at least the median`() {
        val histogram = LatencyHistogram()
        for (ms in 5 downTo 1) {
            histogram.add(ms * 1_000_000L)
        }
        assertTrue(histogram.p95Ms() >= histogram.medianMs())
    }
}
