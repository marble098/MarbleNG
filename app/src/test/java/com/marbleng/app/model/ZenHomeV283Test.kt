package com.marbleng.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MARBLE_ZEN_HOME_V283 — the Zen reading stack, pinned without a composition.
 *
 * The brief's promises are all structural: one stats card, one usage row, one compact graph,
 * one stack for all three connect styles. Every one of them is a pure function in [ZenHome],
 * so this file pins each promise on the JVM instead of asking a screenshot to agree.
 */
class ZenHomeV283Test {

    @Test
    fun theStatsAreTheFourHeroFactsInReadingOrder() {
        assertEquals(
            listOf(
                HeroMetricKind.PING,
                HeroMetricKind.JITTER,
                HeroMetricKind.UPTIME,
                HeroMetricKind.EXIT
            ),
            ZenHome.statsOrder()
        )
        // The model order is the hero's own order, so the card cannot drift from the snapshot.
        assertEquals(
            HomeHeroStudio.METRIC_COUNT,
            ZenHome.statsOrder().size
        )
    }

    @Test
    fun theUsageRowIsDownUpSessionTotal() {
        assertEquals(
            listOf(
                ZenUsageKind.DOWN,
                ZenUsageKind.UP,
                ZenUsageKind.SESSION,
                ZenUsageKind.TOTAL
            ),
            ZenHome.usageOrder()
        )
        assertEquals("Download", ZenHome.usageLabelKey(ZenUsageKind.DOWN))
        assertEquals("Upload", ZenHome.usageLabelKey(ZenUsageKind.UP))
        assertEquals("Session", ZenHome.usageLabelKey(ZenUsageKind.SESSION))
        assertEquals("Total", ZenHome.usageLabelKey(ZenUsageKind.TOTAL))
    }

    @Test
    fun oneCardWithFourReadingsHasThreeDividersAndNoBorders() {
        assertEquals(3, ZenHome.dividerCount(4))
        assertEquals(0, ZenHome.dividerCount(1))
        assertEquals(0, ZenHome.dividerCount(0))
        assertEquals(1, ZenHome.dividerCount(2))
        // The stats card and the usage row both draw exactly this many hairlines.
        assertEquals(
            ZenHome.dividerCount(ZenHome.statsOrder().size),
            ZenHome.dividerCount(ZenHome.usageOrder().size)
        )
    }

    @Test
    fun theGraphIsCompactAndSmallerThanTheOneItReplaces() {
        assertTrue(ZenHome.GRAPH_HEIGHT_DP < ZenHome.PREVIOUS_GRAPH_HEIGHT_DP)
        assertEquals(56, ZenHome.GRAPH_HEIGHT_DP)
        assertTrue(ZenHome.isCompactGraph(ZenHome.GRAPH_HEIGHT_DP))
        assertTrue(ZenHome.isCompactGraph(32))
        assertFalse("the old 104dp sparkline is not compact", ZenHome.isCompactGraph(104))
        assertFalse(ZenHome.isCompactGraph(0))
        assertEquals(1_000L, ZenHome.SAMPLE_INTERVAL_MS)
    }

    @Test
    fun theStatsAreOneCardAndTheUsageIsOneRow() {
        assertTrue(ZenHome.statsInSingleCard())
        assertTrue(ZenHome.usageInSingleRow())
    }

    @Test
    fun allThreeConnectStylesShareOneReadingStack() {
        val island = ZenHome.stackFor(ConnectionWidgetStyle.DOCK_ISLAND)
        val centre = ZenHome.stackFor(ConnectionWidgetStyle.CENTER_MORPH)
        val hero = ZenHome.stackFor(ConnectionWidgetStyle.HERO_CARD)

        // The readings never change order when the connect control moves.
        assertEquals(
            listOf(ZenStackBlock.STATS, ZenStackBlock.GRAPH, ZenStackBlock.USAGE),
            island
        )
        assertEquals(island, centre)
        // The Hero-card style adds its pill first, then the same three readings below it.
        assertEquals(
            listOf(
                ZenStackBlock.CONNECT,
                ZenStackBlock.STATS,
                ZenStackBlock.GRAPH,
                ZenStackBlock.USAGE
            ),
            hero
        )
        assertEquals(
            island,
            hero.filterNot { it == ZenStackBlock.CONNECT }
        )
    }

    @Test
    fun onlyTheHeroCardStyleDrawsItsConnectControlOnHome() {
        assertTrue(ZenHome.connectInStack(ConnectionWidgetStyle.HERO_CARD))
        assertFalse(ZenHome.connectInStack(ConnectionWidgetStyle.DOCK_ISLAND))
        assertFalse(ZenHome.connectInStack(ConnectionWidgetStyle.CENTER_MORPH))
        // And that agrees with the dock studio's own answer.
        assertEquals(
            ConnectionWidgetStyle.HERO_CARD.showsHomeHero,
            ZenHome.connectInStack(ConnectionWidgetStyle.HERO_CARD)
        )
        assertEquals(
            ConnectionWidgetStyle.DOCK_ISLAND.showsHomeHero,
            ZenHome.connectInStack(ConnectionWidgetStyle.DOCK_ISLAND)
        )
    }

    @Test
    fun theMarkerNamesThisPass() {
        assertEquals("MARBLE_ZEN_HOME_V283", ZenHome.MARKER)
    }
}
