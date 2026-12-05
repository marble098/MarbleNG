package com.marbleng.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkQualityEstimatorTest {
    @Test
    fun emptyAndAllFailureWindowsHaveNoSummary() {
        assertNull(LinkQualityEstimator.summarize(emptyList()))
        assertNull(LinkQualityEstimator.summarize(listOf(-1, 0, -1)))
    }

    @Test
    fun missBreaksIpdvAdjacency() {
        val result = requireNotNull(
            LinkQualityEstimator.summarize(listOf(40, 50, -1, 100, 130))
        )
        assertEquals(2, result.jitterSamples)
        assertEquals(20, result.meanIpdvMs)
        // MARBLE_JITTER_TRUTH_V285 — the diagnostic mean stays 20 ms, but no *displayed* jitter is
        // published from two deltas any more: the shared rule wants JitterTruth.LIVE_MIN_DELTAS of
        // them before a tunnel may print a verdict, so this window answers "unmeasured".
        assertEquals(JitterTruth.UNKNOWN_MS, result.jitterMs)
        assertEquals(80, result.successPercent)
        assertTrue(result.successLowerBoundPercent in 0..result.successPercent)
    }

    @Test
    fun reportsMedianAndNearestRankP90() {
        val result = requireNotNull(
            LinkQualityEstimator.summarize(listOf(10, 20, 30, 40, 50, 60, 70, 80, 90, 100))
        )
        assertEquals(60, result.medianRttMs)
        assertEquals(90, result.p90RttMs)
        assertEquals(100, result.successPercent)
        assertEquals(9, result.jitterSamples)
    }

    @Test
    fun clampsHostileRttValues() {
        val result = requireNotNull(LinkQualityEstimator.summarize(listOf(1, 50_000)))
        assertEquals(10_000, result.medianRttMs)
        assertEquals(10_000, result.p90RttMs)
        assertEquals(9_999, result.meanIpdvMs)
    }

    @Test
    fun preservesHonestSingleDigitReadings() {
        val result = requireNotNull(LinkQualityEstimator.summarize(listOf(3, 4, 6)))
        assertEquals(4, result.medianRttMs)
        assertEquals(6, result.p90RttMs)
        assertEquals(6, result.p95RttMs)
        assertEquals(2, result.meanIpdvMs)
        assertEquals(100, result.successPercent)
    }

    @Test
    fun sanitaryRttKeepsValidSamplesAndSilencesArtifacts() {
        assertEquals(0, LinkQualityEstimator.sanitaryRtt(0))
        assertEquals(0, LinkQualityEstimator.sanitaryRtt(-7))
        assertEquals(3, LinkQualityEstimator.sanitaryRtt(3))
        assertEquals(15, LinkQualityEstimator.sanitaryRtt(15))
        assertEquals(120, LinkQualityEstimator.sanitaryRtt(120))
        assertEquals(10_000, LinkQualityEstimator.sanitaryRtt(50_000))
        assertEquals(4.0, LinkQualityEstimator.sanitaryRtt(4.0), 0.0)
        assertEquals(0.0, LinkQualityEstimator.sanitaryRtt(Double.NaN), 0.0)
    }
}
