package com.marbleng.app.core

import com.marbleng.app.model.BenchmarkResult
import com.marbleng.app.model.SplitTunnelMode
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MARBLE_JITTER_WINDOW_V286 — the reader's second report about the same tile.
 *
 * V285 made the statistic honest. V286 fixes the *supply*: the tiles kept printing "—" for minutes
 * on a healthy route, and the bench's own jitter read out of a window that had not been warmed by
 * the chains that fed it. Three rules, each one pinned here:
 *
 *  1. a delta chain is only ever built from *warm* samples — the first sample after a gap is cold
 *     and never pairs with the burst that follows it;
 *  2. the bench needs `PingBudget.jitterSamples` samples so that one burst carries a whole chain;
 *  3. a result carries the *number of deltas* it was measured from, so the hero gate can be an
 *     exact answer instead of an inference from a sample count that meant something else.
 */
class JitterWindowV286Test {

    @Test
    fun aColdHeadNeverPairsWithTheWarmBurst() {
        // The live tunnel's own shape: a sample taken after the multi-second gap (cold), then the
        // burst's warm samples. The cold one pays a fresh handshake, so including it would publish
        // the *gap* as jitter — the "starts low and climbs" report in one line.
        val considered = listOf(300.0, 41.0, 42.0, 40.0, 43.0)
        val chain = JitterTruth.deltas(considered.drop(1))
        assertEquals(listOf(1.0, 2.0, 3.0), chain)
        // The warm readings carry three deltas — the benchmark floor — so the chain publishes a
        // real number rather than UNKNOWN: this is the shape `PingBudget.jitterSamples` guarantees.
        assertTrue(JitterTruth.isMeasured(JitterTruth.aggregate(chain, JitterTruth.BENCHMARK_MIN_DELTAS)))
    }

    @Test
    fun eightWarmDeltasAreALiveVerdictAndSevenAreNot() {
        val nineSamples = listOf(120.0, 131.0, 121.0, 130.0, 122.0, 129.0, 123.0, 128.0, 124.0)
        val chain = JitterTruth.deltas(nineSamples)
        assertEquals(8, chain.size)
        assertTrue(JitterTruth.isWarm(chain.size))
        val measured = JitterTruth.aggregate(chain, JitterTruth.LIVE_MIN_DELTAS)
        assertTrue("a warm stable chain is a few ms, got $measured", measured in 0..20)
        assertFalse(JitterTruth.isWarm(chain.size - 1))
        assertEquals(
            JitterTruth.UNKNOWN_MS,
            JitterTruth.aggregate(chain.dropLast(1), JitterTruth.LIVE_MIN_DELTAS)
        )
    }

    @Test
    fun theResultCarriesTheDeltaCountItWasMeasuredFrom() {
        // -1 is the legacy row: a benchmark written before the field existed. It must not be
        // mistaken for "zero deltas" (which would be a measured zero) nor for a warm window.
        val legacy = BenchmarkResult(
            profileId = "p",
            name = "Berlin 01",
            success = 1,
            latencyMs = 30.0,
            bytesPerSecond = 1_000_000.0,
            score = 90.0
        )
        assertEquals(-1, legacy.jitterDeltas)
        assertFalse(JitterTruth.isWarm(legacy.jitterDeltas))

        val measured = legacy.copy(jitterMs = 7.0, jitterDeltas = 4)
        assertEquals(4, measured.jitterDeltas)
        assertFalse("four deltas is a bench verdict, not a warm live chain", JitterTruth.isWarm(measured.jitterDeltas))
        // `jitterMs` is a Double on the row; the statistic speaks in Int, so the row's value is
        // rounded where it is drawn and compared here the same way.
        assertTrue(JitterTruth.isMeasured(measured.jitterMs.roundToInt()))
    }

    @Test
    fun aFiveSampleBatchAlwaysCarriesTheBenchChain() {
        // The floor PingBudget now enforces, expressed as the chain it exists to guarantee.
        val five = listOf(100.0, 108.0, 101.0, 109.0, 103.0)
        val chain = JitterTruth.deltas(five)
        assertEquals(4, chain.size)
        assertTrue(JitterTruth.isMeasured(JitterTruth.aggregate(chain, JitterTruth.BENCHMARK_MIN_DELTAS)))
        // Three samples carry two deltas and would answer UNKNOWN — the reason the floor moved.
        assertEquals(
            JitterTruth.UNKNOWN_MS,
            JitterTruth.aggregate(JitterTruth.deltas(five.take(3)), JitterTruth.BENCHMARK_MIN_DELTAS)
        )
    }
}

