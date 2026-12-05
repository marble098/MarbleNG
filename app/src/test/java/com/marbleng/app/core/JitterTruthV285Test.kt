package com.marbleng.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MARBLE_JITTER_TRUTH_V285 — the reader's report, turned into four pinned rules.
 *
 * "Jitter starts low and then climbs, and the numbers are not real." Every rule below closes one
 * way that happened. Pure JVM: the statistic takes a list of numbers and answers one.
 */
class JitterTruthV285Test {

    @Test
    fun aLossBreaksTheChainInsteadOfPairingTwoUnrelatedRtts() {
        // 100, loss, 900 is not 800 ms of jitter: the failed probe never carried a latency.
        val deltas = JitterTruth.deltas(listOf(100.0, 0.0, 900.0, 910.0))
        assertEquals(listOf(10.0), deltas)
    }

    @Test
    fun anUnwarmedChainHasNoVerdictAtAll() {
        // Two samples can only ever produce one delta, and one delta is not a statistic.
        assertEquals(
            JitterTruth.UNKNOWN_MS,
            JitterTruth.estimate(listOf(120.0, 300.0), minDeltas = JitterTruth.LIVE_MIN_DELTAS)
        )
        assertEquals(
            JitterTruth.UNKNOWN_MS,
            JitterTruth.estimate(listOf(120.0, 300.0), minDeltas = JitterTruth.BENCHMARK_MIN_DELTAS)
        )
        // Three deltas are enough for a short probe, not for the live tunnel.
        val short = listOf(100.0, 110.0, 101.0, 109.0)
        assertTrue(JitterTruth.isMeasured(JitterTruth.estimate(short, JitterTruth.BENCHMARK_MIN_DELTAS)))
        assertEquals(
            JitterTruth.UNKNOWN_MS,
            JitterTruth.estimate(short, JitterTruth.LIVE_MIN_DELTAS)
        )
    }

    @Test
    fun oneSpikeCannotInventTheReading() {
        // Deltas 10, 10, 400, 10: the old mean answered 107 ms for a path that is steady three
        // quarters of the time. The trimmed mean drops the single largest delta.
        assertEquals(10, JitterTruth.aggregate(listOf(10.0, 10.0, 400.0, 10.0)))
    }

    @Test
    fun aChainShorterThanFourKeepsEveryDelta() {
        // Nothing is trimmed while there is not enough evidence to know which delta is the odd one.
        assertEquals(7, JitterTruth.aggregate(listOf(5.0, 9.0, 7.0)))
    }

    @Test
    fun aSteadyPathAndAnIdenticalPathAreBothAZeroThatWasMeasured() {
        assertEquals(0, JitterTruth.aggregate(List(8) { 0.0 }))
        assertEquals(0, JitterTruth.estimate(List(10) { 150.0 }, JitterTruth.LIVE_MIN_DELTAS))
    }

    @Test
    fun aWarmLiveChainPublishesAndTheSameRuleServesTheIntegerParsers() {
        assertFalse(JitterTruth.isWarm(JitterTruth.LIVE_MIN_DELTAS - 1))
        assertTrue(JitterTruth.isWarm(JitterTruth.LIVE_MIN_DELTAS))
        val outcomes = intArrayOf(120, 130, 121, 129, 122, 128, 123, 127, 124)
        val measured = JitterTruth.estimate(outcomes, JitterTruth.LIVE_MIN_DELTAS)
        assertTrue("a warm stable chain is a few milliseconds, got $measured", measured in 0..20)
    }

    @Test
    fun theUnknownSentinelIsNeverDrawnAsAZero() {
        assertEquals(-1, JitterTruth.UNKNOWN_MS)
        assertFalse(JitterTruth.isMeasured(JitterTruth.UNKNOWN_MS))
        assertTrue(JitterTruth.isMeasured(0))
    }
}
