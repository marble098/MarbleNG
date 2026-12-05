package com.marbleng.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MARBLE_DYNAMIC_ISLAND_V285 — the live card's content, pinned without a device.
 *
 * The platform decides whether to promote; what the app owes it is a notification that *qualifies*.
 * The model answers the two things that have rules: the chip (≤ 7 characters, Android's own limit)
 * and the bar (the dial's three milestones, never a fake traffic percentage).
 */
class MarbleLiveUpdateV285Test {

    @Test
    fun promotionIsOnlyRequestedWhereThePlatformUnderstandsIt() {
        assertFalse(MarbleLiveUpdate.isSupported(35))
        assertTrue(MarbleLiveUpdate.isSupported(36))
        assertTrue(MarbleLiveUpdate.isSupported(37))
    }

    @Test
    fun theChipIsARealMeasurementOrAFourLetterStateNeverMoreThanSevenCharacters() {
        assertEquals("48ms", MarbleLiveUpdate.chip(ConnectionStatus.PROTECTED, 48))
        assertEquals("Live", MarbleLiveUpdate.chip(ConnectionStatus.PROTECTED, 0))
        assertEquals("Setup", MarbleLiveUpdate.chip(ConnectionStatus.CONNECTING, 0))
        assertEquals("Fix", MarbleLiveUpdate.chip(ConnectionStatus.RECOVERING, 0))
        assertEquals("Hold", MarbleLiveUpdate.chip(ConnectionStatus.BLOCKED, 0))
        assertEquals("Off", MarbleLiveUpdate.chip(ConnectionStatus.DISCONNECTED, 0))

        ConnectionStatus.entries.forEach { status ->
            listOf(0, 1, 48, 999, 9_999, 12_345).forEach { ping ->
                val chip = MarbleLiveUpdate.chip(status, ping)
                assertTrue(
                    "a chip must never be wider than Android's chip: '$chip'",
                    chip.length <= MarbleLiveUpdate.CHIP_MAX_CHARS
                )
            }
        }
    }

    @Test
    fun theBarDescribesTheDialAndEndsFull() {
        assertEquals(0, MarbleLiveUpdate.progress(ConnectionStatus.DISCONNECTED).progress)
        val connecting = MarbleLiveUpdate.progress(ConnectionStatus.CONNECTING).progress
        val recovering = MarbleLiveUpdate.progress(ConnectionStatus.RECOVERING).progress
        val protected = MarbleLiveUpdate.progress(ConnectionStatus.PROTECTED).progress
        assertTrue("a dial must have moved past the start", connecting > 0)
        assertTrue("recovery is further along than a first dial", recovering > connecting)
        assertEquals("a finished dial is a full bar", MarbleLiveUpdate.TOTAL, protected)
    }

    @Test
    fun theMilestonesStayInsideTheBarAndAscend() {
        val points = MarbleLiveUpdate.milestonePoints()
        assertEquals(MarbleLiveUpdate.progress(ConnectionStatus.PROTECTED).points, points)
        assertTrue(points == points.sorted())
        assertTrue(points.last() <= MarbleLiveUpdate.TOTAL)
        assertTrue(points.all { it > 0 })
        assertTrue("the bar needs more than one milestone", points.size >= 2)
    }
}