/**
 * MARBLE_SPLIT_TUNNEL_V286 — the P0, pinned as a value.
 *
 * Android's Builder takes allowed applications **or** disallowed ones, never both. V281 asked for
 * both (self disallowed, then the chosen apps allowed), so every allow threw and "only these apps"
 * built a device-wide tunnel. These tests are the rule, not the incident: every mode must produce
 * exactly one kind of call.
 */
class SplitTunnelV286Test {

    private val self = "com.marbleng.app"

    @Test
    fun onlyTheseAppsIsAnAllowListThatNeverMentionsSelf() {
        val plan = SplitTunnelPolicy.plan(
            mode = SplitTunnelMode.ONLY_SELECTED,
            selected = listOf("org.telegram.messenger", "com.android.chrome"),
            selfPackage = self,
            installedPackages = null
        )
        assertTrue("the selected set must be the allowed set", plan.allowOnly)
        assertEquals(listOf("org.telegram.messenger", "com.android.chrome"), plan.packages)
        // The whole bug: self may not be in the same plan's disallow list, because there is no
        // disallow list when the plan is allow-only.
        assertFalse(self in plan.packages)
    }

    @Test
    fun bypassIsADisallowListAndSelfAlwaysLeadsIt() {
        val plan = SplitTunnelPolicy.plan(
            mode = SplitTunnelMode.BYPASS_SELECTED,
            selected = listOf("com.android.chrome"),
            selfPackage = self,
            installedPackages = null
        )
        assertFalse(plan.allowOnly)
        assertEquals(self, plan.packages.first())
        assertTrue("com.android.chrome" in plan.packages)
    }

    @Test
    fun everythingIsADisallowListOfExactlyThisApp() {
        val plan = SplitTunnelPolicy.plan(
            mode = SplitTunnelMode.ALL_APPS,
            selected = listOf("com.android.chrome"),
            selfPackage = self,
            installedPackages = null
        )
        assertFalse(plan.allowOnly)
        assertEquals(listOf(self), plan.packages)
    }

    @Test
    fun onlyTheseAppsWithNothingChosenStillCapturesNothing() {
        // Android cannot spell "allow none" as an empty allow-list, so the promise is kept from the
        // other side: everything visible is excluded, and the plan says why.
        val installed = listOf("com.android.chrome", "org.telegram.messenger", self)
        val plan = SplitTunnelPolicy.plan(
            mode = SplitTunnelMode.ONLY_SELECTED,
            selected = emptyList(),
            selfPackage = self,
            installedPackages = installed
        )
        assertFalse(plan.allowOnly)
        assertTrue(installed.all { it in plan.packages })
        // `installedCount` counts the apps the device reports *besides* this one, and that is the
        // only figure a caller can compare against without double-counting the self entry.
        assertTrue(SplitTunnelPolicy.capturesNothing(plan, self, installed.count { it != self }))
        assertTrue("the note must admit the honest bound", plan.note.contains("no app selected"))
    }

    @Test
    fun anUnreadableInstalledListIsSaidOutLoudRatherThanGuessed() {
        val plan = SplitTunnelPolicy.plan(
            mode = SplitTunnelMode.ONLY_SELECTED,
            selected = emptyList(),
            selfPackage = self,
            installedPackages = null
        )
        assertFalse(plan.allowOnly)
        assertEquals(listOf(self), plan.packages)
        assertTrue(plan.note.contains("unreadable"))
    }

    @Test
    fun oneSelectedAppIsNotAVacuousTunnel() {
        val plan = SplitTunnelPolicy.plan(
            mode = SplitTunnelMode.ONLY_SELECTED,
            selected = listOf("com.android.chrome"),
            selfPackage = self,
            installedPackages = listOf("a", "b", "c")
        )
        assertTrue(plan.allowOnly)
        assertFalse(SplitTunnelPolicy.capturesNothing(plan, self, 3))
    }

    @Test
    fun theFieldAcceptsEverySeparatorAndNeverNamesThisApp() {
        val parsed = SplitTunnelPolicy.parsePackages(
            " org.telegram.messenger , com.android.chrome\n$self;org.telegram.messenger\t",
            self
        )
        assertEquals(listOf("org.telegram.messenger", "com.android.chrome"), parsed)
    }

    @Test
    fun everyPlanNamesItsOwnShapeInTheLog() {
        val allow = SplitTunnelPolicy.plan(
            SplitTunnelMode.ONLY_SELECTED, listOf("a"), self, null
        )
        val deny = SplitTunnelPolicy.plan(
            SplitTunnelMode.BYPASS_SELECTED, listOf("a"), self, null
        )
        assertTrue(SplitTunnelPolicy.describe(SplitTunnelMode.ONLY_SELECTED, allow).contains("allow 1"))
        assertTrue(SplitTunnelPolicy.describe(SplitTunnelMode.BYPASS_SELECTED, deny).contains("disallow 2"))
    }
}
